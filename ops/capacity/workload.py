"""Seeded open-loop HTTP/SSE/presence workload against the disposable Java fixture."""
import asyncio
import collections
import csv
import io
import contextlib
import json
import math
import multiprocessing
import os
import pathlib
import resource
import signal
import subprocess
import sys
import time
import uuid

import aiohttp
import psutil

SEED = 902
PASSWORD = os.environ['WHITEBOARD_BENCH_PASSWORD']


def identity(value):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f'whiteboard:{SEED}:{value}'))


def percentile(values, p):
    return sorted(values)[max(0, math.ceil(len(values) * p) - 1)] if values else None


class Projection:
    def __init__(self):
        self.cursor = 0
        self.shapes = collections.OrderedDict()
        self.duplicates = 0

    def apply(self, sequence, kind, data):
        if sequence <= self.cursor:
            self.duplicates += 1
            return False
        assert sequence == self.cursor + 1, (self.cursor, sequence)
        if kind == 'StrokeAdded':
            point = data['points'][0]
            self.shapes[f'legacy-{sequence}'] = dict(id=f'legacy-{sequence}', kind='STROKE', x=point['x'], y=point['y'], data=data)
        elif kind == 'ShapeCreated':
            self.shapes[data['id']] = data
        elif kind == 'ShapeMoved':
            self.shapes[data['id']] = dict(self.shapes[data['id']], x=data['x'], y=data['y'])
        elif kind == 'ShapeDeleted':
            del self.shapes[data['id']]
        elif kind == 'BoardCleared':
            self.shapes.clear()
        elif kind in ('ActionUndone', 'ActionRedone'):
            shape = data['shape']
            if shape is None:
                del self.shapes[data['id']]
            elif data['id'] in self.shapes or data.get('beforeId') is None:
                self.shapes[data['id']] = shape
            else:
                entries = list(self.shapes.items())
                offset = [key for key, _ in entries].index(data['beforeId'])
                entries.insert(offset, (data['id'], shape))
                self.shapes = collections.OrderedDict(entries)
        else:
            raise AssertionError(kind)
        self.cursor = sequence
        return True


