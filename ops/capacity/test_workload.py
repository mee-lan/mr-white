"""Check the simulator's gap and projection rules before trusting its capacity report."""
import contextlib
import io
import os
import time
import unittest
from unittest.mock import AsyncMock, patch

os.environ.setdefault('WHITEBOARD_BENCH_PASSWORD', 'test-fixture-only')
from workload import Projection, Workload


class ProjectionTest(unittest.TestCase):
    def test_rejects_a_gap_without_advancing_and_ignores_a_duplicate(self):
        state = Projection()
        stroke = dict(points=[dict(x=1, y=2)], width=2, color='#123456')
        with self.assertRaises(AssertionError):
            state.apply(2, 'StrokeAdded', stroke)
        self.assertEqual(state.cursor, 0)
        self.assertTrue(state.apply(1, 'StrokeAdded', stroke))
        self.assertFalse(state.apply(1, 'StrokeAdded', stroke))
        self.assertEqual(len(state.shapes), 1)
        self.assertEqual(state.cursor, 1)

    def test_compensation_restores_layer_position_then_redo_removes_it(self):
        state = Projection()
        first = dict(id='a', kind='RECTANGLE', x=1, y=2, data=dict(width=3, height=4, color='#123456'))
        second = dict(first, id='b')
        state.apply(1, 'ShapeCreated', first)
        state.apply(2, 'ShapeCreated', second)
        state.apply(3, 'ShapeMoved', dict(id='a', x=5, y=6))
        state.apply(4, 'ShapeDeleted', dict(id='a'))
        moved = dict(first, x=5, y=6)
        state.apply(5, 'ActionUndone', dict(id='a', shape=moved, beforeId='b'))
        self.assertEqual(list(state.shapes), ['a', 'b'])
        self.assertEqual(state.shapes['a'], moved)
        state.apply(6, 'ActionRedone', dict(id='a', shape=None, beforeId='b'))
        self.assertEqual(list(state.shapes), ['b'])
        state.apply(7, 'BoardCleared', {})
        self.assertFalse(state.shapes)


class PhaseTimingTest(unittest.IsolatedAsyncioTestCase):
    async def test_phase_start_remains_independent_of_delivery_timestamp(self):
        workload = Workload(dict(proxy='http://fixture', boards=['board'], pids=[],
                description='synthetic', connections=1, containers=['fixture']))
        workload.ordinals = [0]
        workload.settle = AsyncMock()

        async def write(index, ordinal, scheduled, samples):
            workload.receipts[('board', 1)] = dict(start=time.perf_counter(), phase=workload.phase, backend='A')
            workload.deliveries[('board', 1)] = [('A', time.perf_counter(), 0, 1000007)]
            samples['http_ms'].append(1)
            samples['lag_ms'].append(0)

        workload.write = write
        query = AsyncMock()
        query.returncode = 0
        query.communicate.return_value = (b'board_id,sequence,commit_ms\nboard,1,1000001\n', b'')
        with patch('workload.time.time', return_value=1000), patch('workload.asyncio.create_subprocess_exec',
                return_value=query), contextlib.redirect_stdout(io.StringIO()):
            await workload.run_phase('timing-check', 1, 1)
        result = workload.report['phases'][0]
        self.assertEqual(result['started_epoch_ms'], 1000000)
        self.assertEqual(result['commit_record_to_sse_same_p95_ms'], 6)


if __name__ == '__main__':
    unittest.main()
