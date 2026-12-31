"""Idle Fantasy cloud save sync server.

Stores one save bundle per sync key so a player's phone, PC (Steam or itch) and the browser
version can share their characters. The game sends the bundle gzipped and the server keeps it
as opaque bytes: it never reads saves. Sync is opt-in in the game; nothing reaches this server
until a player turns it on.

Keys are 20 characters from an alphabet without look-alikes (no 0/O, 1/I) and are stored only
as SHA-256 hashes. A linked device can mint a short pairing code (XXXX-YYYY, 10 minutes, one
use) that a new device trades for the key, so nobody types the long key.

Endpoints (JSON unless noted; the key goes in "Authorization: Bearer <key>"):
    POST   /v1/keys          new key                              201 {"key"}
    GET    /v1/save/meta     revision of the stored bundle        200 {"revision", "updated_at", "device"} or 404
    GET    /v1/save          the bundle (application/gzip)        200, X-Revision/X-Updated-At/X-Device headers, or 404
    PUT    /v1/save          upload; X-Base-Revision must equal   200 {"revision", "updated_at"}
                             the stored revision (0 = none yet)   409 {"revision", "updated_at", "device"} when it doesn't
    DELETE /v1/save          forget the key and its bundle        204
    POST   /v1/pair          pairing code for this key            201 {"code", "expires_at"}
    POST   /v1/pair/claim    {"code"} -> the key, once            200 {"key"} or 404
    GET    /v1/health        liveness                             200

Run: python3 server.py (env IF_SYNC_DB, IF_SYNC_PORT, IF_SYNC_TRUST_PROXY=1 behind a reverse proxy).
Standard library only, so the Docker image is just the interpreter and this file.
"""
import hashlib
import json
import os
import re
import secrets
import sqlite3
import threading
import time
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
KEY_LEN = 20
PAIR_LEN = 8
PAIR_TTL_MS = 10 * 60 * 1000
MAX_BUNDLE_BYTES = 10 * 1024 * 1024
MAX_DEVICE_LEN = 64

# (requests, window seconds) per client IP.
LIMITS = {
    "keys": (20, 3600),
    "claim": (20, 600),
    "any": (600, 600),
}


def now_ms():
    return int(time.time() * 1000)


def new_code(length):
    return "".join(secrets.choice(ALPHABET) for _ in range(length))


def normalize(code):
    """Uppercase, without dashes or spaces; None unless every character is in the alphabet."""
    cleaned = re.sub(r"[\s-]", "", code or "").upper()
    return cleaned if cleaned and all(c in ALPHABET for c in cleaned) else None


def is_whole_gzip(data):
    """True when data is a complete gzip stream with a matching checksum, read in pieces so a
    small upload can't expand into a huge one in memory."""
    d = zlib.decompressobj(zlib.MAX_WBITS | 16)
    tail = data
    try:
        while not d.eof:
            out = d.decompress(tail, 1 << 20)
            tail = d.unconsumed_tail
            if not tail and not out:
                break
    except zlib.error:
        return False
    return d.eof


def key_hash(key):
    return hashlib.sha256(key.encode()).hexdigest()


