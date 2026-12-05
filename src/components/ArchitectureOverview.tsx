import { AndroidProjectFile } from '../utils/projectIndex';

interface ArchitectureOverviewProps {
  files: AndroidProjectFile[];
  onOpenFile: (relativePath: string) => void;
  onDownloadZip: () => void;
}

const PIPELINE_STAGES = [
  {
    step: '01. Local TUN Packet Capture',
    file: 'app/src/main/java/com/trafficledger/vpn/vpn/LocalTrafficVpnService.kt',
    summary:
      'Creates a local Android VpnService TUN interface (10.10.0.2/32) with addDisallowedApplication(packageName) to prevent socket loops, forwarding real UDP and TCP traffic via protect()ed channels.',
  },
  {
    step: '02. Domain, URL & IP Inspection',
    file: 'app/src/main/java/com/trafficledger/vpn/vpn/TlsSniParser.kt',
    summary:
      'Extracts queried domains and A-record IPs from UDP/53 DNS packets, full URLs and Host headers from HTTP requests, and Server Name Indication (SNI) hostnames from TLS ClientHello without MITM certificates.',
  },
  {
    step: '03. Source App Attribution',
    file: 'app/src/main/java/com/trafficledger/vpn/vpn/AppAttributionResolver.kt',
    summary:
      'Maps each packet 5-tuple to its originating app UID via ConnectivityManager.getConnectionOwnerUid() (API 29+) and /proc/net/tcp + /proc/net/udp fallback (API 26–28), resolving app names via PackageManager.',
  },
  {
    step: '04. 4,056-Entry In-Memory Lookup Cache',
    file: 'app/src/main/java/com/trafficledger/vpn/cache/DomainHitCache.kt',
    summary:
      'Maintains a thread-safe 4,056-slot LRU lookup table keyed by (hourBucket, sourcePackage, baseDomain, destinationIp). Repeated hits increment counters in RAM and only flush to SQLite on LRU eviction, 15s timer, or stop.',
  },
  {
    step: '05. Hourly, Daily, Weekly & Monthly SQLite Reports',
    file: 'app/src/main/java/com/trafficledger/vpn/data/db/TrafficAccessDao.kt',
    summary:
      'Upserts aggregated base-domain and IP hit counts into Room SQLite and groups reports across Hourly, Daily, Weekly, and Monthly windows with app-level drill-down.',
  },
  {
    step: '06. Database Cleanup & CSV Export',
    file: 'app/src/main/java/com/trafficledger/vpn/export/CsvExporter.kt',
    summary:
      'Supports retention pruning (24h, 7d, 30d, 90d, or full purge with WAL checkpoint + VACUUM) plus RFC-4180 CSV export via Storage Access Framework and FileProvider sharing.',
  },
];

