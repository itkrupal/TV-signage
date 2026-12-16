"""Minimal, dependency-free HTTP layer: routing, JSON, Range file serving, SSE.

Built on ``http.server.ThreadingHTTPServer``. Only our own handlers serve
files (never SimpleHTTPRequestHandler), and every file path is resolved and
checked against an allowed root.
"""
from __future__ import annotations

import email.utils
import ipaddress
import json
import logging
import mimetypes
import os
import re
import socket
import time
import traceback
from http import HTTPStatus
from http.cookies import SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlsplit

log = logging.getLogger("kpcc.web")

mimetypes.add_type("text/javascript", ".mjs")
mimetypes.add_type("text/javascript", ".js")
mimetypes.add_type("font/woff2", ".woff2")
mimetypes.add_type("image/webp", ".webp")
mimetypes.add_type("video/webm", ".webm")
mimetypes.add_type("video/mp4", ".m4v")
mimetypes.add_type("image/svg+xml", ".svg")


class HTTPError(Exception):
    def __init__(self, status: int, message: str = "", data: dict | None = None):
        super().__init__(message)
        self.status = status
        self.message = message or HTTPStatus(status).phrase
        self.data = data or {}


# ---------------------------------------------------------------- responses
class Response:
    def __init__(self, body: bytes | str = b"", status: int = 200,
                 content_type: str = "text/plain; charset=utf-8", headers: dict | None = None):
        self.body = body.encode() if isinstance(body, str) else body
        self.status = status
        self.headers = {"Content-Type": content_type, **(headers or {})}
        self.cookies: list[str] = []

    def set_cookie(self, name, value, max_age=None, http_only=True, secure=False,
                   same_site="Strict", path="/"):
        parts = [f"{name}={value}", f"Path={path}", f"SameSite={same_site}"]
        if max_age is not None:
            parts.append(f"Max-Age={int(max_age)}")
        if http_only:
            parts.append("HttpOnly")
        if secure:
            parts.append("Secure")
        self.cookies.append("; ".join(parts))


def json_response(data, status: int = 200, headers: dict | None = None) -> Response:
    return Response(json.dumps(data, default=str, separators=(",", ":")), status,
                    "application/json", {"Cache-Control": "no-store", **(headers or {})})


class FileResponse:
    """Streams a file with HTTP Range support (required for video seeking)."""

    def __init__(self, path: Path, content_type: str | None = None, cache: str = "no-cache",
                 download_name: str | None = None):
        self.path = Path(path)
        self.content_type = content_type or mimetypes.guess_type(self.path.name)[0] or "application/octet-stream"
        self.cache = cache
        self.download_name = download_name


class StreamResponse:
    """Long-lived Server-Sent Events stream. ``generator(write)`` is run in the request thread."""

    def __init__(self, runner):
        self.runner = runner


class PipeResponse:
    """Long-lived raw byte stream (live MJPEG preview, live audio). ``runner(write)`` runs in the request thread;
    ``write(bytes)`` raises OSError once the client has gone."""

    def __init__(self, content_type: str, runner):
        self.content_type = content_type
        self.runner = runner


