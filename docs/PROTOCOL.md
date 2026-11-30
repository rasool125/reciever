# Cast Receiver protocol — v1

This is the contract between your **phone casting app (sender)** and the **TV receiver**.
Everything here is implemented in `app/src/main/java/com/example/casting_receiver/network/`.
A reference sender lives in [`tools/cast_sender.py`](../tools/cast_sender.py).

> This is a custom protocol. It is **not** Google Cast, DIAL or DLNA, and third-party casting apps
> will not find this receiver.

---

## 1. Discovery (DNS-SD / mDNS)

The receiver registers a DNS-SD service while it is running and the TV has a network:

| Field        | Value                                                          |
|--------------|----------------------------------------------------------------|
| Service type | `_xcast._tcp`                                                  |
| Service name | The receiver name (Settings → Receiver name). NSD may append ` (2)` on a name clash. |
| Port         | WebSocket port (default **8088**)                              |

TXT record:

| Key     | Example                                  | Meaning                                    |
|---------|------------------------------------------|--------------------------------------------|
| `id`    | `353790be-48eb-4816-817d-dc3b573dd864`   | **Stable receiver id**. Use this to de-duplicate, never the IP or name. |
| `name`  | `Living Room TV`                          | Display name                               |
| `ver`   | `1`                                       | Protocol version                           |
| `ip`    | `192.168.1.20`                            | IPv4 at registration time (prefer the resolved address) |
| `port`  | `8088`                                    | WebSocket port                             |
| `caps`  | `video,audio,image,hls,dash,queue,seek,volume,speed,tracks` | Capabilities          |
| `pair`  | `code`                                    | Pairing method                             |
| `model` | `BRAVIA 4K`                               | Device model                               |

The receiver re-registers automatically when its IP, port or name changes. Sender guidance:

- Browse `_xcast._tcp`, resolve each service, and key results by TXT `id`. The same TV can appear several times: IPv4 and IPv6, several interfaces, or a renamed service.
- Prefer an IPv4 address. `NsdReceiverDiscovery.discover()` and `DiscoveredReceiverRegistry` in this repo implement exactly that, and you can copy them into the phone app.
- Stop browsing after about 15 s and offer a manual "enter IP" fallback. Some routers block multicast (AP/client isolation).
- **Android 17 / targetSdk 37+**: the phone app needs the runtime permission `android.permission.ACCESS_LOCAL_NETWORK` for NSD and LAN sockets.

## 2. Transport

- WebSocket at `ws://<tv-ip>:<port>/`. Only text frames carry protocol messages; binary frames get an error.
- Only peers from private, link-local or loopback addresses are accepted (closed with `1008` otherwise).
- At most **4** sockets at once (additional ones are closed with `1013 Receiver busy`).
- Max message size **64 KiB**; max **30 messages/s** per socket (excess gets `RATE_LIMITED`, repeated abuse closes the socket).
- WebSocket ping/pong runs every 20 s. Dead sockets are dropped, and the app-level `PING` is optional.
- An unauthenticated socket must finish `CONNECT`(with token) or `PAIR` within **30 s**.

## 3. Envelope

Every message in both directions:

```json
{ "version": 1, "type": "PLAY", "requestId": "12345", "payload": { } }
```

- `version` — protocol version; the receiver rejects versions higher than it supports (`UNSUPPORTED_VERSION`).
- `type` — command or response type (see below).
- `requestId` — optional, set by the sender; echoed on the direct reply. Unsolicited `STATUS` pushes have none.
- `payload` — optional JSON object.

Unknown payload fields are ignored, so you can add fields without breaking older receivers. All positions and durations are **milliseconds**.

## 4. Session & pairing

```
Phone                                   TV
  | -- CONNECT {clientId, deviceName, token?} -->
  | <-- CONNECTED {authenticated, pairingRequired, receiver{...}}
  |        (if token valid: also STATUS)
  |
  | -- PAIR {clientId, deviceName, code} ----->     (only when not authenticated)
  | <-- PAIRED {token, receiver{...}}
  | <-- STATUS ...
  |
  | -- PLAY / PAUSE / ... ------------------->
  | <-- ACK | ERROR (same requestId)
  | <-- STATUS (pushed on changes, ~1/s while playing)
```

