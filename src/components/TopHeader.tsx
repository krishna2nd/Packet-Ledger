import { Download } from 'lucide-react';

export type WorkspaceView = 'explorer' | 'architecture';

interface TopHeaderProps {
  activeView: WorkspaceView;
  onSelectView: (view: WorkspaceView) => void;
  onDownloadZip: () => void;
  totalFiles: number;
}

export function TopHeader({
  activeView,
  onSelectView,
  onDownloadZip,
  totalFiles,
}: TopHeaderProps) {
  return (
    <header className="h-14 shrink-0 border-b border-slate-200 bg-white px-3 sm:px-4 lg:px-6 flex items-center justify-between gap-3 md:gap-8">
      <a
        href="#top"
        onClick={(e) => {
          e.preventDefault();
          onSelectView('explorer');
        }}
        className="text-base sm:text-lg font-bold tracking-tight text-slate-900 whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 rounded"
      >
        TrafficLedger
      </a>

      <nav aria-label="Primary" className="flex items-center gap-3 sm:gap-6">
        <button
          type="button"
          onClick={() => onSelectView('explorer')}
          className={`text-xs sm:text-sm font-medium whitespace-nowrap shrink-0 py-1 border-b-2 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 ${
            activeView === 'explorer'
              ? 'border-teal-700 text-slate-900'
              : 'border-transparent text-slate-600 hover:text-slate-900'
          }`}
        >
          Source Files
        </button>
        <button
          type="button"
          onClick={() => onSelectView('architecture')}
          className={`text-xs sm:text-sm font-medium whitespace-nowrap shrink-0 py-1 border-b-2 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 ${
            activeView === 'architecture'
              ? 'border-teal-700 text-slate-900'
              : 'border-transparent text-slate-600 hover:text-slate-900'
          }`}
        >
          Architecture
        </button>
      </nav>

      <div className="flex items-center shrink-0">
        <button
          type="button"
          onClick={onDownloadZip}
          aria-label={`Download Android Studio project zip (${totalFiles} files)`}
          className="inline-flex items-center gap-1.5 px-3 sm:px-4 py-2 text-xs font-semibold text-white bg-teal-700 hover:bg-teal-800 rounded-lg transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 focus-visible:ring-offset-2"
        >
          <Download className="w-3.5 h-3.5" aria-hidden="true" />
          <span className="sm:hidden">Download</span>
          <span className="hidden sm:inline">Download Project (.zip)</span>
        </button>
      </div>
    </header>
  );
}