export function ArchitectureOverview({
  files,
  onOpenFile,
  onDownloadZip,
}: ArchitectureOverviewProps) {
  const kotlinCount = files.filter((f) => f.language === 'kotlin').length;
  const totalLines = files.reduce((sum, f) => sum + f.lineCount, 0);
  const testCount = files.filter((f) => f.category === 'Unit Tests').length;

  return (
    <main className="flex-1 overflow-y-auto bg-slate-50 px-6 py-8">
      <div className="max-w-5xl mx-auto space-y-10">
        <div className="flex flex-col md:flex-row md:items-end justify-between gap-6 pb-6 border-b border-slate-200">
          <div className="space-y-2 max-w-2xl">
            <p className="text-xs font-medium text-teal-800">
              Native Android Studio Project · Kotlin + Jetpack Compose + Room SQLite
            </p>
            <h1 className="text-2xl lg:text-3xl font-bold text-slate-900 tracking-tight">
              Local VPN Traffic Collector &amp; Report Viewer
            </h1>
            <p className="text-sm text-slate-600 leading-relaxed">
              This workspace packages the complete Kotlin Android Studio project ready for local
              Gradle compilation. Download the ZIP archive below and open it directly in Android
              Studio Ladybug or newer.
            </p>
          </div>
          <button
            type="button"
            onClick={onDownloadZip}
            className="px-4 py-2.5 text-sm font-semibold text-white bg-teal-700 hover:bg-teal-800 rounded-lg transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700"
          >
            Download Android Studio ZIP
          </button>
        </div>

        <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
          <div className="bg-white border border-slate-200 rounded-lg p-4">
            <p className="text-xs text-slate-500">Project Files</p>
            <p className="mt-1 text-2xl font-bold text-slate-900 font-mono tabular-nums">
              {files.length}
            </p>
          </div>
          <div className="bg-white border border-slate-200 rounded-lg p-4">
            <p className="text-xs text-slate-500">Kotlin / Gradle Files</p>
            <p className="mt-1 text-2xl font-bold text-slate-900 font-mono tabular-nums">
              {kotlinCount}
            </p>
          </div>
          <div className="bg-white border border-slate-200 rounded-lg p-4">
            <p className="text-xs text-slate-500">Cache Capacity</p>
            <p className="mt-1 text-2xl font-bold text-slate-900 font-mono tabular-nums">
              4,056
            </p>
          </div>
          <div className="bg-white border border-slate-200 rounded-lg p-4">
            <p className="text-xs text-slate-500">Total Source Lines</p>
            <p className="mt-1 text-2xl font-bold text-slate-900 font-mono tabular-nums">
              {totalLines.toLocaleString()}
            </p>
          </div>
        </div>

        <section aria-labelledby="pipeline-heading" className="space-y-4">
          <div className="flex items-baseline justify-between">
            <h2 id="pipeline-heading" className="text-lg font-semibold text-slate-900">
              Data Collection &amp; Reporting Pipeline
            </h2>
            <span className="text-xs text-slate-500 font-mono tabular-nums">
              {testCount} unit test suites included
            </span>
          </div>

          <div className="bg-white border border-slate-200 rounded-lg divide-y divide-slate-200">
            {PIPELINE_STAGES.map((stage) => (
              <div
                key={stage.step}
                className="p-5 flex flex-col md:flex-row md:items-center justify-between gap-4"
              >
                <div className="space-y-1 max-w-3xl">
                  <h3 className="text-sm font-semibold text-slate-900">{stage.step}</h3>
                  <p className="text-sm text-slate-600 leading-relaxed">{stage.summary}</p>
                </div>
                <button
                  type="button"
                  onClick={() => onOpenFile(stage.file)}
                  className="px-3 py-1.5 text-xs font-medium text-teal-800 bg-teal-50 hover:bg-teal-100 rounded-md transition-colors whitespace-nowrap shrink-0 self-start md:self-center focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700"
                >
                  Inspect Kotlin File
                </button>
              </div>
            ))}
          </div>
        </section>

        <section aria-labelledby="build-heading" className="bg-white border border-slate-200 rounded-lg p-6 space-y-3">
          <h2 id="build-heading" className="text-lg font-semibold text-slate-900">
            Building in Android Studio
          </h2>
          <ol className="list-decimal list-inside space-y-2 text-sm text-slate-700">
            <li>
              Click <span className="font-semibold">Download Project (.zip)</span> and extract the{' '}
              <code className="text-xs bg-slate-100 px-1.5 py-0.5 rounded">TrafficLedger</code>{' '}
              folder.
            </li>
            <li>
              Open the extracted folder in <span className="font-semibold">Android Studio Ladybug (2024.2)+</span>{' '}
              with JDK 17 configured for Gradle.
            </li>
            <li>
              Allow Gradle Sync to fetch Jetpack Compose, Room, WorkManager, and Coroutines from{' '}
              <code className="text-xs bg-slate-100 px-1.5 py-0.5 rounded">gradle/libs.versions.toml</code>.
            </li>
            <li>
              Deploy to an Android 8.0+ device (Android 10+ recommended for{' '}
              <code className="text-xs bg-slate-100 px-1.5 py-0.5 rounded">getConnectionOwnerUid</code>{' '}
              app attribution) and accept the system VPN permission prompt.
            </li>
          </ol>
        </section>
      </div>
    </main>
  );
}