# ------------------------------------------------------------------ request
class Request:
    def __init__(self, handler: "Handler", method: str):
        self.handler = handler
        self.method = method
        parts = urlsplit(handler.path)
        self.path = unquote(parts.path)
        self.query = {k: v[-1] for k, v in parse_qs(parts.query, keep_blank_values=True).items()}
        self.headers = handler.headers
        self.client_ip = handler.client_address[0]
        self.params: dict = {}
        self.user: dict | None = None
        self._body: bytes | None = None
        self._cookies = None

    @property
    def is_local(self) -> bool:
        try:
            return ipaddress.ip_address(self.client_ip).is_loopback
        except ValueError:
            return False

    @property
    def cookies(self) -> dict:
        if self._cookies is None:
            c = SimpleCookie()
            try:
                c.load(self.headers.get("Cookie", ""))
            except Exception:
                pass
            self._cookies = {k: m.value for k, m in c.items()}
        return self._cookies

    @property
    def content_length(self) -> int:
        try:
            return int(self.headers.get("Content-Length") or 0)
        except ValueError:
            raise HTTPError(400, "Invalid Content-Length")

    def body(self, limit: int = 2 * 1024 * 1024) -> bytes:
        if self._body is None:
            n = self.content_length
            if n > limit:
                raise HTTPError(413, "Request body too large")
            self._body = self.handler.rfile.read(n) if n else b""
        return self._body

    def json(self) -> dict:
        ctype = (self.headers.get("Content-Type") or "").split(";")[0].strip()
        raw = self.body()
        if not raw:
            return {}
        if ctype != "application/json":
            raise HTTPError(415, "Content-Type must be application/json")
        try:
            data = json.loads(raw)
        except ValueError:
            raise HTTPError(400, "Malformed JSON body")
        if not isinstance(data, (dict, list)):
            raise HTTPError(400, "JSON body must be an object")
        return data

    def finish_body(self) -> None:
        """Consume a request body the handler did not read. Otherwise its bytes stay in the socket and are parsed
        as the start of the next request on the same keep-alive connection (e.g. '{}GET /api/…' -> 501)."""
        if self._body is not None and not getattr(self, "_streaming", False):
            return
        try:
            n = self.content_length
        except HTTPError:
            n = -1
        if getattr(self, "_streaming", False) or n < 0 or n > 4 * 1024 * 1024:
            self.handler.close_connection = True  # partly read or too big to drain: start a fresh connection
            return
        if n:
            try:
                self.handler.rfile.read(n)
            except OSError:
                self.handler.close_connection = True
        self._body = b""

    def stream_body_to(self, fh, limit: int, chunk: int = 1024 * 1024) -> int:
        """Copy the request body to a file handle without buffering it in memory."""
        remaining = self.content_length
        if remaining <= 0:
            raise HTTPError(411, "Content-Length required")
        if remaining > limit:
            raise HTTPError(413, f"File exceeds the upload limit of {limit // (1024 * 1024)} MB")
        total = 0
        self._streaming = True
        while remaining > 0:
            data = self.handler.rfile.read(min(chunk, remaining))
            if not data:
                raise HTTPError(400, "Upload interrupted")
            fh.write(data)
            remaining -= len(data)
            total += len(data)
        self._streaming = False
        self._body = b""
        return total


# ------------------------------------------------------------------- router
class Router:
    def __init__(self):
        self.routes: list[tuple[str, re.Pattern, callable, str]] = []

    def add(self, method: str, pattern: str, func, auth: str = "admin"):
        """auth: 'public' | 'player' (localhost / player token / admin) | 'admin'."""
        regex = "^" + re.sub(r"\{(\w+)(?::(\w+))?\}", lambda m: f"(?P<{m.group(1)}>"
                             + (r"\d+" if m.group(2) == "int" else r"[^/]+") + ")", pattern) + "$"
        self.routes.append((method, re.compile(regex), func, auth))

    def route(self, method: str, pattern: str, auth: str = "admin"):
        def deco(f):
            self.add(method, pattern, f, auth)
            return f
        return deco

    def match(self, method: str, path: str):
        allowed = False
        for m, rx, func, auth in self.routes:
            mt = rx.match(path)
            if mt:
                if m == method or (m == "GET" and method == "HEAD"):
                    params = {k: (int(v) if v.isdigit() else v) for k, v in mt.groupdict().items()}
                    return func, auth, params
                allowed = True
        if allowed:
            raise HTTPError(405)
        return None


