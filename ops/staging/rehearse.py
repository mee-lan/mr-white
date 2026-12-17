"""Exercise the private staging topology with two prebuilt images and synthetic data."""

import base64
import http.client
import http.cookiejar
import json
import os
import pathlib
import secrets
import ssl
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid


ROOT = pathlib.Path(__file__).resolve().parents[2]
STROKE = {"points": [{"x": 10, "y": 20}, {"x": 30, "y": 40}], "width": 4, "color": "#0000ff"}


def check(condition, message):
    if not condition:
        raise AssertionError(message)


def run(*args, env=None, capture=False, check_exit=True):
    result = subprocess.run(args, cwd=ROOT, env=env, check=check_exit, timeout=180,
                            capture_output=capture, text=True)
    return result.stdout.strip() if capture and check_exit else result


def compose(project, *args, **kwargs):
    return run("sh", "ops/staging/compose.sh", project, *args, **kwargs)


def check_images(project, expected_id, env):
    for service in ("app-a", "app-b"):
        container = compose(project, "ps", "-q", service, env=env, capture=True)
        actual_id = run("docker", "inspect", "--format", "{{.Image}}", container, capture=True)
        check(actual_id == expected_id, f"{service} runs {actual_id}, expected {expected_id}")


def wait_for(probe, description):
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        try:
            if probe():
                return
        except (OSError, http.client.HTTPException):
            pass
        time.sleep(1)
    raise AssertionError(f"Timed out waiting for {description}")


class Workspace:
    def __init__(self, address, certificate):
        self.origin = "https://" + address
        self.tls = ssl.create_default_context(cafile=certificate)
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPSHandler(context=self.tls), urllib.request.HTTPCookieProcessor(self.jar))

    def await_ready(self):
        def probe():
            with self.opener.open(self.origin + "/login", timeout=5) as response:
                return response.status == 200
        wait_for(probe, "HTTPS workspace")

    def request(self, path, status, data=None, key=None):
        headers = {}
        body = None
        if data is not None:
            with self.request("/auth/csrf", 204) as token:
                headers["X-CSRF-TOKEN"] = token.headers["X-CSRF-TOKEN"]
            headers["Content-Type"] = "application/json"
            body = json.dumps(data).encode()
            if key is not None:
                headers["Idempotency-Key"] = key
        try:
            response = self.opener.open(urllib.request.Request(self.origin + path, body, headers), timeout=8)
        except urllib.error.HTTPError as error:
            response = error
        if response.status != status:
            actual = response.status
            response.close()
            raise AssertionError(f"{path} returned HTTP {actual}, expected {status}")
        return response

    def read_json(self, *args, **kwargs):
        with self.request(*args, **kwargs) as response:
            return json.load(response)

    def login(self, account):
        with self.request("/auth/login", 204, account):
            pass
        cookies = {cookie.name: cookie for cookie in self.jar}
        for name in ("WB_ACCESS", "WB_REFRESH", "WB_CSRF"):
            check(name in cookies and cookies[name].secure, f"Expected a Secure {name} cookie")

    def check_transports(self, board):
        with self.request(board + "/events", 200) as stream:
            check(stream.headers.get_content_type() == "text/event-stream", "Expected SSE through Nginx")
            check(b"event:ready\n" in b"".join([stream.readline(), stream.readline()]),
                  "Expected a ready frame without waiting for the stream to close")

        host = urllib.parse.urlsplit(self.origin).netloc
        connection = http.client.HTTPSConnection(host, context=self.tls, timeout=8)
        try:
            connection.request("GET", board + "/presence", headers={
                "Origin": self.origin,
                "Upgrade": "websocket",
                "Connection": "Upgrade",
                "Sec-WebSocket-Key": base64.b64encode(secrets.token_bytes(16)).decode(),
                "Sec-WebSocket-Version": "13",
                "Cookie": "; ".join(f"{cookie.name}={cookie.value}" for cookie in self.jar if cookie.path == "/"),
                "Forwarded": "host=untrusted.invalid;proto=http",
                "X-Forwarded-Host": "untrusted.invalid",
            })
            with connection.getresponse() as response:
                check(response.status == 101, f"Expected an authenticated WebSocket upgrade, got {response.status}")
        finally:
            connection.close()


