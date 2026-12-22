"""A tiny HTTP(S) forward proxy so CI's emulator, whose own network has no DNS, can reach the map and search services.

    python3 tools/ci/proxy.py 8899

The emulator is pointed at it with `adb reverse tcp:8899 tcp:8899` and `settings put global http_proxy 127.0.0.1:8899`. HTTPS is tunnelled, never opened.
Listens on this machine only.
"""
import select
import socket
import socketserver
import sys
from urllib.parse import urlsplit


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        parts = self.rfile.readline().decode("latin-1").split()
        if len(parts) != 3:
            return
        method, target, version = parts
        headers = []
        while (line := self.rfile.readline()) not in (b"\r\n", b"\n", b""):
            headers.append(line)
        try:
            if method == "CONNECT":
                host, port = target.rsplit(":", 1)
                remote = socket.create_connection((host, int(port)), 20)
                self.wfile.write(b"HTTP/1.1 200 OK\r\n\r\n")
            else:
                u = urlsplit(target)
                remote = socket.create_connection((u.hostname, u.port or 80), 20)
                path = (u.path or "/") + (f"?{u.query}" if u.query else "")
                kept = [h for h in headers if not h.lower().startswith((b"proxy-", b"connection:"))]
                remote.sendall(f"{method} {path} {version}\r\n".encode() + b"".join(kept) + b"Connection: close\r\n\r\n")
        except OSError as e:
            self.wfile.write(f"HTTP/1.1 502 {type(e).__name__}\r\nContent-Length: 0\r\n\r\n".encode())
            return
        with remote:
            self.pump(remote)

    def pump(self, remote):
        client = self.connection
        while True:
            ready, _, broken = select.select([client, remote], [], [client, remote], 60)
            if broken or not ready:
                return
            for s in ready:
                try:
                    data = s.recv(65536)
                    if not data:
                        return
                    (remote if s is client else client).sendall(data)
                except OSError:
                    return


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    Server(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
