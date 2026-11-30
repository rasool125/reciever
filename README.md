# Cast Receiver (Android TV / Google TV)

A native Android TV receiver for your own phone casting app. It advertises itself on the local
network, pairs with phones using a code or QR code, and plays video, music and photos from URLs
the phone sends. Playback uses AndroidX Media3, and status is reported back over a WebSocket.

- **Stack:** Kotlin, Jetpack Compose (Material 3), MVVM + StateFlow, Koin, Media3 ExoPlayer
  (+HLS/DASH, MediaSession), Java-WebSocket, NsdManager, kotlinx.serialization, DataStore, ZXing.
- **Protocol spec for the phone side:** [docs/PROTOCOL.md](docs/PROTOCOL.md)
- **Manual TV test plan:** [docs/TESTING_CHECKLIST.md](docs/TESTING_CHECKLIST.md)
- **Phone simulator for testing without the app:** [tools/cast_sender.py](tools/cast_sender.py) (Python 3, stdlib only)

> This app speaks its **own** protocol (`_xcast._tcp`). It is not a Google Cast receiver, and
> other casting apps (YouTube, Netflix, XCast, etc.) will not see it.

---

## Architecture

```
app/            ReceiverApplication (Koin + process lifecycle), MainActivity, ReceiverLifecycleObserver
data/           local/ DataStore settings + trusted devices · repository/ ReceiverRepositoryImpl (orchestrator)
domain/         model/ ReceiverState, ConnectionsState · repository/ interfaces · usecase/ ExecuteMediaCommandUseCase
network/
  protocol/     Envelope & payloads, ProtocolCodec, MediaUrlValidator, MediaPayloadMapper
  websocket/    ReceiverServer (Java-WebSocket transport) · ReceiverConnectionManager (sessions, auth, status push)
  pairing/      PairingManager (codes, tokens, brute-force limits), PairingUri (QR)
  discovery/    ReceiverDiscovery (NSD register + browse/resolve), DiscoveredReceiverRegistry (dedupe), NetworkMonitor
  http/         HttpImageLoader (photos & artwork)
media/
  player/       MediaPlayerManager → ExoMediaPlayerManager (single ExoPlayer, retries, timeouts), status mapping
  controller/   CastController → DefaultCastController (queue, photos, slideshow, auto-advance)
  service/      ReceiverPlaybackService (MediaSessionService, foreground type mediaPlayback)
ads/            AdManager (consent/enable gate), AdProvider, HousePromoAdProvider, AdPlacement
presentation/   home/ player/ settings/ components/ navigation/ theme/  (Compose, 960×540dp TV canvas)
di/             appModule, networkModule, mediaModule (Koin)
```

Data flow: phone → `JavaWebSocketReceiverServer` → `ReceiverConnectionManager` (auth/pairing/rate
limits) → `ExecuteMediaCommandUseCase` (validation) → `CastController` → `ExoMediaPlayerManager`.
State flows back the same way: `CastState` (StateFlow) is pushed as STATUS messages and drives the UI.

The required interfaces are all present and bound in Koin: `ReceiverDiscovery`, `ReceiverServer`,
`PairingManager`, `MediaPlayerManager`, `ReceiverRepository`, `AdManager`.

### Design decisions

- **No HTTP server on the TV.** The phone serves media and the TV only pulls it, so the TV listens on
  a single port (the WebSocket).
- **Toolchain pins.** AGP 9.5's built-in Kotlin is 2.2.10, so the libraries are pinned to versions
  compiled for Kotlin ≤ 2.2: kotlinx.serialization 1.9.0, Koin 4.1.1, coroutines 1.10.2. Lint flags
  newer versions; upgrade them together with Kotlin.
- **Fixed 960×540dp canvas.** The UI lays out on this canvas and scales it, so 720p, 1080p and 4K
  TVs render identically. Overscan margins are 48dp × 27dp.
- **Background behaviour.**
  - Video and photos pause when the app leaves the foreground.
  - Music keeps playing through the foreground media service, and the receiver stays reachable
    while it plays.
  - Otherwise all networking stops in the background.

