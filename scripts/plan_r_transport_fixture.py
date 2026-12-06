"""Synthetic, immutable, credential-free TLS fixture for R-10 transport experiments."""
import asyncio
import hashlib
import re

SIZE = 4 * 1024 * 1024
PAYLOAD = (bytes(range(251)) * (SIZE // 251 + 1))[:SIZE]
SHA = hashlib.sha256(PAYLOAD).hexdigest()
ETAG = ('"' + SHA + '"').encode()
CHUNK = 64 * 1024
shared = asyncio.Lock()


async def app(scope, receive, send):
    if scope["type"] == "lifespan":
        while True:
            event = await receive()
            if event["type"] == "lifespan.startup":
                await send({"type": "lifespan.startup.complete"})
            elif event["type"] == "lifespan.shutdown":
                await send({"type": "lifespan.shutdown.complete"})
                return
    if scope["type"] != "http":
        return
    path = scope["path"]
    async def simple(status, data=b""):
        await send({"type": "http.response.start", "status": status,
                    "headers": [(b"content-length", str(len(data)).encode())]})
        await send({"type": "http.response.body", "body": data})
    if scope["method"] != "GET":
        return await simple(405)
    if path == "/health":
        return await simple(200, b"ok")
    if path not in ("/fixture/shared", "/fixture/per-stream"):
        return await simple(404)
    headers = dict(scope["headers"])
    if headers.get(b"if-match", ETAG) != ETAG:
        return await simple(412)
    start, end, status = 0, SIZE - 1, 200
    extra = []
    if b"range" in headers:
        match = re.fullmatch(rb"bytes=(\d+)-(\d+)", headers[b"range"])
        if not match or headers.get(b"if-match") != ETAG:
            return await simple(416)
        start, end = map(int, match.groups())
        if not 0 <= start <= end < SIZE:
            return await simple(416)
        status = 206
        extra = [(b"content-range", f"bytes {start}-{end}/{SIZE}".encode())]
    await asyncio.sleep(0.03)
    await send({"type": "http.response.start", "status": status,
                "headers": [(b"content-length", str(end-start+1).encode()),
                            (b"etag", ETAG), (b"accept-ranges", b"bytes"),
                            (b"cache-control", b"no-store"),
                            (b"x-pitwall-fixture-http", scope["http_version"].encode())] + extra})
    for at in range(start, end + 1, CHUNK):
        stop = min(end + 1, at + CHUNK)
        event = {"type": "http.response.body", "body": PAYLOAD[at:stop],
                 "more_body": stop <= end}
        if path.endswith("/shared"):
            async with shared:
                await asyncio.sleep(0.002)
                await send(event)
        else:
            await asyncio.sleep(0.002)
            await send(event)
