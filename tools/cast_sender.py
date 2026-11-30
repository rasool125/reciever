#!/usr/bin/env python3
"""
Minimal phone-side test client for the Cast Receiver protocol (stdlib only, Python 3.8+).

Examples
  # via adb port-forward (works with emulators and USB devices):
  adb forward tcp:8088 tcp:8088
  python tools/cast_sender.py --host 127.0.0.1 --code 123456 play https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4 --title "Big Buck Bunny"

  # directly over Wi-Fi, reusing the token saved by a previous pairing:
  python tools/cast_sender.py --host 192.168.1.20 status
  python tools/cast_sender.py --host 192.168.1.20 pause | resume | stop | seek 60000 | volume 0.5
  python tools/cast_sender.py --host 192.168.1.20 queue https://.../1.jpg https://.../2.jpg --slideshow 4000
  python tools/cast_sender.py --host 192.168.1.20 raw '{"version":1,"type":"PING"}'

The session token is cached in ~/.cast_sender_token.json so later runs skip the pairing code.
"""
import argparse
import base64
import json
import os
import socket
import struct
import sys
import time
import uuid

TOKEN_FILE = os.path.join(os.path.expanduser("~"), ".cast_sender_token.json")


class WebSocket:
    """Tiny RFC 6455 client: text frames, masking, ping/pong, close."""

    def __init__(self, host, port, timeout=10):
        self.sock = socket.create_connection((host, port), timeout=timeout)
        key = base64.b64encode(os.urandom(16)).decode()
        req = (
            f"GET / HTTP/1.1\r\nHost: {host}:{port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n"
        )
        self.sock.sendall(req.encode())
        resp = b""
        while b"\r\n\r\n" not in resp:
            chunk = self.sock.recv(1024)
            if not chunk:
                raise ConnectionError("Handshake failed")
            resp += chunk
        if b" 101 " not in resp.split(b"\r\n", 1)[0]:
            raise ConnectionError(resp.decode(errors="replace"))
        self.buffer = resp.split(b"\r\n\r\n", 1)[1]

    def send(self, text):
        payload = text.encode()
        header = bytearray([0x81])
        n = len(payload)
        if n < 126:
            header.append(0x80 | n)
        elif n < 65536:
            header.append(0x80 | 126)
            header += struct.pack(">H", n)
        else:
            header.append(0x80 | 127)
            header += struct.pack(">Q", n)
        mask = os.urandom(4)
        self.sock.sendall(bytes(header) + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(payload)))

    def _read(self, n):
        while len(self.buffer) < n:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise ConnectionError("Connection closed")
            self.buffer += chunk
        data, self.buffer = self.buffer[:n], self.buffer[n:]
        return data

    def recv(self):
        while True:
            b1, b2 = self._read(2)
            opcode, n = b1 & 0x0F, b2 & 0x7F
            if n == 126:
                n = struct.unpack(">H", self._read(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", self._read(8))[0]
            data = self._read(n)
            if opcode == 0x1:
                return data.decode()
            if opcode == 0x8:
                code = struct.unpack(">H", data[:2])[0] if len(data) >= 2 else 1005
                raise ConnectionError(f"Closed by receiver ({code}) {data[2:].decode(errors='replace')}")
            if opcode == 0x9:  # ping -> pong
                mask = os.urandom(4)
                self.sock.sendall(bytes([0x8A, 0x80 | len(data)]) + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))


def envelope(type_, payload=None):
    msg = {"version": 1, "type": type_, "requestId": uuid.uuid4().hex[:8]}
    if payload is not None:
        msg["payload"] = payload
    return msg


def load_tokens():
    try:
        with open(TOKEN_FILE) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def main():
    p = argparse.ArgumentParser(description="Cast Receiver test sender")
    p.add_argument("--host", required=True)
    p.add_argument("--port", type=int, default=8088)
    p.add_argument("--code", help="6-digit pairing code shown on the TV")
    p.add_argument("--client-id", default="cast-sender-py")
    p.add_argument("--name", default="Python test sender")
    p.add_argument("--watch", type=float, default=3.0, help="seconds to print STATUS updates after the command")
    sub = p.add_subparsers(dest="cmd", required=True)
    pl = sub.add_parser("play"); pl.add_argument("url"); pl.add_argument("--title"); pl.add_argument("--type"); pl.add_argument("--mime"); pl.add_argument("--position", type=int, default=0)
    q = sub.add_parser("queue"); q.add_argument("urls", nargs="+"); q.add_argument("--slideshow", type=int, default=0); q.add_argument("--repeat", action="store_true")
    for c in ("pause", "resume", "stop", "next", "previous", "status", "position", "ping", "disconnect", "forget"):
        sub.add_parser(c)
    sk = sub.add_parser("seek"); sk.add_argument("ms", type=int)
    v = sub.add_parser("volume"); v.add_argument("level", type=float)
    sp = sub.add_parser("speed"); sp.add_argument("value", type=float)
    r = sub.add_parser("raw"); r.add_argument("json")
    a = p.parse_args()

    ws = WebSocket(a.host, a.port)
    tokens = load_tokens()
    key = f"{a.host}:{a.port}:{a.client_id}"

    def call(msg):
        ws.send(json.dumps(msg))
        while True:
            reply = json.loads(ws.recv())
            print("<-", json.dumps(reply))
            if reply.get("requestId") == msg.get("requestId"):
                return reply

    connect = {"clientId": a.client_id, "deviceName": a.name}
    if key in tokens and not a.code:
        connect["token"] = tokens[key]
    reply = call(envelope("CONNECT", connect))
    if not reply.get("payload", {}).get("authenticated"):
        if not a.code:
            sys.exit("Pairing required: pass --code with the 6-digit code shown on the TV")
        reply = call(envelope("PAIR", {"clientId": a.client_id, "deviceName": a.name, "code": a.code}))
        if reply["type"] != "PAIRED":
            sys.exit("Pairing failed")
        tokens[key] = reply["payload"]["token"]
        with open(TOKEN_FILE, "w") as f:
            json.dump(tokens, f)
        print("Paired; token saved to", TOKEN_FILE)

    cmd = a.cmd
    if cmd == "play":
        payload = {"mediaUrl": a.url, "position": a.position}
        if a.title: payload["title"] = a.title
        if a.type: payload["mediaType"] = a.type
        if a.mime: payload["mimeType"] = a.mime
        call(envelope("PLAY", payload))
    elif cmd == "queue":
        call(envelope("LOAD_QUEUE", {"items": [{"mediaUrl": u} for u in a.urls], "slideshowIntervalMs": a.slideshow, "repeat": a.repeat}))
    elif cmd == "seek":
        call(envelope("SEEK", {"position": a.ms}))
    elif cmd == "volume":
        call(envelope("SET_VOLUME", {"volume": a.level}))
    elif cmd == "speed":
        call(envelope("SET_SPEED", {"speed": a.value}))
    elif cmd == "raw":
        msg = json.loads(a.json); msg.setdefault("requestId", uuid.uuid4().hex[:8]); call(msg)
    elif cmd in ("disconnect", "forget"):
        call(envelope("DISCONNECT", {"forget": cmd == "forget"}))
        return
    else:
        mapping = {"pause": "PAUSE", "resume": "RESUME", "stop": "STOP", "next": "NEXT", "previous": "PREVIOUS",
                   "status": "GET_STATUS", "position": "GET_POSITION", "ping": "PING"}
        call(envelope(mapping[cmd]))

    deadline = time.time() + a.watch
    ws.sock.settimeout(0.5)
    while time.time() < deadline:
        try:
            print("<-", ws.recv())
        except socket.timeout:
            continue
        except ConnectionError as e:
            print(e)
            break


if __name__ == "__main__":
    main()