class Store:
    def __init__(self, path):
        self.lock = threading.Lock()
        self.db = sqlite3.connect(path, check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS keys (key_hash TEXT PRIMARY KEY, created_at INTEGER NOT NULL);
            CREATE TABLE IF NOT EXISTS saves (
                key_hash TEXT PRIMARY KEY, revision INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                device TEXT NOT NULL, data BLOB NOT NULL);
            -- A pairing row holds the key itself for its ten minutes: the claiming device needs it.
            CREATE TABLE IF NOT EXISTS pairs (code TEXT PRIMARY KEY, key TEXT NOT NULL, expires_at INTEGER NOT NULL);
            """
        )
        self.db.commit()

    def create_key(self):
        with self.lock:
            while True:
                key = new_code(KEY_LEN)
                try:
                    self.db.execute("INSERT INTO keys VALUES (?, ?)", (key_hash(key), now_ms()))
                    self.db.commit()
                    return key
                except sqlite3.IntegrityError:
                    continue

    def key_exists(self, key):
        with self.lock:
            return self.db.execute("SELECT 1 FROM keys WHERE key_hash = ?", (key_hash(key),)).fetchone() is not None

    def meta(self, key):
        with self.lock:
            return self.db.execute(
                "SELECT revision, updated_at, device FROM saves WHERE key_hash = ?", (key_hash(key),)
            ).fetchone()

    def load(self, key):
        with self.lock:
            return self.db.execute(
                "SELECT revision, updated_at, device, data FROM saves WHERE key_hash = ?", (key_hash(key),)
            ).fetchone()

    def store(self, key, base, device, data):
        """(True, revision, updated_at) on success, (False, current row) when base is stale."""
        h = key_hash(key)
        with self.lock:
            row = self.db.execute("SELECT revision, updated_at, device FROM saves WHERE key_hash = ?", (h,)).fetchone()
            current = row[0] if row else 0
            if base != current:
                return False, row
            revision, updated = current + 1, now_ms()
            self.db.execute(
                "INSERT INTO saves VALUES (?, ?, ?, ?, ?) ON CONFLICT(key_hash) DO UPDATE SET "
                "revision = excluded.revision, updated_at = excluded.updated_at, "
                "device = excluded.device, data = excluded.data",
                (h, revision, updated, device, data),
            )
            self.db.commit()
            return True, (revision, updated)

    def delete(self, key):
        h = key_hash(key)
        with self.lock:
            self.db.execute("DELETE FROM saves WHERE key_hash = ?", (h,))
            self.db.execute("DELETE FROM keys WHERE key_hash = ?", (h,))
            self.db.execute("DELETE FROM pairs WHERE key = ?", (key,))
            self.db.commit()

    def create_pair(self, key):
        with self.lock:
            self.db.execute("DELETE FROM pairs WHERE expires_at < ?", (now_ms(),))
            expires = now_ms() + PAIR_TTL_MS
            while True:
                code = new_code(PAIR_LEN)
                try:
                    self.db.execute("INSERT INTO pairs VALUES (?, ?, ?)", (code, key, expires))
                    self.db.commit()
                    return code, expires
                except sqlite3.IntegrityError:
                    continue

    def claim_pair(self, code):
        with self.lock:
            self.db.execute("DELETE FROM pairs WHERE expires_at < ?", (now_ms(),))
            row = self.db.execute("SELECT key FROM pairs WHERE code = ?", (code,)).fetchone()
            if row is None:
                self.db.commit()
                return None
            self.db.execute("DELETE FROM pairs WHERE code = ?", (code,))
            self.db.commit()
            return row[0]


class RateLimiter:
    def __init__(self):
        self.lock = threading.Lock()
        self.hits = {}

    def allow(self, bucket, ip):
        limit, window = LIMITS[bucket]
        now = time.monotonic()
        with self.lock:
            recent = [t for t in self.hits.get((bucket, ip), []) if now - t < window]
            if len(recent) >= limit:
                self.hits[(bucket, ip)] = recent
                return False
            recent.append(now)
            self.hits[(bucket, ip)] = recent
            return True


def make_handler(store, limiter, trust_proxy):
    class Handler(BaseHTTPRequestHandler):
        server_version = "IdleFantasySync/1"

        def log_message(self, fmt, *args):
            pass

        def client_ip(self):
            forwarded = self.headers.get("X-Forwarded-For", "")
            if trust_proxy and forwarded:
                return forwarded.split(",")[0].strip()
            return self.client_address[0]

        def reply(self, status, body=None, headers=None, raw=None, content_type="application/json"):
            payload = raw if raw is not None else (json.dumps(body).encode() if body is not None else b"")
            self.send_response(status)
            if payload:
                self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(payload)))
            for name, value in (headers or {}).items():
                self.send_header(name, value)
            self.end_headers()
            if payload:
                self.wfile.write(payload)

        def read_body(self, limit):
            length = int(self.headers.get("Content-Length") or 0)
            if length > limit:
                # Drain a modest overshoot so the client reads the 413 instead of a broken pipe.
                if length <= limit * 4:
                    while length > 0:
                        chunk = self.rfile.read(min(length, 1 << 16))
                        if not chunk:
                            break
                        length -= len(chunk)
                else:
                    self.close_connection = True
                return None
            data = self.rfile.read(length) if length > 0 else b""
            # A connection that drops mid-upload ends the read early; keeping that would store a cut-off save.
            if len(data) < length:
                self.close_connection = True
                return b""
            return data

        def bearer_key(self):
            auth = self.headers.get("Authorization", "")
            key = normalize(auth[7:]) if auth.startswith("Bearer ") else None
            return key if key and len(key) == KEY_LEN and store.key_exists(key) else None

        def route(self, method):
            ip = self.client_ip()
            if not limiter.allow("any", ip):
                return self.reply(429, {"error": "rate_limited"})
            path = self.path.split("?", 1)[0]
            if method == "GET" and path == "/v1/health":
                return self.reply(200, {"ok": True})
            if method == "POST" and path == "/v1/keys":
                if not limiter.allow("keys", ip):
                    return self.reply(429, {"error": "rate_limited"})
                return self.reply(201, {"key": store.create_key()})
            if method == "POST" and path == "/v1/pair/claim":
                if not limiter.allow("claim", ip):
                    return self.reply(429, {"error": "rate_limited"})
                try:
                    code = normalize(json.loads(self.read_body(4096) or b"{}").get("code"))
                except (ValueError, AttributeError):
                    code = None
                key = store.claim_pair(code) if code and len(code) == PAIR_LEN else None
                return self.reply(200, {"key": key}) if key else self.reply(404, {"error": "invalid_code"})

            key = self.bearer_key()
            if key is None:
                return self.reply(401, {"error": "unknown_key"})
            if method == "GET" and path == "/v1/save/meta":
                row = store.meta(key)
                if row is None:
                    return self.reply(404, {"error": "no_save"})
                return self.reply(200, {"revision": row[0], "updated_at": row[1], "device": row[2]})
            if method == "GET" and path == "/v1/save":
                row = store.load(key)
                if row is None:
                    return self.reply(404, {"error": "no_save"})
                return self.reply(200, raw=bytes(row[3]), content_type="application/gzip", headers={
                    "X-Revision": str(row[0]), "X-Updated-At": str(row[1]), "X-Device": row[2],
                })
            if method == "PUT" and path == "/v1/save":
                try:
                    base = int(self.headers.get("X-Base-Revision", ""))
                except ValueError:
                    return self.reply(400, {"error": "missing_base_revision"})
                device = "".join(c for c in self.headers.get("X-Device", "") if c.isprintable())[:MAX_DEVICE_LEN]
                data = self.read_body(MAX_BUNDLE_BYTES)
                if data is None:
                    return self.reply(413, {"error": "too_large"})
                if not data:
                    return self.reply(400, {"error": "empty"})
                if not is_whole_gzip(data):
                    return self.reply(400, {"error": "corrupt"})
                ok, result = store.store(key, base, device, data)
                if ok:
                    return self.reply(200, {"revision": result[0], "updated_at": result[1]})
                row = result
                return self.reply(409, {"revision": row[0] if row else 0, "updated_at": row[1] if row else 0,
                                        "device": row[2] if row else ""})
            if method == "DELETE" and path == "/v1/save":
                store.delete(key)
                return self.reply(204)
            if method == "POST" and path == "/v1/pair":
                code, expires = store.create_pair(key)
                return self.reply(201, {"code": f"{code[:4]}-{code[4:]}", "expires_at": expires})
            return self.reply(404, {"error": "not_found"})

        def do_GET(self):
            self.route("GET")

        def do_POST(self):
            self.route("POST")

        def do_PUT(self):
            self.route("PUT")

        def do_DELETE(self):
            self.route("DELETE")

    return Handler


def make_server(db_path, port, trust_proxy=False, host="0.0.0.0"):
    return ThreadingHTTPServer((host, port), make_handler(Store(db_path), RateLimiter(), trust_proxy))


if __name__ == "__main__":
    db = os.environ.get("IF_SYNC_DB", "/data/sync.db")
    port = int(os.environ.get("IF_SYNC_PORT", "8080"))
    trust = os.environ.get("IF_SYNC_TRUST_PROXY") == "1"
    print(f"Idle Fantasy sync server on :{port}, database {db}", flush=True)
    make_server(db, port, trust).serve_forever()
