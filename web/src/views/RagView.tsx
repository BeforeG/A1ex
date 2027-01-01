import React, { useEffect, useState } from 'react';
import {
  BookOpen,
  FileText,
  FolderInput,
  Plus,
  Search,
  Trash2,
  Upload,
} from 'lucide-react';
import type { RagCollection, RagDocument, RagSearchHit, Workspace } from '../types/api';
import { api } from '../lib/api';

interface RagViewProps {
  collections: RagCollection[];
  workspaces: Workspace[];
  onRefreshCollections: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

export const RagView: React.FC<RagViewProps> = ({
  collections,
  workspaces,
  onRefreshCollections,
  onToast,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(collections[0]?.id ?? null);
  const [docs, setDocs] = useState<RagDocument[]>([]);
  const [newName, setNewName] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [newWsId, setNewWsId] = useState('');
  const [importPath, setImportPath] = useState('');
  const [uploading, setUploading] = useState(false);

  const [query, setQuery] = useState('');
  const [hits, setHits] = useState<RagSearchHit[]>([]);
  const [searching, setSearching] = useState(false);

  useEffect(() => {
    if (!selectedId && collections.length > 0) setSelectedId(collections[0].id);
  }, [collections, selectedId]);

  const loadDocs = async (colId: string) => {
    try {
      const res = await api.listRagDocuments(colId);
      setDocs(res.items);
    } catch {
      setDocs([]);
    }
  };

  useEffect(() => {
    if (selectedId) void loadDocs(selectedId);
    else setDocs([]);
  }, [selectedId]);

  const handleCreateCollection = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newName.trim()) return;
    try {
      const created = await api.createRagCollection({
        name: newName.trim(),
        description: newDesc.trim() || undefined,
        workspaceId: newWsId || null,
      });
      setNewName('');
      setNewDesc('');
      await onRefreshCollections();
      setSelectedId(created.id);
      onToast(`知识库「${created.name}」已创建`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleUploadFiles = async (files: FileList | null) => {
    if (!selectedId || !files || files.length === 0) return;
    setUploading(true);
    try {
      for (const file of Array.from(files)) {
        await api.uploadRagDocument(selectedId, file);
      }
      await Promise.all([loadDocs(selectedId), onRefreshCollections()]);
      onToast(`已成功解析并向量化 ${files.length} 个文档`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setUploading(false);
    }
  };

  const handleImportPath = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedId || !importPath.trim()) return;
    setUploading(true);
    try {
      const res = await api.importRagPath(selectedId, { path: importPath.trim(), recursive: true });
      setImportPath('');
      await Promise.all([loadDocs(selectedId), onRefreshCollections()]);
      onToast(`已导入并索引 ${res.items.length} 个本地文件`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setUploading(false);
    }
  };

  const handleSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim()) return;
    setSearching(true);
    try {
      const res = await api.searchRag({
        query: query.trim(),
        collectionIds: selectedId ? [selectedId] : undefined,
        topK: 6,
      });
      setHits(res.items);
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setSearching(false);
    }
  };

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)]">
        <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">
          本地混合 RAG 知识库
        </h2>
        <p className="text-xs text-[var(--ink-muted)] mt-0.5">
          纯本地解析 TXT / Markdown / PDF / DOCX / HTML / 源码，结合本地向量检索 + SQLite FTS5 全文检索（RRF 倒排融合）
        </p>
      </header>

      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12 gap-5 p-6">
        {/* Collections column */}
        <div className="lg:col-span-4 flex flex-col min-h-0 gap-4">
          <form
            onSubmit={(e) => void handleCreateCollection(e)}
            className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-2.5"
          >
            <div className="text-xs font-semibold text-[var(--ink-primary)]">新建知识集合</div>
            <input
              required
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="集合名称（如：Java 课程资料 / 论文笔记）"
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            />
            <input
              value={newDesc}
              onChange={(e) => setNewDesc(e.target.value)}
              placeholder="可选简介"
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            />
            <div className="flex gap-2">
              <select
                value={newWsId}
                onChange={(e) => setNewWsId(e.target.value)}
                className="flex-1 rounded-xl px-2.5 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              >
                <option value="">不绑定特定工作区</option>
                {workspaces.map((w) => (
                  <option key={w.id} value={w.id}>
                    {w.name}
                  </option>
                ))}
              </select>
              <button
                type="submit"
                className="inline-flex items-center gap-1 rounded-xl px-3.5 py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" /> 创建
              </button>
            </div>
          </form>

          <div className="flex-1 min-h-0 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-3 overflow-y-auto space-y-2">
            {collections.length === 0 ? (
              <div className="p-6 text-center text-xs text-[var(--ink-muted)]">
                先在上方创建一个知识集合，即可拖入 PDF/DOCX/MD 文档
              </div>
            ) : (
              collections.map((c) => (
                <div
                  key={c.id}
                  onClick={() => setSelectedId(c.id)}
                  className={`rounded-xl p-3 border cursor-pointer transition-colors ${
                    c.id === selectedId
                      ? 'border-[var(--accent-ring)] bg-[var(--accent-soft)]/50'
                      : 'border-[var(--border-soft)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--ink-primary)]">
                      <BookOpen className="w-3.5 h-3.5 text-[var(--accent)]" />
                      {c.name}
                    </span>
                    <button
                      type="button"
                      onClick={async (e) => {
                        e.stopPropagation();
                        await api.deleteRagCollection(c.id);
                        if (selectedId === c.id) setSelectedId(null);
                        await onRefreshCollections();
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  {c.description && <p className="text-[11px] text-[var(--ink-muted)] mt-1">{c.description}</p>}
                  <div className="text-[10.5px] font-mono-code text-[var(--ink-muted)] mt-1.5">
                    {c.documentCount ?? 0} 文档 · {c.chunkCount ?? 0} 切片
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        {/* Right: Document ingestion & Hybrid RRF search playground */}
        <div className="lg:col-span-8 flex flex-col min-h-0 gap-4">
          {/* Upload + Local Path Import */}
          <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <label className="inline-flex items-center gap-2 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer">
                <Upload className="w-3.5 h-3.5" />
                {uploading ? '解析与索引中…' : '上传文档 (PDF / DOCX / MD / 代码)'}
                <input
                  type="file"
                  multiple
                  disabled={!selectedId || uploading}
                  onChange={(e) => void handleUploadFiles(e.target.files)}
                  className="hidden"
                />
              </label>

              <form onSubmit={(e) => void handleImportPath(e)} className="flex-1 flex gap-2 min-w-[260px]">
                <input
                  value={importPath}
                  onChange={(e) => setImportPath(e.target.value)}
                  placeholder="或输入本地目录/文件路径批量索引（如 D:\A1ex\docs）"
                  className="flex-1 rounded-full px-3.5 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <button
                  type="submit"
                  disabled={!selectedId || uploading || !importPath.trim()}
                  className="inline-flex items-center gap-1 rounded-full px-3.5 py-2 text-xs font-medium border border-[var(--border-strong)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)] disabled:opacity-40 cursor-pointer"
                >
                  <FolderInput className="w-3.5 h-3.5" /> 导入路径
                </button>
              </form>
            </div>

            {/* Document list */}
            <div className="max-h-36 overflow-y-auto divide-y divide-[var(--border-soft)]">
              {docs.length === 0 ? (
                <div className="py-4 text-center text-xs text-[var(--ink-muted)]">当前集合尚未索引文档</div>
              ) : (
                docs.map((d) => (
                  <div key={d.id} className="py-2 flex items-center justify-between gap-2 text-xs">
                    <span className="flex items-center gap-2 min-w-0">
                      <FileText className="w-3.5 h-3.5 text-[var(--ink-muted)] shrink-0" />
                      <span className="truncate font-medium text-[var(--ink-primary)]">{d.fileName}</span>
                      <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">
                        {d.chunkCount} 切片 · {d.charCount} 字
                      </span>
                    </span>
                    <button
                      type="button"
                      onClick={async () => {
                        await api.deleteRagDocument(d.id);
                        if (selectedId) await Promise.all([loadDocs(selectedId), onRefreshCollections()]);
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ))
              )}
            </div>
          </div>

          {/* Interactive RRF Search Playground */}
          <div className="flex-1 min-h-0 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] flex flex-col overflow-hidden">
            <form onSubmit={(e) => void handleSearch(e)} className="p-3.5 border-b border-[var(--border-soft)] flex gap-2">
              <div className="relative flex-1">
                <Search className="w-3.5 h-3.5 absolute left-3.5 top-1/2 -translate-y-1/2 text-[var(--ink-muted)]" />
                <input
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="测试本地混合 RAG 检索（实时展示 RRF / 向量 / FTS5 得分明细）…"
                  className="w-full rounded-full pl-9 pr-4 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
                />
              </div>
              <button
                type="submit"
                disabled={searching || !query.trim()}
                className="rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white disabled:opacity-40 cursor-pointer"
              >
                {searching ? '检索中…' : '混合检索'}
              </button>
            </form>

            <div className="flex-1 overflow-y-auto p-4 space-y-3">
              {hits.length === 0 ? (
                <div className="py-10 text-center text-xs text-[var(--ink-muted)]">
                  输入任意中英文问题，验证向量语义 + SQLite FTS5 词法融合召回效果
                </div>
              ) : (
                hits.map((h) => (
                  <div
                    key={h.chunkId}
                    className="rounded-xl p-3.5 border border-[var(--border-soft)] bg-[var(--bg-canvas)] space-y-2"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2 text-[11px]">
                      <span className="font-medium text-[var(--ink-primary)]">
                        {h.docName} <span className="text-[var(--ink-muted)]">§{h.chunkIndex + 1}</span>
                      </span>
                      <div className="flex items-center gap-2 font-mono-code">
                        <span className="px-2 py-0.5 rounded-full bg-[var(--accent-soft)] text-[var(--accent)]">
                          RRF {h.rrfScore.toFixed(4)}
                        </span>
                        <span className="px-2 py-0.5 rounded-full bg-[var(--indigo-soft)] text-[var(--indigo)]">
                          Vec {h.vectorScore.toFixed(3)}
                        </span>
                        <span className="px-2 py-0.5 rounded-full bg-[var(--sage-soft)] text-[var(--sage)]">
                          FTS {h.lexicalScore.toFixed(3)}
                        </span>
                      </div>
                    </div>
                    <p className="text-xs leading-relaxed text-[var(--ink-secondary)] whitespace-pre-wrap">
                      {h.content}
                    </p>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
