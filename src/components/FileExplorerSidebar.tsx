import { Search, X } from 'lucide-react';
import {
  AndroidProjectFile,
  ProjectCategory,
  groupFilesByCategory,
} from '../utils/projectIndex';

interface FileExplorerSidebarProps {
  files: AndroidProjectFile[];
  selectedPath: string;
  onSelectFile: (file: AndroidProjectFile) => void;
  searchQuery: string;
  onSearchChange: (value: string) => void;
  selectedCategory: ProjectCategory | 'All';
  onCategoryChange: (category: ProjectCategory | 'All') => void;
}

const CATEGORIES: Array<ProjectCategory | 'All'> = [
  'All',
  'VPN & Packet Engine',
  '4056 Cache & Domain',
  'SQLite & CSV Export',
  'Jetpack Compose UI',
  'Gradle & Manifest',
  'Unit Tests',
];

export function FileExplorerSidebar({
  files,
  selectedPath,
  onSelectFile,
  searchQuery,
  onSearchChange,
  selectedCategory,
  onCategoryChange,
}: FileExplorerSidebarProps) {
  const groups = groupFilesByCategory(files);

  return (
    <aside
      aria-label="Android project file tree"
      className="w-full lg:w-72 shrink-0 border-b lg:border-b-0 lg:border-r border-slate-200 bg-white flex flex-col min-h-0"
    >
      <div className="p-4 border-b border-slate-200 space-y-3">
        <div className="relative">
          <label htmlFor="file-search-input" className="sr-only">
            Search Kotlin and Gradle files
          </label>
          <Search
            className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none"
            aria-hidden="true"
          />
          <input
            id="file-search-input"
            type="text"
            value={searchQuery}
            onChange={(e) => onSearchChange(e.target.value)}
            placeholder="Search files or symbols (e.g. 4056)..."
            className="w-full pl-9 pr-8 py-2 text-sm text-slate-900 bg-slate-50 border border-slate-200 rounded-lg placeholder:text-slate-400 focus:bg-white focus:outline-none focus:ring-2 focus:ring-teal-700"
          />
          {searchQuery && (
            <button
              type="button"
              onClick={() => onSearchChange('')}
              aria-label="Clear file search"
              className="absolute right-2 top-1/2 -translate-y-1/2 p-1 text-slate-400 hover:text-slate-700 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700"
            >
              <X className="w-3.5 h-3.5" aria-hidden="true" />
            </button>
          )}
        </div>

        <div className="flex lg:flex-wrap gap-1 overflow-x-auto pb-1 lg:pb-0">
          {CATEGORIES.map((category) => {
            const active = selectedCategory === category;
            return (
              <button
                key={category}
                type="button"
                onClick={() => onCategoryChange(category)}
                className={`px-2.5 py-1 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 ${
                  active
                    ? 'bg-slate-900 text-white'
                    : 'bg-slate-100 text-slate-600 hover:bg-slate-200 hover:text-slate-900'
                }`}
              >
                {category}
              </button>
            );
          })}
        </div>
      </div>

      <div className="flex-1 overflow-y-auto p-3 space-y-5 max-h-40 lg:max-h-none">
        {groups.length === 0 ? (
          <div className="py-8 px-3 text-center space-y-3">
            <p className="text-sm text-slate-600">No matching Android project files.</p>
            <button
              type="button"
              onClick={() => {
                onSearchChange('');
                onCategoryChange('All');
              }}
              className="px-3 py-1.5 text-xs font-medium text-teal-800 bg-teal-50 hover:bg-teal-100 rounded-md transition-colors"
            >
              Clear filters
            </button>
          </div>
        ) : (
          groups.map((group) => (
            <div key={group.category}>
              <h2 className="px-2 mb-1.5 text-xs font-semibold text-slate-500">
                {group.category}
              </h2>
              <ul className="space-y-0.5">
                {group.files.map((file) => {
                  const isSelected = file.relativePath === selectedPath;
                  return (
                    <li key={file.relativePath}>
                      <button
                        type="button"
                        onClick={() => onSelectFile(file)}
                        aria-current={isSelected ? 'page' : undefined}
                        className={`w-full text-left px-2.5 py-2 rounded-md text-xs flex items-center justify-between gap-2 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700 ${
                          isSelected
                            ? 'bg-teal-50 text-teal-900 font-semibold'
                            : 'text-slate-700 hover:bg-slate-100 hover:text-slate-900'
                        }`}
                      >
                        <span className="truncate">{file.fileName}</span>
                        <span className="font-mono tabular-nums text-[11px] text-slate-400 shrink-0">
                          {file.lineCount}L
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))
        )}
      </div>
    </aside>
  );
}
