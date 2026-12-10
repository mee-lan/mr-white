import { once } from 'node:events';
import { createServer, request, type ServerResponse } from 'node:http';
import type { AddressInfo } from 'node:net';

/** Proxy the real server so the test can break and resume just the viewer's SSE connection. */
export async function interruptibleStream(baseURL: string, eventsPath: string) {
  let stream: ServerResponse | undefined;
  let reconnectGate: Promise<void> | undefined;
  let releaseReconnect: (() => void) | undefined;
  let opened = 0;
  const server = createServer(async (incoming, outgoing) => {
    const url = new URL(incoming.url!, baseURL);
    const isStream = url.pathname === eventsPath;
    if (isStream) await reconnectGate;
    if (outgoing.destroyed) return;

    const upstream = request(url, { method: incoming.method, headers: incoming.headers }, response => {
      if (isStream && response.statusCode === 200) {
        stream = outgoing;
        opened++;
      }
      outgoing.writeHead(response.statusCode ?? 502, response.headers);
      response.pipe(outgoing);
    });
    upstream.on('error', () => {
      if (outgoing.headersSent) outgoing.destroy();
      else if (!outgoing.destroyed) outgoing.writeHead(502).end();
    });
    outgoing.on('close', () => upstream.destroy());
    incoming.pipe(upstream);
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  return {
    url: `http://127.0.0.1:${(server.address() as AddressInfo).port}`,
    disconnect() {
      if (!stream) throw new Error('No browser SSE stream to disconnect');
      reconnectGate = new Promise<void>(resolve => { releaseReconnect = resolve; });
      stream.destroy();
    },
    resume() {
      releaseReconnect?.();
      reconnectGate = undefined;
    },
    streamCount: () => opened,
    close() {
      releaseReconnect?.();
      return new Promise<void>((resolve, reject) => {
        server.close(error => { if (error) reject(error); else resolve(); });
        server.closeAllConnections();
      });
    },
  };
}
