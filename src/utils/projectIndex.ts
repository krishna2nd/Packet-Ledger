export type ProjectCategory =
  | 'VPN & Packet Engine'
  | '4056 Cache & Domain'
  | 'SQLite & CSV Export'
  | 'Jetpack Compose UI'
  | 'Gradle & Manifest'
  | 'Unit Tests';

export interface AndroidProjectFile {
  relativePath: string;
  fileName: string;
  category: ProjectCategory;
  language: 'kotlin' | 'xml' | 'toml' | 'properties' | 'markdown' | 'proguard';
  content: string;
  lineCount: number;
  byteSize: number;
}

const CATEGORY_ORDER: ProjectCategory[] = [
  'VPN & Packet Engine',
  '4056 Cache & Domain',
  'SQLite & CSV Export',
  'Jetpack Compose UI',
  'Gradle & Manifest',
  'Unit Tests',
];

export function categorizeAndroidFile(relativePath: string): ProjectCategory {
  if (relativePath.includes('/src/test/')) {
    return 'Unit Tests';
  }
  if (relativePath.includes('/vpn/vpn/')) {
    return 'VPN & Packet Engine';
  }
  if (relativePath.includes('/vpn/cache/') || relativePath.includes('/vpn/domain/')) {
    return '4056 Cache & Domain';
  }
  if (
    relativePath.includes('/vpn/data/') ||
    relativePath.includes('/vpn/export/') ||
    relativePath.endsWith('TrafficLedgerApp.kt')
  ) {
    return 'SQLite & CSV Export';
  }
  if (relativePath.includes('/vpn/ui/') || relativePath.endsWith('MainActivity.kt')) {
    return 'Jetpack Compose UI';
  }
  return 'Gradle & Manifest';
}

export function detectLanguage(relativePath: string): AndroidProjectFile['language'] {
  if (relativePath.endsWith('.kt') || relativePath.endsWith('.kts')) return 'kotlin';
  if (relativePath.endsWith('.xml')) return 'xml';
  if (relativePath.endsWith('.toml')) return 'toml';
  if (relativePath.endsWith('.properties')) return 'properties';
  if (relativePath.endsWith('.pro')) return 'proguard';
  return 'markdown';
}

export function buildProjectFiles(rawGlobMap: Record<string, string>): AndroidProjectFile[] {
  const files: AndroidProjectFile[] = [];

  for (const [fullPath, content] of Object.entries(rawGlobMap)) {
    const normalized = fullPath.replace(/^\/+/, '');
    const relativePath = normalized.startsWith('android-app/')
      ? normalized.slice('android-app/'.length)
      : normalized;
    if (!relativePath) continue;

    const segments = relativePath.split('/');
    const fileName = segments[segments.length - 1] || relativePath;
    const lineCount = content.length === 0 ? 0 : content.split(/\r?\n/).length;

    files.push({
      relativePath,
      fileName,
      category: categorizeAndroidFile(relativePath),
      language: detectLanguage(relativePath),
      content,
      lineCount,
      byteSize: new TextEncoder().encode(content).length,
    });
  }

  return files.sort((a, b) => {
    const catDiff = CATEGORY_ORDER.indexOf(a.category) - CATEGORY_ORDER.indexOf(b.category);
    if (catDiff !== 0) return catDiff;
    return a.relativePath.localeCompare(b.relativePath);
  });
}

export function filterProjectFiles(
  files: AndroidProjectFile[],
  query: string,
  selectedCategory: ProjectCategory | 'All'
): AndroidProjectFile[] {
  const q = query.trim().toLowerCase();
  return files.filter((file) => {
    if (selectedCategory !== 'All' && file.category !== selectedCategory) {
      return false;
    }
    if (!q) return true;
    return (
      file.fileName.toLowerCase().includes(q) ||
      file.relativePath.toLowerCase().includes(q) ||
      file.content.toLowerCase().includes(q)
    );
  });
}

export function groupFilesByCategory(
  files: AndroidProjectFile[]
): Array<{ category: ProjectCategory; files: AndroidProjectFile[] }> {
  const grouped = new Map<ProjectCategory, AndroidProjectFile[]>();
  for (const category of CATEGORY_ORDER) {
    grouped.set(category, []);
  }
  for (const file of files) {
    grouped.get(file.category)?.push(file);
  }
  return CATEGORY_ORDER
    .map((category) => ({
      category,
      files: grouped.get(category) ?? [],
    }))
    .filter((group) => group.files.length > 0);
}