## Security model

| Threat | Mitigation |
|---|---|
| Strangers controlling the TV | Only paired phones can send media commands. Codes are 6 digits, single-use, rotate every 5 min, and rotate after 5 wrong guesses. Sockets close after 3 wrong guesses or 30 s without authenticating. |
| Token theft from storage | Only SHA-256 hashes of the 256-bit tokens are stored. App backup is disabled. Tokens expire after 90 days unused. *Reset pairing* revokes all of them. |
| Reading local files / SSRF | Only `http(s)` URLs are accepted. Plain http is allowed only for LAN hosts. Loopback, credentials, `file:`, `content:` and similar are rejected, and the HTTP data source can't open file URIs even after a redirect. |
| Command injection | Closed command set. JSON is decoded into typed payloads, and unknown commands are rejected. Nothing executes code, touches files or runs shell commands. |
| Malformed input / DoS | 64 KiB frame limit, 30 msg/s per socket, max 4 sockets, decoding never throws, handler exceptions are contained, and images are capped at 40 MB and downsampled. |
| Internet exposure | Non-private peer addresses are rejected at the socket level. |

## Build & run

Requirements: Android Studio (Narwhal+/AGP 9.5), JDK 21 (bundled JBR works), Android SDK 37.

```bash
# Debug APK
./gradlew :app:assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # unit + real-socket integration tests
./gradlew :app:lintDebug
```

Windows without `java` on PATH: `set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr` first.

### Install on a TV

1. On the TV: Settings → Device Preferences → About → click **Build** 7× → Developer options →
   enable **USB debugging** / **Network debugging** (Google TV: also *Wireless debugging*).
2. `adb connect <tv-ip>:5555` (or pair via *Wireless debugging* on Android 11+ TVs).
3. `adb install -r app/build/outputs/apk/debug/app-debug.apk`, or press **Run** in Android Studio
   with the TV selected.
4. Launch **Cast Receiver** from the TV home screen's apps row.

Emulator: Device Manager → *Create Device* → **Television** (Android TV 1080p or Google TV), API 34+.
Phones can't reach the emulator directly; use `adb forward tcp:8088 tcp:8088` and the Python sender.

### Signed release APK / AAB