# ------------------------------------------------------------------ handler
class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "KPCC-Signage"
    sys_version = ""
    app = None  # set by make_server

    def log_message(self, fmt, *args):  # quiet: access log only at debug level
        log.debug("%s %s", self.client_address[0], fmt % args)

    def _dispatch(self, method: str):
        app = self.app
        req = Request(self, method)
        try:
            if not app.client_allowed(req.client_ip):
                raise HTTPError(403, "Client network not allowed")
            result = app.handle(req)
        except HTTPError as e:
            result = json_response({"error": e.message, **e.data}, e.status)
        except (BrokenPipeError, ConnectionResetError):
            return
        except Exception as e:  # never kill the server thread
            log.error("Unhandled error on %s %s: %s\n%s", method, req.path, e, traceback.format_exc())
            result = json_response({"error": "Internal server error", "detail": str(e)}, 500)
        try:
            req.finish_body()
        except Exception:
            self.close_connection = True
        try:
            self._send(req, result)
        except (BrokenPipeError, ConnectionResetError, socket.timeout):
            pass

    def _common_headers(self):
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "same-origin")

    def _send(self, req: Request, result):
        if isinstance(result, (dict, list)):
            result = json_response(result)
        if result is None:
            result = json_response({"ok": True})
        if isinstance(result, FileResponse):
            return self._send_file(req, result)
        if isinstance(result, StreamResponse):
            return self._send_stream(result)
        if isinstance(result, PipeResponse):
            return self._send_pipe(result)
        self.send_response(result.status)
        self._common_headers()
        for k, v in result.headers.items():
            self.send_header(k, v)
        for c in result.cookies:
            self.send_header("Set-Cookie", c)
        self.send_header("Content-Length", str(len(result.body)))
        self.end_headers()
        if req.method != "HEAD":
            self.wfile.write(result.body)

    def _send_file(self, req: Request, fr: FileResponse):
        try:
            st = fr.path.stat()
        except OSError:
            raise_resp = json_response({"error": "File not found"}, 404)
            return self._send(req, raise_resp)
        size = st.st_size
        etag = f'"{int(st.st_mtime)}-{size}"'
        last_mod = email.utils.formatdate(st.st_mtime, usegmt=True)
        if req.headers.get("If-None-Match") == etag:
            self.send_response(304)
            self._common_headers()
            self.send_header("ETag", etag)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        start, end = 0, size - 1
        status = 200
        rng = req.headers.get("Range")
        if rng and size > 0:
            m = re.match(r"bytes=(\d*)-(\d*)$", rng.strip())
            if m and (m.group(1) or m.group(2)):
                if m.group(1):
                    start = int(m.group(1))
                    end = int(m.group(2)) if m.group(2) else size - 1
                else:  # suffix range
                    start = max(0, size - int(m.group(2)))
                end = min(end, size - 1)
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                status = 206
        length = end - start + 1 if size else 0
        self.send_response(status)
        self._common_headers()
        self.send_header("Content-Type", fr.content_type)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(length))
        self.send_header("ETag", etag)
        self.send_header("Last-Modified", last_mod)
        self.send_header("Cache-Control", fr.cache)
        if fr.download_name:
            safe = re.sub(r'[^\w.\- ]', "_", fr.download_name)
            self.send_header("Content-Disposition", f'attachment; filename="{safe}"')
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        if req.method == "HEAD" or length == 0:
            return
        with open(fr.path, "rb") as f:
            f.seek(start)
            remaining = length
            try:  # zero-copy where possible
                sent = 0
                while remaining > 0:
                    n = os.sendfile(self.wfile.fileno(), f.fileno(), start + sent, min(remaining, 4 << 20))
                    if n == 0:
                        break
                    sent += n
                    remaining -= n
            except (AttributeError, OSError, ValueError):
                f.seek(start + (length - remaining))
                while remaining > 0:
                    chunk = f.read(min(remaining, 1 << 20))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)

    def _send_pipe(self, pr: "PipeResponse"):
        self.send_response(200)
        self._common_headers()
        self.send_header("Content-Type", pr.content_type)
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()
        self.close_connection = True

        def write(data: bytes) -> None:
            self.wfile.write(data)
            self.wfile.flush()

        try:
            pr.runner(write)
        except (BrokenPipeError, ConnectionResetError, socket.timeout, OSError):
            pass

    def _send_stream(self, sr: StreamResponse):
        self.send_response(200)
        self._common_headers()
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "keep-alive")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()
        self.close_connection = True

        def write(event: str | None, data) -> None:
            payload = ""
            if event:
                payload += f"event: {event}\n"
            text = data if isinstance(data, str) else json.dumps(data, default=str, separators=(",", ":"))
            for line in text.splitlines() or [""]:
                payload += f"data: {line}\n"
            self.wfile.write((payload + "\n").encode())
            self.wfile.flush()

        try:
            self.wfile.write(b"retry: 3000\n\n")  # browser reconnect delay
            self.wfile.flush()
            sr.runner(write)
        except (BrokenPipeError, ConnectionResetError, socket.timeout, OSError):
            pass

    def do_GET(self):
        self._dispatch("GET")

    def do_HEAD(self):
        self._dispatch("HEAD")

    def do_POST(self):
        self._dispatch("POST")

    def do_PUT(self):
        self._dispatch("PUT")

    def do_PATCH(self):
        self._dispatch("PATCH")

    def do_DELETE(self):
        self._dispatch("DELETE")


class Server(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True
    request_queue_size = 64

    def server_bind(self):
        if self.address_family == socket.AF_INET6:
            try:
                self.socket.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
            except OSError:
                pass
        super().server_bind()


def make_server(app, host: str, port: int) -> Server:
    handler = type("KPCCHandler", (Handler,), {"app": app})
    family = socket.AF_INET6 if ":" in host else socket.AF_INET
    Server.address_family = family
    srv = Server((host, port), handler)
    return srv


# ------------------------------------------------------------- static files
def safe_join(root: Path, rel: str) -> Path:
    """Resolve ``rel`` under ``root``; refuse anything that escapes it."""
    root = Path(root).resolve()
    target = (root / rel.lstrip("/")).resolve()
    if target != root and not target.is_relative_to(root):
        raise HTTPError(403, "Path outside allowed directory")
    return target


def http_date(ts: float | None = None) -> str:
    return email.utils.formatdate(ts or time.time(), usegmt=True)
