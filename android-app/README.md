# TrafficLedger — Android Local VPN Traffic Collector & Report Viewer

A native Android application written in **Kotlin** and **Jetpack Compose** that runs a local `VpnService` to intercept outbound DNS, HTTP, and TLS SNI requests, attribute each request to its source application, aggregate base-domain and IP hit counts through a **4,056-entry in-memory LRU cache** before batch-persisting to **SQLite (Room)**, and render **Hourly, Daily, Weekly, and Monthly** reports with database cleanup and CSV export.

## Key Features

- **Local VPN Packet Interceptor (`LocalTrafficVpnService`)**:
  - Creates a local TUN interface (`10.10.0.2/32`) with routes `0.0.0.0/0` and excludes its own package (`addDisallowedApplication`) to prevent routing loops.
  - Inspects **UDP/53 DNS** queries and responses to capture queried domains and correlate returned IPv4 addresses to hostnames.
  - Inspects **TCP/80 HTTP** payloads to extract `Host` header + request path (`http://host/path`).
  - Inspects **TCP/443 TLS ClientHello** handshakes to extract the **SNI hostname** without breaking TLS or requiring root/MITM certificates.
  - Forwards UDP and TCP traffic over `VpnService.protect()`ed sockets so apps retain normal internet connectivity.
- **Source App Attribution (`AppAttributionResolver`)**:
  - Uses `ConnectivityManager.getConnectionOwnerUid()` (Android 10+ / API 29+) and `/proc/net/tcp` + `/proc/net/udp` socket-table fallback (API 26–28) + `PackageManager` (with `QUERY_ALL_PACKAGES`) to map every packet flow to the originating app name and package ID.
- **4,056-Domain In-Memory Lookup Cache (`DomainHitCache`)**:
  - Fixed-capacity (`MAX_CACHE_ENTRIES = 4056`) thread-safe LRU lookup table keyed by `(hourBucket, sourcePackage, baseDomain, destinationIp)`.
  - Repeated accesses to the same base domain/IP by the same app increment `hitCount` in RAM, avoiding per-packet SQLite writes.
  - Flushes dirty entries to SQLite on LRU eviction (when exceeding 4,056 entries), on a 15-second periodic timer, on VPN stop, or on manual flush.
- **Base Domain Normalization (`BaseDomainExtractor`)**:
  - Collapses subdomains (e.g. `edge.api.github.com` -> `github.com`, `static.bbc.co.uk` -> `bbc.co.uk`) to their base registrable domain while keeping raw IP fallback for direct IP connections.
- **Hourly / Daily / Weekly / Monthly Reports (`TrafficReportRepository` & Compose UI)**:
  - Filterable report tabs for **Hourly**, **Daily**, **Weekly**, and **Monthly** windows.
  - Toggle views: **Who Is Doing What (By App)**, **Base Domains**, and **Destination IPs**, plus app drill-down sheets.
- **Database Cleanup & CSV Export**:
  - Manual and scheduled retention cleanup (older than 24h, 7d, 30d, 90d, or Purge All) with `PRAGMA wal_checkpoint(TRUNCATE)` and `VACUUM` space reclamation.
  - RFC-4180 CSV export via Android Storage Access Framework (`Save As...`) and `FileProvider` share sheet.

## Opening in Android Studio

1. Unzip the project folder and open it in **Android Studio Ladybug (2024.2)** or newer.
2. Ensure JDK 17 is configured under **Settings → Build, Execution, Deployment → Build Tools → Gradle**.
3. Wait for Gradle Sync to download dependencies (`libs.versions.toml`).
4. Run on a physical Android device or emulator (API 26+, Android 10+ recommended for `getConnectionOwnerUid` accuracy).
5. Grant the **VPN Connection** and **Notifications** permissions when prompted.