1. Create a keystore once (keep it safe and **never commit it**):
   ```bash
   keytool -genkeypair -v -keystore release.jks -alias castreceiver -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Create `keystore.properties` in the project root (it's read by `app/build.gradle.kts`; add it to `.gitignore`):
   ```properties
   storeFile=/absolute/path/to/release.jks
   storePassword=...
   keyAlias=castreceiver
   keyPassword=...
   ```
3. Build:
   ```bash
   ./gradlew :app:bundleRelease     # → app/build/outputs/bundle/release/app-release.aab  (Google Play)
   ./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk     (sideload)
   ```
   Without `keystore.properties` the release APK is unsigned. Android Studio's
   *Build → Generate Signed App Bundle / APK* wizard also works.
4. Before publishing:
   - Change `applicationId` (it's `com.example.casting_receiver`; Play rejects `com.example`).
   - Replace the privacy text in Settings with your published policy.
   - For a TV-only listing, keep `android.software.leanback` set to `required="true"`.

## Connecting your phone app

Full details are in [docs/PROTOCOL.md](docs/PROTOCOL.md). Minimal Kotlin (OkHttp) sketch for the phone:

```kotlin
// 1. Discover (phone needs ACCESS_LOCAL_NETWORK when targeting API 37+)
nsdManager.discoverServices("_xcast._tcp", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
// resolve → host, port, TXT "id" (stable receiver id) — or scan the QR: xcast://pair?id=..&host=..&port=..&code=..

// 2. Connect
val ws = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()
    .newWebSocket(Request.Builder().url("ws://$host:$port/").build(), listener)

fun send(type: String, payload: JSONObject? = null) = ws.send(JSONObject()
    .put("version", 1).put("type", type).put("requestId", UUID.randomUUID().toString())
    .apply { if (payload != null) put("payload", payload) }.toString())

// 3. Authenticate: token from a previous PAIRED, else pair with the TV's code
send("CONNECT", JSONObject().put("clientId", installId).put("deviceName", Build.MODEL).put("token", savedToken))
// on CONNECTED{authenticated:false} → send("PAIR", JSONObject().put("clientId", installId).put("code", userCode))
// on PAIRED → save payload.token keyed by payload.receiver.receiverId

// 4. Cast (local files: serve from an HTTP server on the phone with Range support)
send("PLAY", JSONObject()
    .put("mediaUrl", "http://$phoneWifiIp:8090/m/$randomId/video.mp4")
    .put("title", "My Video").put("mimeType", "video/mp4").put("mediaType", "video").put("position", 0))

// 5. Listen for STATUS pushes (playbackState, position, duration, error…) in listener.onMessage
```

`NsdReceiverDiscovery.discover()` and `DiscoveredReceiverRegistry` in this repo handle resolve
queuing, API 34+ `ServiceInfoCallback`, IPv4 preference and de-duplication, and can be copied
into the phone app as-is.

## Advertising

`AdManager` gates every request:
- nothing is requested when ads are disabled in Settings;
- providers that need consent are blocked until consent is `GRANTED` or `NOT_REQUIRED`;
- video ads only ever play *between* items (pre-roll / between-items), never over playback;
- failures are swallowed, so ads can't break casting.

The default `HousePromoAdProvider` shows first-party tips only. It makes no network calls, records
no impressions and generates no revenue.

To monetise:
- **Video ads:** Google's **IMA SDK** is the supported route for TV video ads. Add
  `androidx.media3:media3-exoplayer-ima`, implement an `AdProvider` that returns
  `AdContent.VideoAdTag`, and play it with an `ImaAdsLoader`. IMA on Android TV has its own
  requirements, such as remote-navigable skip buttons, so check Google's current CTV guidance.
- **Display ads:** the standard Google Mobile Ads (AdMob) SDK is not documented as supporting
  Android TV, so it is intentionally not included. Use a CTV-capable ad network instead.
- **Consent:** where consent is required (EEA/UK), integrate a consent platform such as Google
  UMP and map its result to `SettingsRepository.setAdConsent`. The Settings toggle is a placeholder.
- **Policy:** follow Google Play's Ads and Families policies for TV apps.

## Tests

`./gradlew :app:testDebugUnitTest` runs 68 JVM tests:

| Suite | Covers |
|---|---|
| `ProtocolCodecTest` | Envelope parsing, the documented PLAY example, invalid JSON, unknown commands, version, size limit |
| `MediaUrlValidatorTest` / `MediaPayloadMapperTest` | Schemes, LAN vs internet http, loopback, credentials, type and format inference, sanitising |
| `DefaultPairingManagerTest` | Code format, single use, expiry, lockout, token issue/validate/revoke/TTL, hashing, eviction |
| `ReceiverConnectionManagerTest` | Auth gating, pairing flow, token reconnect + stale-socket replacement, timeouts, rate limits, status throttling |
| `WebSocketIntegrationTest` | **Real sockets**: pair → PLAY → reconnect with token, garbage frames, connection limit, peer filtering |
| `DefaultCastControllerTest` | Queue, auto-advance, previous/repeat, slideshow, image failure, background policy, ad-break placement |
| `PlaybackStatusMapperTest` / `DiscoveredReceiverRegistryTest` | Player state mapping, error mapping, 4xx fail-fast, discovery de-duplication |

Manual end-to-end with the Python sender:

```bash
adb forward tcp:8088 tcp:8088            # or use the TV's IP directly
python tools/cast_sender.py --host 127.0.0.1 --code <code on TV> play https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4 --title "Big Buck Bunny"
python tools/cast_sender.py --host 127.0.0.1 pause | resume | seek 60000 | volume 0.5 | status | stop
```
