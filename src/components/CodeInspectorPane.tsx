import { useState } from 'react';
import { Check, Copy } from 'lucide-react';
import { AndroidProjectFile } from '../utils/projectIndex';

interface CodeInspectorPaneProps {
  file: AndroidProjectFile | null;
}

export function CodeInspectorPane({ file }: CodeInspectorPaneProps) {
  const [copiedPath, setCopiedPath] = useState<string | null>(null);

  if (!file) {
    return (
      <section className="flex-1 flex items-center justify-center p-8 bg-slate-50">
        <p className="text-sm text-slate-500">
          Select a Kotlin, XML, or Gradle file from the left tree to inspect its implementation.
        </p>
      </section>
    );
  }

  const lines = file.content.split(/\r?\n/);
  const sizeKb = (file.byteSize / 1024).toFixed(1);
  const isCopied = copiedPath === file.relativePath;

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(file.content);
      setCopiedPath(file.relativePath);
      window.setTimeout(() => {
        setCopiedPath((prev) => (prev === file.relativePath ? null : prev));
      }, 1800);
    } catch {
      // Clipboard may be unavailable in restricted frames
    }
  };

  return (
    <section
      aria-label="Source code viewer"
      className="flex-1 min-w-0 flex flex-col bg-white overflow-hidden"
    >
      <div className="px-5 py-3.5 border-b border-slate-200 flex flex-wrap items-center justify-between gap-4 bg-slate-50/70">
        <div className="min-w-0">
          <h1 className="text-sm font-semibold text-slate-900 font-mono truncate">
            {file.relativePath}
          </h1>
          <div className="mt-1 flex items-center gap-2 text-xs text-slate-500">
            <span>{file.category}</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono tabular-nums">{file.lineCount} lines</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono tabular-nums">{sizeKb} KB</span>
          </div>
        </div>

        <button
          type="button"
          onClick={handleCopy}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium text-slate-700 bg-white border border-slate-200 hover:bg-slate-100 rounded-md transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-700"
        >
          {isCopied ? (
            <>
              <Check className="w-3.5 h-3.5 text-teal-700" aria-hidden="true" />
              <span>Copied</span>
            </>
          ) : (
            <>
              <Copy className="w-3.5 h-3.5" aria-hidden="true" />
              <span>Copy File</span>
            </>
          )}
        </button>
      </div>

      <div className="flex-1 overflow-auto bg-[#0b1120] text-slate-100">
        <table className="w-full border-collapse text-[13px] leading-6 font-mono">
          <tbody>
            {lines.map((line, idx) => (
              <tr key={idx} className="hover:bg-slate-800/50">
                <td className="select-none text-right pr-4 pl-4 text-slate-500 tabular-nums w-12 align-top border-r border-slate-800">
                  {idx + 1}
                </td>
                <td className="pl-4 pr-6 whitespace-pre text-slate-100">{line || ' '}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
