import { useMemo, useState } from 'react';
import { ArchitectureOverview } from './components/ArchitectureOverview';
import { CodeInspectorPane } from './components/CodeInspectorPane';
import { FileExplorerSidebar } from './components/FileExplorerSidebar';
import { TopHeader, WorkspaceView } from './components/TopHeader';
import {
  AndroidProjectFile,
  ProjectCategory,
  buildProjectFiles,
  filterProjectFiles,
} from './utils/projectIndex';
import { buildZipArchive } from './utils/zipBuilder';

const RAW_ANDROID_FILES = import.meta.glob('/android-app/**/*', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

export default function App() {
  const allFiles = useMemo(() => buildProjectFiles(RAW_ANDROID_FILES), []);
  const defaultFile = useMemo(
    () =>
      allFiles.find((f) => f.fileName === 'DomainHitCache.kt') ??
      allFiles.find((f) => f.fileName === 'LocalTrafficVpnService.kt') ??
      allFiles[0] ??
      null,
    [allFiles]
  );

  const [activeView, setActiveView] = useState<WorkspaceView>('explorer');
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCategory, setSelectedCategory] = useState<ProjectCategory | 'All'>('All');
  const [selectedPath, setSelectedPath] = useState<string>(defaultFile?.relativePath ?? '');

  const filteredFiles = useMemo(
    () => filterProjectFiles(allFiles, searchQuery, selectedCategory),
    [allFiles, searchQuery, selectedCategory]
  );

  const activeFile: AndroidProjectFile | null = useMemo(() => {
    return (
      filteredFiles.find((f) => f.relativePath === selectedPath) ??
      allFiles.find((f) => f.relativePath === selectedPath) ??
      filteredFiles[0] ??
      null
    );
  }, [filteredFiles, allFiles, selectedPath]);

  const handleSelectFile = (file: AndroidProjectFile) => {
    setSelectedPath(file.relativePath);
    setActiveView('explorer');
  };

  const handleOpenFileByPath = (relativePath: string) => {
    setSelectedPath(relativePath);
    setSelectedCategory('All');
    setSearchQuery('');
    setActiveView('explorer');
  };

  const handleDownloadZip = () => {
    const zipEntries = allFiles.map((file) => ({
      path: `TrafficLedger/${file.relativePath}`,
      content: file.content,
    }));
    const bytes = buildZipArchive(zipEntries);
    const copy = new Uint8Array(bytes.length);
    copy.set(bytes);
    const blob = new Blob([copy.buffer], { type: 'application/zip' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'TrafficLedger-Android-Kotlin.zip';
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  };

  return (
    <div id="top" className="h-screen flex flex-col bg-slate-50 text-slate-900">
      <TopHeader
        activeView={activeView}
        onSelectView={setActiveView}
        onDownloadZip={handleDownloadZip}
        totalFiles={allFiles.length}
      />

      {activeView === 'explorer' ? (
        <main className="flex-1 min-h-0 flex flex-col lg:flex-row">
          <FileExplorerSidebar
            files={filteredFiles}
            selectedPath={activeFile?.relativePath ?? ''}
            onSelectFile={handleSelectFile}
            searchQuery={searchQuery}
            onSearchChange={setSearchQuery}
            selectedCategory={selectedCategory}
            onCategoryChange={setSelectedCategory}
          />
          <CodeInspectorPane file={activeFile} />
        </main>
      ) : (
        <ArchitectureOverview
          files={allFiles}
          onOpenFile={handleOpenFileByPath}
          onDownloadZip={handleDownloadZip}
        />
      )}
    </div>
  );
}