- `clientId`: generate a UUID once per phone install and keep it. Allowed pattern: `^[A-Za-z0-9._:-]{1,128}$`.
- **Pairing code**: 6 digits shown on the TV and embedded in the QR code. Codes are single-use and rotate every 5 minutes by default (configurable 2–30 min).
- **Brute-force limits**: after 5 wrong guesses the code rotates (`TOO_MANY_ATTEMPTS`), and a socket is closed after 3 wrong guesses.
- **Session token**: 64 hex characters. Store it per `receiverId` and reconnect with `CONNECT { clientId, token }`. Tokens expire after 90 days unused and are revoked by *Reset pairing* on the TV or `DISCONNECT {forget:true}`. If a token is rejected you get `CONNECTED {authenticated:false}` followed by `ERROR INVALID_TOKEN`; pair again.
- Reconnecting with the same `clientId` replaces the older socket, which receives `DISCONNECTED {reason:"replaced"}`.

### QR code content

```
xcast://pair?v=1&id=<receiverId>&name=<urlencoded name>&host=<ip>&port=<port>&code=<6 digits>
```

Scan → connect to `ws://host:port/` → `CONNECT` → `PAIR` with `code`.

## 5. Commands (phone → TV)

| Type          | Auth | Payload                                                                 | Reply |
|---------------|------|-------------------------------------------------------------------------|-------|
| `CONNECT`     | no   | `{clientId, deviceName?, appVersion?, token?}`                          | `CONNECTED` |
| `PAIR`        | no   | `{clientId, deviceName?, code}`                                         | `PAIRED` / `ERROR` |
| `PING`        | no   | –                                                                       | `PONG` |
| `DISCONNECT`  | no   | `{forget?: bool}` — `forget` revokes this phone's token                | `DISCONNECTED`, then close |
| `PLAY`        | yes  | `MediaPayload` (below)                                                  | `ACK` / `ERROR` |
| `LOAD_QUEUE`  | yes  | `{items: [MediaPayload], startIndex?, slideshowIntervalMs?, repeat?}`   | `ACK` / `ERROR` |
| `PAUSE`       | yes  | –                                                                       | `ACK` |
| `RESUME`      | yes  | –                                                                       | `ACK` |
| `STOP`        | yes  | –                                                                       | `ACK` |
| `SEEK`        | yes  | `{position}`                                                            | `ACK` |
| `SET_VOLUME`  | yes  | `{volume: 0.0–1.0, muted?}` (player volume, not TV system volume)      | `ACK` |
| `SET_SPEED`   | yes  | `{speed: 0.25–4.0}`                                                     | `ACK` |
| `NEXT` / `PREVIOUS` | yes | –                                                               | `ACK` |
| `SELECT_TRACK`| yes  | `{trackType: "audio"\|"text", trackId?}` — `trackId:null` turns subtitles off | `ACK` |
| `GET_STATUS`  | yes  | –                                                                       | `STATUS` |
| `GET_POSITION`| yes  | –                                                                       | `POSITION {position, duration, buffered}` |

### MediaPayload

```json
{
  "mediaUrl": "http://192.168.1.10:8090/m/7f3a.../video.mp4",
  "title": "My Video",
  "mimeType": "video/mp4",
  "mediaType": "video",
  "position": 0,
  "artist": "…", "album": "…",
  "artworkUrl": "http://192.168.1.10:8090/m/…/cover.jpg",
  "subtitles": [{ "url": "http://…/sub.vtt", "mimeType": "text/vtt", "language": "en", "label": "English" }],
  "autoPlay": true
}
```

- `mediaType`: `video` | `audio` | `image`. If omitted it is inferred from `mimeType`, then from the file extension. `.m3u8` and `.mpd` are treated as video, and anything unknown is attempted as video.
- HLS is detected from `application/x-mpegURL`, `application/vnd.apple.mpegurl` or `.m3u8`. DASH is detected from `application/dash+xml` or `.mpd`.
- Subtitle MIME types: `text/vtt`, `application/x-subrip`, `application/ttml+xml`, `text/x-ssa`.

### URL rules (validated on the TV)

