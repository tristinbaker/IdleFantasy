# Idle Fantasy sync server

Optional cloud save sync for Idle Fantasy: one save bundle per sync key, shared between the
Android app and the PC builds (Steam and itch). The game uploads its three save slots gzipped
and the server stores them as opaque bytes; it never reads a save. Players turn sync on in
Settings, and nothing reaches the server until they do.

Standard library Python only (`server.py`), SQLite for storage. See the docstring at the top of
`server.py` for the API.

## Run it

Copy `server.py`, `Dockerfile` and `compose.yml` into a folder on the server, then:

```bash
docker compose up -d --build
```

The container listens on port 8080, published on 8085. Point the reverse proxy for
`idlefantasy-sync.tristinbaker.xyz` at `http://<server>:8085` with HTTPS; the game only talks
to it over HTTPS. `IF_SYNC_TRUST_PROXY=1` (set in `compose.yml`) makes rate limits use the
client address from `X-Forwarded-For`, so leave the port unreachable from outside except
through the proxy. Uploads can be up to 10 MB, so allow at least that through the proxy (for
nginx-based proxies, `client_max_body_size 16m;`).

Check it with `curl http://<server>:8085/v1/health`, which answers `{"ok": true}`.

The database lives in the `sync-data` volume (`/data/sync.db`). To back it up:

```bash
docker compose exec idlefantasy-sync python3 -c "import sqlite3; sqlite3.connect('/data/sync.db').backup(sqlite3.connect('/data/backup.db'))"
docker compose cp idlefantasy-sync:/data/backup.db ./sync-backup.db
```

## Run your own

Players can sync through their own copy of this server instead of the official one. In the
game: Settings, Cloud save sync, Sync server, My own server, then the server's address. Every
device that shares the saves must point at the same server, and the setting can only change
while sync is off.

The game only connects over HTTPS, so put the container behind something that serves a
certificate: a reverse proxy you already run, Caddy (automatic certificates), or Tailscale's
HTTPS for a server only your own devices reach. Keep `IF_SYNC_TRUST_PROXY=1` only when a proxy
sits in front and sets `X-Forwarded-For`; drop it if clients connect to the container directly.

A minimal Caddy setup in front of the compose file above:

```
sync.example.com {
    reverse_proxy localhost:8085
}
```

## Limits

- Bundles up to 10 MB (gzipped). Saves are JSON and compress well, so this leaves lots of room.
- Per client address: 20 new keys an hour, 20 pairing-code attempts per 10 minutes, 600
  requests per 10 minutes overall.
- Pairing codes (XXXX-YYYY) last 10 minutes and work once.
- Keys are kept only as SHA-256 hashes. A pairing row holds its key for those 10 minutes,
  because the new device needs it.

## Tests

```bash
python3 -m unittest test_server
```
