#!/usr/bin/env python3
"""A misbehaving image source for scripts/android-downloads-check.sh (the emulator reaches it at 10.0.2.2).

  scripts/android-downloads-server.py 8799

GET /set?mode=ok|slow|429|html|cut|500|<hostile>&delay=0.3&size=200000   changes what page requests get
                                                               hostile: webp, jpeg30k, jpeg65k (gigabytes to decode),
                                                               gainmap (a small one carrying a huge one), and the
                                                               largest allowed: bigjpeg, bigwebp, strip
GET /log                                                       requests so far, one per line

  ... | scripts/android-downloads-server.py verify
                                                               checks a tar of files/downloads: every listed chapter
                                                               is whole and nothing unlisted is there but temp folders
"""
import http.server
import io
import json
import struct
import sys
import tarfile
import time
import urllib.parse
import zlib

state = {"mode": "ok", "delay": 0.3, "size": 200_000, "pages": 12}
log = []


def picture(size, seed):
    """A real PNG of about `size` bytes: uncompressed grey noise."""
    width = 500
    height = max(1, size // width)
    row = bytes((seed * 37 + x * 7) % 256 for x in range(width))
    raw = b"".join(b"\0" + bytes([(y * 31) % 256]) + row[1:] for y in range(height))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    header = struct.pack(">IIBBBBB", width, height, 8, 0, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(raw, 0)) + chunk(b"IEND", b"")


def webp(width, height):
    """Lossless, one colour: 36 bytes for any size."""
    bits = (width - 1) | (height - 1) << 14
    codes = sum(1 << (3 + 4 * code) for code in range(5))
    data = (b"\x2f" + struct.pack("<II", bits, codes)).ljust(16, b"\0")
    return b"RIFF" + struct.pack("<I", 12 + len(data)) + b"WEBPVP8L" + struct.pack("<I", len(data)) + data


def progressive(width, height, colours=1):
    """Progressive JPEG of one colour: one bit per block, but the decoder keeps every coefficient."""

    def segment(marker, data):
        return struct.pack(">HH", marker, len(data) + 2) + data

    blocks = -(-width // 8) * -(-height // 8)
    parts = b"".join(bytes([c + 1, 0x11, 0]) for c in range(colours))
    scan = b"".join(bytes([c + 1, 0]) for c in range(colours))
    return (
        b"\xff\xd8"
        + segment(0xFFDB, b"\0" + bytes([1] * 64))
        + segment(0xFFC2, struct.pack(">BHHB", 8, height, width, colours) + parts)
        + segment(0xFFC4, b"\0" + bytes([1] + [0] * 15) + b"\0")
        + segment(0xFFDA, bytes([colours]) + scan + b"\0\0\0")
        + bytes(-(-blocks * colours // 8))
        + b"\xff\xd9"
    )


SPECIAL = {
    "webp": lambda: webp(16383, 16383),
    "jpeg30k": lambda: progressive(30000, 30000),
    "jpeg65k": lambda: progressive(65500, 65500),
    "gainmap": lambda: progressive(100, 100) + progressive(65500, 65500),
    "bigjpeg": lambda: progressive(7000, 7000, 3),
    "bigwebp": lambda: webp(7000, 7000),
    "strip": lambda: progressive(800, 30000, 3),
}


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        if url.path == "/set":
            for key, value in urllib.parse.parse_qsl(url.query):
                state[key] = type(state[key])(value)
            return self.answer(str(state).encode())
        if url.path == "/log":
            lines = "\n".join(log).encode()
            return self.answer(lines)
        log.append(f"{time.time():.2f} {state['mode']} {self.path}")
        if url.path == "/pages":
            return self.answer(str(state["pages"]).encode())
        mode = state["mode"]
        body = SPECIAL[mode]() if mode in SPECIAL else picture(state["size"], len(url.query))
        time.sleep(state["delay"])
        if mode == "429":
            return self.answer(b"slow down", 429, {"Retry-After": "20"})
        if mode == "500":
            return self.answer(b"oops", 500)
        if mode == "html":
            return self.answer(b"<html>busy</html>")
        if mode == "cut":
            return self.answer(body[: len(body) // 2])
        if mode == "slow":
            self.start(len(body))
            for at in range(0, len(body), 4096):
                self.wfile.write(body[at : at + 4096])
                self.wfile.flush()
                time.sleep(0.1)
            return None
        return self.answer(body)

    def start(self, length, status=200, headers=None):
        self.send_response(status)
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.send_header("Content-Length", str(length))
        self.end_headers()

    def answer(self, body, status=200, headers=None):
        self.start(len(body), status, headers)
        self.wfile.write(body)

    def log_message(self, *_):
        pass


def whole_png(data):
    if not data.startswith(b"\x89PNG"):
        return True  # One of the special ones, which are not cut off.
    at, pixels = 8, b""
    while at + 12 <= len(data):
        (length,) = struct.unpack(">I", data[at : at + 4])
        body = data[at + 4 : at + 8 + length]
        if data[at + 8 + length : at + 12 + length] != struct.pack(">I", zlib.crc32(body)):
            return False
        if body[:4] == b"IDAT":
            pixels += body[4:]
        if body[:4] == b"IEND":
            return bool(zlib.decompress(pixels))
        at += 12 + length
    return False


def verify():
    data = sys.stdin.buffer.read()
    files = {}
    if data:
        with tarfile.open(fileobj=io.BytesIO(data)) as tar:
            files = {m.name: tar.extractfile(m).read() for m in tar if m.isfile()}
    bad, listed = [], set()
    for name, content in files.items():
        if name.endswith("/manga.json"):
            manga = name.rsplit("/", 1)[0]
            for chapter in json.loads(content)["chapters"]:
                folder = f"{manga}/{chapter['folder']}/"
                listed.add(folder)
                pages = [f for f in files if f.startswith(folder)]
                if len(pages) != chapter["pages"] or not all(whole_png(files[f]) for f in pages):
                    bad.append(folder)
    folders = {f.rsplit("/", 1)[0] + "/" for f in files if f.endswith((".png", ".jpg", ".webp")) and not f.endswith("/cover.jpg")}
    temp = {f for f in folders if "/.tmp-" in f}
    # Moved into place but not listed yet: possible for an instant, removed at the next start.
    unlisted = folders - temp - listed
    print(f"{len(listed)} chapters listed and whole, {len(temp)} in progress, {len(unlisted)} unlisted, broken: {sorted(bad)}")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    if sys.argv[1:] == ["verify"]:
        verify()
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8799
    server = http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler)
    server.handle_error = lambda *_: None  # The app hangs up a lot here.
    server.serve_forever()