class Workload:
    def __init__(self, fixture):
        self.f = fixture
        self.base = fixture['proxy']
        self.boards = fixture['boards']
        self.stop = False
        self.active = 0
        self.peak = 0
        self.reconnects = 0
        self.read_errors = 0
        self.receipts = {}
        self.deliveries = collections.defaultdict(list)
        self.projections = []
        self.locks = []
        self.sessions = []
        self.phase = 'setup'
        self.presence = dict(joined=0, active=0, sent=0, snapshots=0, reconnects=0)
        self.stats = []
        self.pool = None
        self.browser = None
        self.browser_log = None
        self.report = dict(measurement_version=2, seed=SEED, fixture=fixture['description'], phases=[], resources=self.stats, container_resources=[],
                generator_nofile=list(resource.getrlimit(resource.RLIMIT_NOFILE)),
                app_nofile=[list(psutil.Process(pid).rlimit(psutil.RLIMIT_NOFILE)) for pid in fixture['pids']])

    async def request(self, method, path, headers=None, **kwargs):
        async with self.http.request(method, self.base + path, headers=headers, timeout=aiohttp.ClientTimeout(total=20), **kwargs) as response:
            text = await response.text()
            return response.status, dict(response.headers), json.loads(text) if text and response.content_type == 'application/json' else text, response.cookies

    async def login(self, username):
        status, headers, _, cookies = await self.request('GET', '/auth/csrf')
        assert status == 204
        csrf = cookies['WB_CSRF'].value
        status, _, _, cookies = await self.request('POST', '/auth/login',
                headers={'Cookie': f'WB_CSRF={csrf}', 'X-CSRF-TOKEN': headers['X-CSRF-TOKEN']},
                json=dict(username=username, password=PASSWORD))
        assert status == 204, status
        return 'WB_ACCESS=' + cookies['WB_ACCESS'].value

    async def catch_up(self, board, projection, lock):
        async with lock:
            while True:
                status, _, page, _ = await self.request('GET', f'/boards/{board}/catch-up?afterSequence={projection.cursor}', headers={'Cookie': self.viewer})
                if status != 200:
                    self.read_errors += 1
                    return
                for event in page['events']:
                    projection.apply(event['sequence'], event['type'], event['payload'])
                if projection.cursor >= page['headSequence']:
                    return

    async def observer(self, board, observer_index):
        # Establish 100 streams/second; each client retains its normal two-second catch-up cadence.
        # This measures steady collaboration separately from a simultaneous connection storm.
        await asyncio.sleep(observer_index / 100)
        projection, lock = Projection(), asyncio.Lock()
        self.projections.append((board, projection))
        self.locks.append(lock)

        async def periodic():
            while not self.stop:
                await asyncio.sleep(2)
                try:
                    await self.catch_up(board, projection, lock)
                except (aiohttp.ClientError, asyncio.TimeoutError):
                    self.read_errors += 1

        check = asyncio.create_task(periodic())
        try:
            while not self.stop:
                connected = False
                try:
                    async with self.http.get(self.base + f'/boards/{board}/events', headers={'Cookie': self.viewer},
                            timeout=aiohttp.ClientTimeout(total=None, connect=10, sock_read=30)) as response:
                        if response.status != 200:
                            self.read_errors += 1
                            await asyncio.sleep(.2)
                            continue
                        backend = response.headers.get('X-Bench-Upstream', '')
                        self.active += 1
                        connected = True
                        self.peak = max(self.peak, self.active)
                        await self.catch_up(board, projection, lock)
                        frame = {}
                        async for raw in response.content:
                            line = raw.decode().strip()
                            if not line:
                                if 'id' in frame:
                                    sequence = int(frame['id'])
                                    received = time.perf_counter()
                                    self.deliveries[(board, sequence)].append((backend, received, observer_index, time.time()*1000))
                                    async with lock:
                                        if sequence > projection.cursor + 1:
                                            # Release the lock before performing the serialized catch-up.
                                            pass
                                        elif sequence > projection.cursor:
                                            projection.apply(sequence, frame['event'], json.loads(frame['data']))
                                    if sequence > projection.cursor:
                                        await self.catch_up(board, projection, lock)
                                frame = {}
                            elif ':' in line:
                                key, value = line.split(':', 1)
                                frame[key] = value.lstrip()
                    if not self.stop:
                        self.reconnects += 1
                except (aiohttp.ClientError, asyncio.TimeoutError):
                    self.read_errors += 1
                    self.reconnects += 1
                    await asyncio.sleep(.2)
                finally:
                    if connected:
                        self.active -= 1
        finally:
            check.cancel()
            with contextlib.suppress(asyncio.CancelledError):
                await check

    async def presence_client(self, board, cookie):
        lease_id, counter = None, 0
        while not self.stop:
            connected = False
            try:
                async with self.http.ws_connect(self.base + f'/boards/{board}/presence', headers={'Cookie': cookie, 'Origin': self.base}) as socket:
                    await socket.send_json(dict(type='join', **({'leaseId':lease_id} if lease_id else {})))
                    joined = await socket.receive_json(timeout=10)
                    if joined.get('code') == 'lease-unavailable':
                        lease_id = None
                    assert joined['type'] == 'joined', joined
                    if lease_id != joined['leaseId']:
                        counter = 0
                    lease_id = joined['leaseId']
                    self.presence['joined'] += 1
                    self.presence['active'] += 1
                    connected = True

                    async def receive():
                        async for message in socket:
                            if message.type == aiohttp.WSMsgType.TEXT and json.loads(message.data).get('type') == 'snapshot':
                                self.presence['snapshots'] += 1

                    receiver = asyncio.create_task(receive())
                    try:
                        while not self.stop and not socket.closed:
                            counter += 1
                            await socket.send_json(dict(type='cursor', counter=counter, position=dict(x=counter % 300, y=SEED)))
                            self.presence['sent'] += 1
                            if counter % 100 == 0:
                                await socket.send_json(dict(type='heartbeat'))
                            await asyncio.sleep(.1)
                    finally:
                        receiver.cancel()
                        with contextlib.suppress(asyncio.CancelledError):
                            await receiver
            except (aiohttp.ClientError, asyncio.TimeoutError, ConnectionError, AssertionError, TypeError, RuntimeError):
                self.presence['reconnects'] += 1
                await asyncio.sleep(.5)
            finally:
                if connected:
                    self.presence['active'] -= 1

    async def resources(self):
        processes = [psutil.Process(pid) for pid in self.f['pids']]
        observers = [psutil.Process(process.pid) for process in self.pool.processes] if self.pool else []
        for process in processes+observers:
            process.cpu_percent()
        generator = psutil.Process()
        generator.cpu_percent()
        # Leave a bounded interval between psutil priming and the first sample.
        await asyncio.sleep(1)
        while not self.stop:
            app = []
            for process in processes:
                try:
                    app.append(dict(pid=process.pid, rss_mb=round(process.memory_info().rss / 2**20, 1), cpu_percent=process.cpu_percent(), threads=process.num_threads()))
                except psutil.NoSuchProcess:
                    pass
            observer_samples = []
            for process in observers:
                try:
                    observer_samples.append(dict(pid=process.pid, rss_mb=round(process.memory_info().rss/2**20, 1), cpu_percent=process.cpu_percent()))
                except psutil.NoSuchProcess:
                    pass
            self.stats.append(dict(phase=self.phase, active_sse=self.active, apps=app, observers=observer_samples,
                    generator_cpu_percent=generator.cpu_percent(), generator_rss_mb=round(psutil.Process().memory_info().rss / 2**20, 1)))
            if len(self.stats) % 5 == 0:
                process = await asyncio.create_subprocess_exec('docker', 'stats', '--no-stream', '--format', '{{json .}}',
                        *self.f['containers'], stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
                try:
                    text, _ = await process.communicate()
                finally:
                    if process.returncode is None:
                        process.kill()
                        await process.communicate()
                self.report['container_resources'].append(dict(phase=self.phase, samples=[json.loads(line) for line in text.decode().splitlines()]))
            await asyncio.sleep(1)

    async def write(self, index, ordinal, scheduled, samples):
        board = self.boards[index]
        async with self.board_locks[index]:
            dispatch = time.perf_counter()
            cycle = ordinal % 8
            path, payload = '/shape-edits', None
            shape_id = identity(f'{index}:{ordinal}')
            if cycle == 0:
                path = '/strokes'
                payload = dict(points=[dict(x=ordinal, y=index), dict(x=ordinal+1, y=index+1)], color='#123456', width=2)
            elif cycle in (1, 2, 3):
                payload = dict(type='ShapeCreated', id=shape_id, kind={1:'RECTANGLE', 2:'ELLIPSE', 3:'TEXT'}[cycle],
                        x=ordinal, y=index, width=20, height=10, text='capacity', color='#123456')
            elif cycle == 4:
                payload = dict(type='ShapeMoved', id=identity(f'{index}:{ordinal-3}'), x=ordinal+2, y=index+2)
            elif cycle == 5:
                payload = dict(type='ShapeDeleted', id=identity(f'{index}:{ordinal-2}'))
            else:
                path = '/undo' if cycle == 6 else '/redo'
            headers = dict(self.writers[index], **{'Idempotency-Key': identity(f'command:{index}:{ordinal}')})
            attempts = 0
            while True:
                try:
                    status, response_headers, value, _ = await self.request('POST', f'/boards/{board}{path}', headers=headers,
                            **({'json': payload} if payload is not None else {}))
                except (aiohttp.ClientError, asyncio.TimeoutError):
                    status, value, response_headers = 599, {}, {}
                samples['attempt_status'][str(status)] += 1
                if status == 201:
                    sequence = value['sequence']
                    assert (board, sequence) not in self.receipts
                    self.receipts[(board, sequence)] = dict(start=dispatch, phase=self.phase, backend=response_headers.get('X-Bench-Upstream', ''))
                    samples['http_ms'].append((time.perf_counter() - dispatch) * 1000)
                    samples['lag_ms'].append((dispatch - scheduled) * 1000)
                    return
                if status in (502, 503, 504, 599) and attempts < 2:
                    attempts += 1
                    await asyncio.sleep(.2)
                    continue
                samples['failed'] += 1
                # Commands are dependent within a cycle. A failed create/move/undo invalidates later assumptions.
                raise AssertionError(f'Command failed: status={status}, board_index={index}, ordinal={ordinal}')

    async def settle(self, timeout=60):
        expected = collections.Counter(board for board, _ in self.receipts)
        deadline = time.perf_counter() + timeout
        while time.perf_counter() < deadline:
            if self.pool:
                states = await self.pool.call_all('status')
                if all(all(cursor >= expected[board] for board, cursor in state['heads'].items()) for state in states):
                    return
            elif all(projection.cursor >= expected[board] for board, projection in self.projections):
                return
            await asyncio.sleep(.1)
        raise AssertionError('Watchers did not converge within the drain deadline')

    async def run_phase(self, label, rate, seconds, control=None):
        self.phase = label
        phase_started_epoch_ms = time.time() * 1000
        if label == 'steady-2':
            self.browser_log = open(pathlib.Path(self.f['report']).with_name('browser.log'), 'w')
            self.browser = await asyncio.create_subprocess_exec('node', '../ops/capacity/browser-probe.mjs', self.f['fixture_path'],
                    stdout=self.browser_log, stderr=asyncio.subprocess.STDOUT, start_new_session=True)
        samples = dict(http_ms=[], lag_ms=[], attempt_status=collections.Counter(), failed=0, dropped=0)
        pending = set()
        phase_reconnects = self.reconnects
        phase_read_errors = self.read_errors
        clock_start_epoch_ms = time.time()*1000
        start = time.perf_counter()
        fault = {}
        if control:
            async def trigger():
                await asyncio.sleep(seconds / 2)
                control()
                injected = time.perf_counter()
                fault['injection_elapsed_seconds'] = injected-start
                deadline = injected+45
                while time.perf_counter() < deadline:
                    targets = {}
                    for (board, sequence), receipt in self.receipts.items():
                        if receipt['start'] >= injected:
                            targets[board] = min(targets.get(board, sequence), sequence)
                    if len(targets) == len(self.boards):
                        states = await self.pool.call_all('status')
                        applied = all(all(cursor >= targets[board] for board, cursor in state['heads'].items()) for state in states)
                        transport_ready = label != 'instance-stop' or (self.active == self.f['connections']
                                and self.presence['active'] == 2*len(self.boards))
                        if applied and transport_ready:
                            fault['first_post_fault_commit_per_board_applied_ms'] = (time.perf_counter()-injected)*1000
                            fault['verified_post_fault_boards'] = len(targets)
                            fault['requires_presence_and_sse_reconnect'] = label == 'instance-stop'
                            return
                    await asyncio.sleep(.1)
                raise AssertionError('Post-fault progress did not recover within 45 seconds')
            action = asyncio.create_task(trigger())
        else:
            action = None
        tasks = []
        for sample in range(int(rate * seconds)):
            scheduled = start + sample / rate
            await asyncio.sleep(max(0, scheduled - time.perf_counter()))
            if len(pending) >= 512:
                samples['dropped'] += 1
                continue
            index = sample % len(self.boards)
            ordinal = self.ordinals[index]
            self.ordinals[index] += 1
            task = asyncio.create_task(self.write(index, ordinal, scheduled, samples))
            pending.add(task)
            task.add_done_callback(pending.discard)
            tasks.append(task)
        await asyncio.gather(*tasks)
        if action:
            await action
        write_end = time.perf_counter()
        clock_drift_ms = time.time()*1000-clock_start_epoch_ms-(write_end-start)*1000
        await self.settle()
        sse_drain_started = time.perf_counter()
        if self.pool:
            await self.pool.flush()
        if label.startswith('steady-'):
            deadline = time.perf_counter() + 10
            while time.perf_counter() < deadline:
                complete = True
                for key, receipt in self.receipts.items():
                    if receipt['phase'] != label:
                        continue
                    board_index = self.boards.index(key[0])
                    needed = sum(index % len(self.boards) == board_index for index in range(self.f['connections']))
                    if len({item[2] for item in self.deliveries.get(key, [])}) < needed:
                        complete = False
                        break
                if complete:
                    break
                await asyncio.sleep(.1)
                if self.pool:
                    await self.pool.flush()
        commit_query = "SELECT board_id, sequence, extract(epoch FROM pg_xact_commit_timestamp(xmin))*1000 FROM whiteboard.board_events"
        query = await asyncio.create_subprocess_exec('docker', 'exec', self.f['containers'][0], 'psql', '-U', 'test', '-d', 'test',
                '--csv', '-c', commit_query, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
        csv_data, query_error = await query.communicate()
        assert query.returncode == 0, 'Cannot read benchmark commit timestamps'
        commits = {(row['board_id'], int(row['sequence'])):float(list(row.values())[2])
                for row in csv.DictReader(io.StringIO(csv_data.decode()))}
        same, cross, commit_same, commit_cross = [], [], [], []
        expected_deliveries = 0
        for key, receipt in self.receipts.items():
            if receipt['phase'] != label:
                continue
            board_index = self.boards.index(key[0])
            expected_deliveries += sum(index % len(self.boards) == board_index for index in range(self.f['connections']))
            seen = set()
            for backend, received, observer_index, epoch_ms in self.deliveries.get(key, []):
                if observer_index in seen:
                    continue
                seen.add(observer_index)
                (same if backend == receipt['backend'] else cross).append(max(0, received - receipt['start']) * 1000)
                latency = epoch_ms - commits[key]
                assert latency >= -5, 'Clock skew makes commit-to-SSE samples invalid'
                (commit_same if backend == receipt['backend'] else commit_cross).append(max(0, latency))
        clock_valid = abs(clock_drift_ms) < 50
        result = dict(phase=label, fault=fault, wall_vs_monotonic_drift_ms=clock_drift_ms, commit_clock_valid=clock_valid,
                sse_reconnects=self.reconnects-phase_reconnects, read_errors=self.read_errors-phase_read_errors, started_epoch_ms=phase_started_epoch_ms, offered_per_second=rate, scheduled_seconds=seconds, intended=int(rate*seconds),
                committed=len(samples['http_ms']), generator_dropped=samples['dropped'], failed=samples['failed'],
                attempt_status=dict(samples['attempt_status']), completion_seconds=round(write_end-start, 3),
                achieved_per_second=round(len(samples['http_ms'])/(write_end-start), 3),
                http_p50_ms=percentile(samples['http_ms'], .5), http_p95_ms=percentile(samples['http_ms'], .95),
                http_p99_ms=percentile(samples['http_ms'], .99), dispatch_lag_p95_ms=percentile(samples['lag_ms'], .95),
                request_to_sse_same_p95_ms=percentile(same, .95), request_to_sse_cross_p95_ms=percentile(cross, .95),
                commit_record_to_sse_same_p95_ms=percentile(commit_same, .95) if clock_valid else None,
                commit_record_to_sse_cross_p95_ms=percentile(commit_cross, .95) if clock_valid else None,
                sse_delivery_samples=len(same)+len(cross), expected_sse_deliveries=expected_deliveries,
                sse_drain_seconds=time.perf_counter()-sse_drain_started,
                sse_sample_coverage=(len(same)+len(cross))/expected_deliveries if expected_deliveries else None,
                min_sampled_active_sse=min((row['active_sse'] for row in self.stats if row['phase']==label), default=None))
        self.report['phases'].append(result)
        print('P09-SUSTAINED ' + json.dumps(result), flush=True)

    async def run(self):
        async with aiohttp.ClientSession(connector=aiohttp.TCPConnector(limit=0), cookie_jar=aiohttp.DummyCookieJar(), read_bufsize=4096) as self.http:
            self.viewer = await self.login('lee')
            self.writers = []
            self.board_locks = []
            self.ordinals = [0] * len(self.boards)
            for index, board in enumerate(self.boards):
                access = await self.login(f'bench{index:03d}')
                status, headers, _, cookies = await self.request('GET', f'/boards/{board}', headers={'Cookie':access})
                assert status == 200
                self.writers.append({'Cookie':access+'; WB_CSRF='+cookies['WB_CSRF'].value, 'X-CSRF-TOKEN':headers['X-CSRF-TOKEN']})
                self.board_locks.append(asyncio.Lock())
            print('P09-SETUP '+json.dumps(dict(authenticated_writers=len(self.writers), requested_sse=self.f['connections'])), flush=True)
            self.pool = ObserverPool(self, self.viewer)
            self.pool.start()
            observers = [asyncio.create_task(self.pool.poll())]
            presence = [asyncio.create_task(self.presence_client(board, cookie)) for index, board in enumerate(self.boards)
                    for cookie in (self.viewer, self.writers[index]['Cookie'].split('; WB_CSRF=')[0])]
            monitor = asyncio.create_task(self.resources())
            try:
                deadline = time.perf_counter() + 90
                next_progress = 0
                while self.active < self.f['connections'] or self.presence['active'] < 2*len(self.boards) or self.presence['snapshots'] < 2*len(self.boards):
                    assert time.perf_counter() < deadline, (self.active, self.presence)
                    if time.perf_counter() >= next_progress:
                        print('P09-SETUP '+json.dumps(dict(active_sse=self.active, presence=self.presence)), flush=True)
                        next_progress = time.perf_counter()+5
                    await asyncio.sleep(.2)
                await self.run_phase('warmup', 32, 3)
                for repeat in range(3):
                    await self.run_phase(f'steady-{repeat+1}', self.f['rate'], self.f['seconds'])
                assert self.browser is not None
                assert await asyncio.wait_for(self.browser.wait(), timeout=90) == 0, 'Browser probe failed; inspect browser.log'
                browser = json.loads(pathlib.Path(self.f['report']).with_name('browser.json').read_text())
                browser['samples_during_offered_load'] = sum(any(phase['phase'].startswith('steady-')
                        and phase['started_epoch_ms'] <= sample['started_epoch_ms'] < phase['started_epoch_ms']+phase['scheduled_seconds']*1000
                        for phase in self.report['phases']) for sample in browser['samples'])
                self.report['browser'] = browser
                def stop_app():
                    os.kill(self.f['pids'][0], signal.SIGTERM)
                await self.run_phase('instance-stop', min(64, self.f['rate']), 8, stop_app)
                def pause_redis():
                    subprocess.run(['docker', 'pause', self.f['redis']], check=True, stdout=subprocess.DEVNULL)
                try:
                    await self.run_phase('redis-pause', min(32, self.f['rate']), 8, pause_redis)
                finally:
                    redis_restore_started = time.perf_counter()
                    subprocess.run(['docker', 'unpause', self.f['redis']], check=True, stdout=subprocess.DEVNULL)
                deadline = time.perf_counter() + 45
                initial_snapshots = self.presence['snapshots']
                stable = None
                while True:
                    ready = (self.active >= self.f['connections'] and self.presence['active'] >= 2*len(self.boards)
                            and self.presence['snapshots'] > initial_snapshots)
                    stable = (stable or time.perf_counter()) if ready else None
                    if stable and time.perf_counter() - stable >= 2:
                        break
                    assert time.perf_counter() < deadline, 'Presence/SSE did not recover after Redis unpause'
                    await asyncio.sleep(.2)
                self.report['redis_restore_to_stable_presence_and_sse_ms'] = (time.perf_counter()-redis_restore_started)*1000
                await self.settle()
                expected = {}
                for board in self.boards:
                    status, _, drawing, _ = await self.request('GET', f'/boards/{board}', headers={'Cookie':self.viewer})
                    assert status == 200
                    expected[board] = drawing
                verification = await self.pool.call_all('verify')
                assert sum(state['verified'] for state in verification) == self.f['connections']
                assert not monitor.done(), 'Resource monitor stopped unexpectedly'
                assert self.report['container_resources'], 'No container resource samples collected'
                self.report.update(verified_observers=self.f['connections'], observer_processes=len(self.pool.processes), peak_active_sse=self.peak,
                        reconnects=self.reconnects, read_errors=self.read_errors, presence=self.presence,
                        acknowledged=len(self.receipts), heads={board:drawing['headSequence'] for board,drawing in expected.items()},
                        same_and_cross_latency_boundary='HTTP dispatch to raw SSE receipt; includes persistence, network, proxy, and fan-out; excludes rendering',
                        projections_equal=True)
                pathlib.Path(self.f['report']).write_text(json.dumps(self.report, indent=2))
                print('P09-VERIFIED '+json.dumps({key:self.report[key] for key in ['verified_observers','acknowledged','projections_equal','peak_active_sse','presence']}), flush=True)
            except BaseException as error:
                self.report.update(projections_equal=False, failure=type(error).__name__, acknowledged=len(self.receipts))
                pathlib.Path(self.f['report']).write_text(json.dumps(self.report, indent=2))
                print('P09-UNVERIFIED '+json.dumps(dict(failure=type(error).__name__, acknowledged=len(self.receipts))), flush=True)
                raise
            finally:
                self.stop = True
                for task in observers+presence+[monitor]:
                    task.cancel()
                await asyncio.gather(*observers, *presence, monitor, return_exceptions=True)
                if self.pool:
                    await self.pool.close()
                if self.browser and self.browser.returncode is None:
                    os.killpg(self.browser.pid, signal.SIGTERM)
                    try:
                        await asyncio.wait_for(self.browser.wait(), timeout=5)
                    except asyncio.TimeoutError:
                        os.killpg(self.browser.pid, signal.SIGKILL)
                        await self.browser.wait()
                if self.browser_log:
                    self.browser_log.close()


class ObserverPool:
    def __init__(self, owner, viewer):
        self.owner, self.viewer = owner, viewer
        self.processes, self.channels, self.locks, self.states = [], [], [], []

    def start(self):
        context = multiprocessing.get_context('spawn')
        workers = min(4, self.owner.f['connections'])
        for worker in range(workers):
            parent, child = context.Pipe()
            indices = list(range(worker, self.owner.f['connections'], workers))
            process = context.Process(target=observer_worker_entry, args=(self.owner.f, self.viewer, indices, child))
            process.start()
            child.close()
            self.processes.append(process)
            self.channels.append(parent)
            self.locks.append(asyncio.Lock())
            self.states.append(dict(active=0, reconnects=0, errors=0, heads={}))

    async def call(self, index, command):
        async with self.locks[index]:
            connection = self.channels[index]
            await asyncio.to_thread(connection.send, command)
            result = await asyncio.to_thread(connection.recv)
            assert 'error' not in result, result
            self.states[index] = {key:result[key] for key in ['active','reconnects','errors','heads']}
            self.owner.active = sum(state['active'] for state in self.states)
            self.owner.peak = max(self.owner.peak, self.owner.active)
            self.owner.reconnects = sum(state['reconnects'] for state in self.states)
            self.owner.read_errors = sum(state['errors'] for state in self.states)
            return result

    async def call_all(self, command):
        return await asyncio.gather(*(self.call(index, command) for index in range(len(self.processes))))

    async def poll(self):
        while not self.owner.stop:
            await self.call_all('status')
            await asyncio.sleep(.5)

    async def flush(self):
        for state in await self.call_all('flush'):
            for key, values in state['deliveries'].items():
                self.owner.deliveries[key].extend(values)

    async def close(self):
        try:
            await asyncio.wait_for(self.call_all('stop'), timeout=10)
        finally:
            for process in self.processes:
                await asyncio.to_thread(process.join, 2)
                if process.is_alive():
                    process.terminate()
                    await asyncio.to_thread(process.join, 2)
                if process.is_alive():
                    process.kill()
                    await asyncio.to_thread(process.join, 2)
            for connection in self.channels:
                connection.close()


def observer_worker_entry(fixture, viewer, indices, connection):
    try:
        asyncio.run(observer_worker(fixture, viewer, indices, connection))
    except BaseException as error:
        with contextlib.suppress(Exception):
            connection.send(dict(error=type(error).__name__))
        raise
    finally:
        connection.close()


async def observer_worker(fixture, viewer, indices, connection):
    workload = Workload(fixture)
    workload.viewer = viewer
    async with aiohttp.ClientSession(connector=aiohttp.TCPConnector(limit=0), cookie_jar=aiohttp.DummyCookieJar(), read_bufsize=4096) as workload.http:
        tasks = [asyncio.create_task(workload.observer(fixture['boards'][index % len(fixture['boards'])], index)) for index in indices]
        try:
            while True:
                command = await asyncio.to_thread(connection.recv)
                heads = {}
                for board, projection in workload.projections:
                    heads[board] = min(heads.get(board, projection.cursor), projection.cursor)
                state = dict(active=workload.active, reconnects=workload.reconnects, errors=workload.read_errors, heads=heads)
                if command == 'flush':
                    state['deliveries'] = workload.deliveries
                    workload.deliveries = collections.defaultdict(list)
                elif command == 'verify':
                    drawings = {}
                    for board, projection in workload.projections:
                        if board not in drawings:
                            status, _, drawing, _ = await workload.request('GET', f'/boards/{board}', headers={'Cookie':viewer})
                            assert status == 200
                            drawings[board] = drawing
                        assert projection.cursor == drawings[board]['headSequence']
                        assert list(projection.shapes.values()) == drawings[board]['shapes']
                    state['verified'] = len(workload.projections)
                await asyncio.to_thread(connection.send, state)
                if command == 'stop':
                    break
        finally:
            workload.stop = True
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)


if __name__ == '__main__':
    soft, hard = resource.getrlimit(resource.RLIMIT_NOFILE)
    desired = 8192 if hard == resource.RLIM_INFINITY else min(8192, hard)
    resource.setrlimit(resource.RLIMIT_NOFILE, (soft if soft == resource.RLIM_INFINITY else max(soft, desired), hard))
    assert resource.getrlimit(resource.RLIMIT_NOFILE)[0] == resource.RLIM_INFINITY or resource.getrlimit(resource.RLIMIT_NOFILE)[0] >= 8192, 'The generator needs at least 8192 file descriptors'
    fixture = json.loads(pathlib.Path(sys.argv[1]).read_text())
    fixture['fixture_path'] = sys.argv[1]
    asyncio.run(Workload(fixture).run())
