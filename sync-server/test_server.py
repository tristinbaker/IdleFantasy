"""Tests for the sync server: python3 -m unittest test_server (from this folder)."""
import gzip
import json
import os
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

import server


class SyncServerTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.httpd = server.make_server(os.path.join(self.tmp.name, "sync.db"), 0, host="127.0.0.1")
        self.base = f"http://127.0.0.1:{self.httpd.server_address[1]}"
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
        self.tmp.cleanup()

    def call(self, method, path, key=None, body=None, headers=None):
        data = json.dumps(body).encode() if isinstance(body, dict) else body
        req = urllib.request.Request(self.base + path, data=data, method=method)
        if key:
            req.add_header("Authorization", f"Bearer {key}")
        for name, value in (headers or {}).items():
            req.add_header(name, value)
        try:
            with urllib.request.urlopen(req) as resp:
                return resp.status, resp.read(), dict(resp.headers)
        except urllib.error.HTTPError as e:
            with e:
                return e.code, e.read(), dict(e.headers)

    def new_key(self):
        status, body, _ = self.call("POST", "/v1/keys")
        self.assertEqual(201, status)
        return json.loads(body)["key"]

    def put(self, key, base, data, device="Pixel 8"):
        return self.call("PUT", "/v1/save", key, data, {"X-Base-Revision": str(base), "X-Device": device})

    def test_keys_avoid_look_alike_characters(self):
        key = self.new_key()
        self.assertEqual(server.KEY_LEN, len(key))
        self.assertFalse(set(key) & set("01OI"))

    def test_upload_then_download_round_trips_the_bundle(self):
        key = self.new_key()
        self.assertEqual(404, self.call("GET", "/v1/save/meta", key)[0])
        bundle = gzip.compress(b'{"slots":{}}')

        status, body, _ = self.put(key, 0, bundle)
        self.assertEqual(200, status)
        self.assertEqual(1, json.loads(body)["revision"])

        status, body, headers = self.call("GET", "/v1/save", key)
        self.assertEqual(200, status)
        self.assertEqual(bundle, body)
        self.assertEqual("1", headers["X-Revision"])
        self.assertEqual("Pixel 8", headers["X-Device"])
        meta = json.loads(self.call("GET", "/v1/save/meta", key)[1])
        self.assertEqual(1, meta["revision"])

    def test_an_upload_on_a_stale_revision_is_refused(self):
        key = self.new_key()
        self.put(key, 0, b"first")
        self.put(key, 1, b"second", device="PC")

        status, body, _ = self.put(key, 1, b"stale")
        self.assertEqual(409, status)
        current = json.loads(body)
        self.assertEqual(2, current["revision"])
        self.assertEqual("PC", current["device"])
        self.assertEqual(b"second", self.call("GET", "/v1/save", key)[1])

    def test_unknown_keys_and_oversized_bundles_are_rejected(self):
        self.assertEqual(401, self.call("GET", "/v1/save/meta", "A" * server.KEY_LEN)[0])
        key = self.new_key()
        status, _, _ = self.put(key, 0, b"x" * (server.MAX_BUNDLE_BYTES + 1))
        self.assertEqual(413, status)

    def test_a_pairing_code_hands_over_the_key_once(self):
        key = self.new_key()
        status, body, _ = self.call("POST", "/v1/pair", key)
        self.assertEqual(201, status)
        code = json.loads(body)["code"]
        self.assertRegex(code, r"^[A-Z2-9]{4}-[A-Z2-9]{4}$")

        status, body, _ = self.call("POST", "/v1/pair/claim", body={"code": code.lower()})
        self.assertEqual(200, status)
        self.assertEqual(key, json.loads(body)["key"])
        self.assertEqual(404, self.call("POST", "/v1/pair/claim", body={"code": code})[0])

    def test_keys_are_stored_hashed(self):
        key = self.new_key()
        self.put(key, 0, b"bundle")
        db_path = os.path.join(self.tmp.name, "sync.db")
        raw = open(db_path, "rb").read() + (open(db_path + "-wal", "rb").read() if os.path.exists(db_path + "-wal") else b"")
        self.assertNotIn(key.encode(), raw)

    def test_delete_forgets_the_key(self):
        key = self.new_key()
        self.put(key, 0, b"bundle")
        self.assertEqual(204, self.call("DELETE", "/v1/save", key)[0])
        self.assertEqual(401, self.call("GET", "/v1/save/meta", key)[0])

    def test_pair_claims_are_rate_limited(self):
        limit = server.LIMITS["claim"][0]
        for _ in range(limit):
            self.assertEqual(404, self.call("POST", "/v1/pair/claim", body={"code": "AAAA-BBBB"})[0])
        self.assertEqual(429, self.call("POST", "/v1/pair/claim", body={"code": "AAAA-BBBB"})[0])


if __name__ == "__main__":
    unittest.main()