def check_board(workspace, board, sequence):
    saved = workspace.read_json(board, 200)
    check(saved["headSequence"] == sequence and len(saved["strokes"]) == sequence,
          f"Expected a board with {sequence} saved strokes")


def metrics(address, series):
    query = urllib.parse.urlencode({"query": series})
    with urllib.request.urlopen(f"http://{address}/api/v1/query?{query}", timeout=4) as response:
        return json.load(response)["data"]["result"]


def verify(candidate, rollback, scratch):
    candidate_id = run("docker", "image", "inspect", "--format", "{{.Id}}", candidate, capture=True)
    rollback_id = run("docker", "image", "inspect", "--format", "{{.Id}}", rollback, capture=True)
    check(candidate_id != rollback_id, "Provide two distinct locally available images")
    print(f"Candidate {candidate_id}, rollback {rollback_id}", flush=True)

    project = "p10m02-" + uuid.uuid4().hex[:10]
    restore_project = project + "-restore"
    certificate = str(scratch / "tls.crt")
    archive = str(scratch / "board.dump")
    run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-noenc", "-days", "1",
        "-subj", "/CN=127.0.0.1", "-addext", "subjectAltName=IP:127.0.0.1",
        "-keyout", str(scratch / "tls.key"), "-out", certificate, capture=True)
    env = dict(os.environ, WHITEBOARD_IMAGE=candidate, WHITEBOARD_TLS_DIR=str(scratch),
               WHITEBOARD_AUTH_JWT_KEY=base64.b64encode(secrets.token_bytes(32)).decode(),
               WHITEBOARD_DB_PASSWORD=secrets.token_hex(24), WHITEBOARD_STAGING_PORT="0",
               WHITEBOARD_METRICS_PORT="0")
    rollback_env = dict(env, WHITEBOARD_IMAGE=rollback)
    try:
        compose(project, "up", "-d", "--wait", "--wait-timeout", "130", env=env)
        check_images(project, candidate_id, env)
        app_address = compose(project, "port", "nginx", "8080", env=env, capture=True)
        metrics_address = compose(project, "port", "prometheus", "9090", env=env, capture=True)
        live = Workspace(app_address, certificate)
        live.await_ready()
        with live.request("/actuator/prometheus", 404):
            pass
        account = {"username": "staging_owner", "password": secrets.token_hex(24)}
        with live.request("/auth/register", 201, account):
            pass
        live.login(account)
        created = live.read_json("/boards", 201, {"name": "Staging recovery rehearsal"})
        board = f"/boards/{created['boardId']}"
        live.check_transports(board)

        first_key = str(uuid.uuid4())
        check(live.read_json(board + "/strokes", 201, STROKE, key=first_key)["sequence"] == 1,
              "Expected the first save at sequence 1")
        wait_for(lambda: len([s for s in metrics(metrics_address, 'up{job="whiteboard"}')
                              if s["value"][1] == "1"]) == 2, "Prometheus scraping both apps")
        wait_for(lambda: any(float(s["value"][1]) >= 1
                             for s in metrics(metrics_address, "whiteboard_events_committed_total")),
                 "Prometheus seeing a committed write")
        heap = metrics(metrics_address, 'sum by (instance) (jvm_memory_used_bytes{job="whiteboard",area="heap"})')
        check(len(heap) == 2 and all(float(s["value"][1]) > 0 for s in heap), "Expected JVM heap usage on both apps")
        print("Verified HTTPS, Secure cookies, SSE, presence upgrade, and two private metrics targets", flush=True)
        print("Sample JVM heap: " + ", ".join(f"{s['metric']['instance']} {float(s['value'][1])/2**20:.0f} MiB"
                                             for s in heap), flush=True)

        run("sh", "ops/staging/database.sh", "backup", project, archive, env=env)
        check(pathlib.Path(archive).stat().st_mode & 0o077 == 0, "Archive must be owner-readable only")
        check(live.read_json(board + "/strokes", 201, STROKE, key=str(uuid.uuid4()))["sequence"] == 2,
              "Expected the second save at sequence 2")
        refused = run("sh", "ops/staging/database.sh", "restore", project, archive, env=env, check_exit=False)
        check(refused.returncode != 0, "Restore must refuse a live project")
        check_board(live, board, 2)

        compose(project, "stop", "-t", "1", "app-b", "redis", env=env)
        wait_for(lambda: compose(project, "exec", "-T", "app-a", "wget", "-q", "-O", "/dev/null",
                                 "http://127.0.0.1:9091/actuator/health", env=env,
                                 check_exit=False).returncode == 0, "database-backed app health during Redis outage")
        check_board(live, board, 2)
        check(live.read_json(board + "/strokes", 201, STROKE, key=str(uuid.uuid4()))["sequence"] == 3,
              "A durable save must succeed without Redis or the other app")
        compose(project, "up", "-d", "--wait", "redis", env=env)
        print("Verified durable reads and writes with one app and Redis stopped", flush=True)

        started = time.monotonic()
        compose(restore_project, "up", "-d", "--wait", "postgres", env=env)
        run("sh", "ops/staging/database.sh", "restore", restore_project, archive, env=env)
        refused = run("sh", "ops/staging/database.sh", "restore", restore_project, archive, env=env, check_exit=False)
        check(refused.returncode != 0, "Restore must refuse an already populated database")
        compose(restore_project, "up", "-d", "--wait", "--wait-timeout", "130", env=env)
        restore_address = compose(restore_project, "port", "nginx", "8080", env=env, capture=True)
        restored = Workspace(restore_address, certificate)
        restored.await_ready()
        restored.login(account)
        check_board(restored, board, 1)
        check(restored.read_json(board + "/strokes", 201, STROKE, key=first_key)["sequence"] == 1,
              "The restored database must preserve idempotency keys")
        check(restored.read_json(board + "/strokes", 201, STROKE, key=str(uuid.uuid4()))["sequence"] == 2,
              "A new stroke must follow the restored checkpoint")
        print(f"Restored sequence 1, retained its retry receipt, and saved at sequence 2 ({time.monotonic()-started:.1f}s)",
              flush=True)

        started = time.monotonic()
        compose(project, "up", "-d", "--no-deps", "--wait", "--wait-timeout", "130", "app-a", "app-b", env=rollback_env)
        check_images(project, rollback_id, rollback_env)
        live.await_ready()
        check_board(live, board, 3)
        check(live.read_json(board + "/strokes", 201, STROKE, key=str(uuid.uuid4()))["sequence"] == 4,
              "The rolled-back app must read and extend the existing history")
        print(f"Rolled back both apps, read sequence 3, and saved at sequence 4 ({time.monotonic()-started:.1f}s)",
              flush=True)
    finally:
        cleanup_failures = []
        for sandbox in (restore_project, project):
            try:
                if compose(sandbox, "down", "--volumes", env=env, check_exit=False).returncode != 0:
                    cleanup_failures.append(sandbox)
            except (OSError, subprocess.TimeoutExpired):
                cleanup_failures.append(sandbox)
        if cleanup_failures:
            raise RuntimeError("Could not clean up rehearsal projects: " + ", ".join(cleanup_failures))


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="whiteboard-staging-") as temporary:
        verify(os.environ["WHITEBOARD_IMAGE"], os.environ["WHITEBOARD_ROLLBACK_IMAGE"], pathlib.Path(temporary))