- Only `http` and `https`. `file:`, `content:`, `data:`, `javascript:`, `rtsp:` and similar schemes are rejected (`INVALID_URL`).
- Plain `http` is accepted only for local-network hosts: 10/8, 172.16/12, 192.168/16, 169.254/16, 100.64/10, IPv6 ULA and link-local, and `*.local`. Internet media must use `https` unless the TV user enables *Allow HTTP internet media* in Settings.
- Loopback (`127.0.0.1`, `localhost`, `::1`) and URLs with credentials (`user:pass@`) are rejected.
- At most 4096 characters, and no spaces or control characters (percent-encode them).

## 6. Responses (TV → phone)

| Type              | Payload |
|-------------------|---------|
| `CONNECTED`       | `{authenticated, pairingRequired, receiver: {receiverId, receiverName, protocolVersion, capabilities}}` |
| `PAIRED`          | `{token, receiver}` |
| `ACK`             | `{command, accepted, message?}` |
| `STATUS`          | see below |
| `POSITION`        | `{position, duration, buffered}` |
| `PONG`            | – |
| `DISCONNECTED`    | `{reason}` — `client_request`, `receiver_request`, `receiver_stopped`, `pairing_reset`, `replaced`, `receiver_restarting` |
| `ERROR`           | `{code, message, command?}` |

### STATUS

```json
{
  "receiverId": "…", "connectionState": "CONNECTED",
  "playbackState": "PLAYING",
  "mediaUrl": "…", "mediaTitle": "My Video", "mediaType": "video",
  "position": 12000, "duration": 596459, "buffered": 30000, "isBuffering": false,
  "volume": 1.0, "muted": false, "speed": 1.0,
  "queueIndex": 0, "queueSize": 1,
  "tracks": [{"id": "1:0", "type": "audio", "label": "English", "language": "en", "selected": true}],
  "error": {"code": "NETWORK_ERROR", "message": "Can't reach the media server…"}
}
```

`playbackState`: `IDLE`, `LOADING`, `BUFFERING`, `PLAYING`, `PAUSED`, `ENDED`, `ERROR`.

STATUS is pushed **immediately** when state, item, queue, volume, speed, tracks, error or duration change, and **at most once per second** for position progress while playing or buffering. Nothing is sent while paused or idle.

**Ordering guarantee:** a command's `ACK` or `ERROR` is always sent before any `STATUS` that the command caused. Images report `PLAYING` while displayed and `PAUSED` when the slideshow is paused.

### Error codes

`INVALID_JSON`, `INVALID_MESSAGE`, `UNSUPPORTED_VERSION`, `UNSUPPORTED_COMMAND`, `INVALID_PAYLOAD`,
`NOT_AUTHENTICATED`, `PAIRING_FAILED`, `PAIRING_CODE_EXPIRED`, `TOO_MANY_ATTEMPTS`, `INVALID_TOKEN`,
`INVALID_URL`, `UNSUPPORTED_MEDIA`, `NO_ACTIVE_MEDIA`, `MESSAGE_TOO_LARGE`, `RATE_LIMITED`,
`RECEIVER_BUSY`, `PLAYBACK_ERROR`, `MEDIA_TIMEOUT`, `NETWORK_ERROR`, `INTERNAL_ERROR`.

Playback errors arrive inside `STATUS.error` with `playbackState: "ERROR"`:

- `NETWORK_ERROR` — the receiver already retried 3 times with back-off before reporting.
- `MEDIA_TIMEOUT` — the media was not ready within 45 s.
- `INVALID_URL` — HTTP 4xx from the media server.
- `UNSUPPORTED_MEDIA` — codec or container not supported by this TV.

## 7. Serving local media from the phone

The TV pulls media from the URL you send. For files on the phone, run an HTTP server in the phone app:

- Bind to the phone's Wi-Fi IPv4 address and send that address in `mediaUrl`, never `localhost`.
- **Support `Range` requests**: return `206 Partial Content` with `Content-Range`, send `Accept-Ranges: bytes`, and send the correct `Content-Length` and `Content-Type`. ExoPlayer needs ranges to seek and to read MP4 `moov` atoms at the end of the file.
- Use unguessable paths per shared item, e.g. `/m/<random-128-bit-id>/<name>`. Only serve items the user picked and stop the server when casting ends.
- Keep the server alive while casting, using a foreground service on the phone. If it dies mid-stream the TV retries 3 times, then shows "Can't reach the media server".
