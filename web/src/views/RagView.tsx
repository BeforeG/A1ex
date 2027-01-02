import React, { useEffect, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  BookOpen,
  ChevronDown,
  ChevronUp,
  FileText,
  FolderInput,
  Plus,
  Search,
  Sparkles,
  Trash2,
  Upload,
} from 'lucide-react';
import type { RagCollection, RagDocument, RagSearchHit, Workspace } from '../types/api';
import { api } from '../lib/api';
import { formatCitationLocation } from '../lib/personaArt';
import { AtelierDrawer, EDITORIAL_EASE } from '../components/MotionPrimitives';

interface RagViewProps {
  collections: RagCollection[];
  workspaces: Workspace[];
  onRefreshCollections: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

function cleanSnippetText(raw: string): string {
  return raw
    .replace(/```[a-zA-Z0-9_-]*\n?/g, '')
    .replace(/```/g, '')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/^\s{0,3}#{1,6}\s+/gm, '')
    .replace(/\*\*/g, '')
    .replace(/`/g, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

function extractEvidenceSentence(cleaned: string, query: string): string {
  const terms = query
    .trim()
    .split(/[\s,，。；;、]+/)
    .filter((t) => t.length >= 2)
    .map((t) => t.toLowerCase());
  const lines = cleaned
    .split(/\n+/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0);
  if (lines.length === 0) return cleaned;
  if (terms.length === 0) return lines.slice(0, 2).join(' ');

  let bestIdx = 0;
  let bestScore = -1;
  lines.forEach((line, idx) => {
    const low = line.toLowerCase();
    const hits = terms.reduce((acc, term) => acc + (low.includes(term) ? 1 : 0), 0);
    if (hits > bestScore) {
      bestScore = hits;
      bestIdx = idx;
    }
  });
  const picked = lines.slice(bestIdx, bestIdx + 2).join(' ');
  return picked.length > 260 ? `${picked.slice(0, 260)}…` : picked;
}

function renderHighlighted(text: string, query: string): React.ReactNode {
  const terms = Array.from(
    new Set(
      query
        .trim()
        .split(/[\s,，。；;、]+/)
        .filter((t) => t.length >= 2),
    ),
  ).slice(0, 6);
  if (terms.length === 0) return text;
  const escaped = terms.map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
  const rx = new RegExp(`(${escaped.join('|')})`, 'gi');
  const parts = text.split(rx);
  return parts.map((part, idx) =>
    terms.some((t) => t.toLowerCase() === part.toLowerCase()) ? (
      <mark key={idx} className="bg-[var(--accent-soft)] text-[var(--ink-primary)] rounded-xs px-0.5 font-medium">
        {part}
      </mark>
    ) : (
      <React.Fragment key={idx}>{part}</React.Fragment>
    ),
  );
}

export const RagView: React.FC<RagViewProps> = ({
  collections,
  workspaces,
  onRefreshCollections,
  onToast,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(collections[0]?.id ?? null);
  const [docs, setDocs] = useState<RagDocument[]>([]);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [newName, setNewName] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [newWsId, setNewWsId] = useState('');
  const [importPath, setImportPath] = useState('');
  const [uploading, setUploading] = useState(false);
  const [dragging, setDragging] = useState(false);

  const [query, setQuery] = useState('');
  const [lastQuery, setLastQuery] = useState('');
  const [hits, setHits] = useState<RagSearchHit[]>([]);
  const [searching, setSearching] = useState(false);
  const [expandedHitIds, setExpandedHitIds] = useState<Record<string, boolean>>({});

  const selectedIdRef = useRef<string | null>(selectedId);
  const docsSeqRef = useRef(0);
  const searchSeqRef = useRef(0);

  useEffect(() => {
    selectedIdRef.current = selectedId;
  }, [selectedId]);

  useEffect(() => {
    if (!selectedId && collections.length > 0) setSelectedId(collections[0].id);
  }, [collections, selectedId]);

  const loadDocs = async (colId: string) => {
    const seq = ++docsSeqRef.current;
    try {
      const res = await api.listRagDocuments(colId);
      if (seq === docsSeqRef.current && selectedIdRef.current === colId) {
        setDocs(res.items);
      }
    } catch {
      if (seq === docsSeqRef.current && selectedIdRef.current === colId) {
        setDocs([]);
      }
    }
  };

  useEffect(() => {
    // Switching collection clears stale search hits & invalidates in-flight searches
    searchSeqRef.current += 1;
    setHits([]);
    setExpandedHitIds({});
    setSearching(false);
    if (selectedId) {
      void loadDocs(selectedId);
    } else {
      setDocs([]);
    }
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
      setDrawerOpen(false);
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
    const trimmed = query.trim();
    if (!trimmed) return;
    const reqSeq = ++searchSeqRef.current;
    const colAtStart = selectedId;
    setSearching(true);
    try {
      const res = await api.searchRag({
        query: trimmed,
        collectionIds: colAtStart ? [colAtStart] : undefined,
        topK: 6,
      });
      if (reqSeq !== searchSeqRef.current || selectedIdRef.current !== colAtStart) return;
      setHits(res.items);
      setLastQuery(trimmed);
      setExpandedHitIds({});
    } catch (err) {
      if (reqSeq === searchSeqRef.current) {
        onToast((err as Error).message, 'error');
      }
    } finally {
      if (reqSeq === searchSeqRef.current) {
        setSearching(false);
      }
    }
  };

  const totalDocs = collections.reduce((acc, c) => acc + (c.documentCount ?? 0), 0);
  const totalChunks = collections.reduce((acc, c) => acc + (c.chunkCount ?? 0), 0);

  return (
    <div className="h-full flex flex-col overflow-hidden">
      {/* Full-bleed Panoramic Sunlit Library Masthead */}
      <div className="relative shrink-0 border-b border-[var(--border-soft)] overflow-hidden">
        <img
          src="/art/rag-atelier.jpg"
          alt="Local Knowledge Atelier"
          className="absolute inset-0 w-full h-full object-cover object-right"
        />
        <div className="absolute inset-0" style={{ background: 'var(--masthead-scrim)' }} />

        <div className="relative z-10 px-8 lg:px-10 py-7 flex flex-wrap items-end justify-between gap-6">
          <div className="space-y-2 max-w-2xl">
            <div className="eyebrow">LOCAL HYBRID RAG · BGE ONNX + SQLITE FTS5 RRF</div>
            <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)]">
              私有知识库与混合检索
            </h1>
            <div className="flex flex-wrap items-center gap-6 pt-1 text-xs text-[var(--ink-secondary)]">
              <span>
                知识集合 <strong className="font-serif-editorial text-lg text-[var(--ink-primary)] ml-1">{collections.length}</strong>
              </span>
              <span className="w-px h-3.5 bg-[var(--border-strong)]" />
              <span>
                已索引文档 <strong className="font-serif-editorial text-lg text-[var(--accent)] ml-1">{totalDocs}</strong>
              </span>
              <span className="w-px h-3.5 bg-[var(--border-strong)]" />
              <span>
                知识切片 <strong className="font-serif-editorial text-lg text-[var(--ink-primary)] ml-1">{totalChunks}</strong>
              </span>
            </div>
          </div>

          <button
            type="button"
            onClick={() => setDrawerOpen(true)}
            className="tactile-btn inline-flex items-center gap-2 rounded-xl px-5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            新建知识集合
          </button>
        </div>
      </div>

      {/* Borderless Architectural Split: Collection Rail | Library Stage */}
      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12">
        {/* Left Collection Rail */}
        <div className="lg:col-span-3 border-r border-[var(--border-soft)] flex flex-col min-h-0">
          <div className="px-6 py-3.5 border-b border-[var(--border-soft)]">
            <span className="eyebrow">COLLECTIONS · {collections.length}</span>
          </div>
          <div className="flex-1 overflow-y-auto divide-y divide-[var(--border-soft)]">
            {collections.length === 0 ? (
              <div className="px-6 py-10 text-xs text-[var(--ink-muted)] leading-relaxed">
                点击右上角「新建知识集合」，开始构建你的本地私有书房。
              </div>
            ) : (
              collections.map((c) => {
                const active = c.id === selectedId;
                return (
                  <div
                    key={c.id}
                    onClick={() => setSelectedId(c.id)}
                    className={`relative px-6 py-4 cursor-pointer transition-colors ${
                      active ? 'bg-[var(--bg-surface)]' : 'hover:bg-[var(--bg-surface)]/55'
                    }`}
                  >
                    {active && <span className="absolute left-0 top-0 bottom-0 w-[3px] bg-[var(--accent)]" />}
                    <div className="flex items-center justify-between gap-2">
                      <span className="flex items-center gap-2 text-[14px] font-medium text-[var(--ink-primary)] truncate">
                        <BookOpen className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                        <span className="truncate">{c.name}</span>
                      </span>
                      <button
                        type="button"
                        onClick={async (e) => {
                          e.stopPropagation();
                          await api.deleteRagCollection(c.id);
                          if (selectedId === c.id) setSelectedId(null);
                          await onRefreshCollections();
                        }}
                        className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer p-1"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    {c.description && <p className="text-xs text-[var(--ink-muted)] mt-1 line-clamp-2">{c.description}</p>}
                    <div className="text-[11px] font-mono-code text-[var(--ink-muted)] mt-2">
                      {c.documentCount ?? 0} 文档 · {c.chunkCount ?? 0} 切片
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>

        {/* Right Stage: Ingestion Bar + Grand Editorial Search & Evidence-First RRF Ledger */}
        <div
          onDragOver={(e) => {
            e.preventDefault();
            if (selectedId) setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragging(false);
            if (selectedId) void handleUploadFiles(e.dataTransfer.files);
          }}
          className={`lg:col-span-9 flex flex-col min-h-0 transition-colors ${
            dragging ? 'bg-[var(--accent-soft)]/35' : ''
          }`}
        >
          {/* Sleek Single-Line Ingestion & Indexed Docs Bar */}
          <div className="px-8 lg:px-10 py-4 border-b border-[var(--border-soft)] space-y-3 bg-[var(--bg-surface)]/55">
            <div className="flex flex-wrap items-center gap-3">
              <label className="tactile-btn inline-flex items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer">
                <Upload className="w-3.5 h-3.5" />
                {uploading ? '本地解析中…' : '拖入或上传文档'}
                <input
                  type="file"
                  multiple
                  disabled={!selectedId || uploading}
                  onChange={(e) => void handleUploadFiles(e.target.files)}
                  className="hidden"
                />
              </label>

              <form onSubmit={(e) => void handleImportPath(e)} className="flex-1 flex items-center gap-2 min-w-[260px]">
                <input
                  value={importPath}
                  onChange={(e) => setImportPath(e.target.value)}
                  placeholder="或输入本地目录/文件路径批量索引（如 D:\A1ex\docs）"
                  className="flex-1 hairline-input py-1.5 text-xs font-mono-code text-[var(--ink-primary)]"
                />
                <button
                  type="submit"
                  disabled={!selectedId || uploading || !importPath.trim()}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface)] disabled:opacity-40 cursor-pointer"
                >
                  <FolderInput className="w-3.5 h-3.5" /> 导入
                </button>
              </form>
            </div>

            {docs.length > 0 && (
              <div className="flex flex-wrap items-center gap-x-5 gap-y-1.5 pt-1 text-xs">
                {docs.map((d) => (
                  <span key={d.id} className="inline-flex items-center gap-1.5 text-[var(--ink-secondary)]">
                    <FileText className="w-3 h-3 text-[var(--brass)]" />
                    <span className="font-medium text-[var(--ink-primary)]">{d.fileName}</span>
                    <span className="font-mono-code text-[10.5px] text-[var(--ink-muted)]">{d.chunkCount} 切片</span>
                    <button
                      type="button"
                      onClick={async () => {
                        await api.deleteRagDocument(d.id);
                        if (selectedId) await Promise.all([loadDocs(selectedId), onRefreshCollections()]);
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                    >
                      <Trash2 className="w-3 h-3" />
                    </button>
                  </span>
                ))}
              </div>
            )}
          </div>

          {/* Monumental Linear / Arc Search Bar */}
          <form
            onSubmit={(e) => void handleSearch(e)}
            className="px-8 lg:px-10 py-5 border-b border-[var(--border-soft)] flex items-center gap-4"
          >
            <Search className="w-5 h-5 text-[var(--accent)] shrink-0" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="输入中英文问题，测试 BGE 向量 + SQLite FTS5 双轨混合检索…"
              className="flex-1 bg-transparent text-base text-[var(--ink-primary)] placeholder:text-[var(--ink-muted)] focus:outline-none"
            />
            <button
              type="submit"
              disabled={searching || !query.trim()}
              className="tactile-btn rounded-xl px-5 py-2 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] disabled:opacity-35 cursor-pointer"
            >
              {searching ? '检索中…' : '混合检索'}
            </button>
          </form>

          {/* Evidence-First Editorial Retrieval Ledger */}
          <div className="flex-1 overflow-y-auto px-8 lg:px-10 py-6">
            {hits.length === 0 ? (
              <div className="py-16 text-center text-xs text-[var(--ink-muted)] space-y-2">
                <Sparkles className="w-6 h-6 mx-auto opacity-35 text-[var(--brass)]" />
                <div className="font-serif-editorial text-lg text-[var(--ink-secondary)]">
                  {dragging ? '松开鼠标立即解析并向量化' : '混合语义 + 全文词法实时验证'}
                </div>
                <p>输入任意关键词，直观查看可溯源证据句与 BGE 语义 + FTS5 融合排序。</p>
              </div>
            ) : (
              <div className="divide-y divide-[var(--border-soft)] max-w-4xl">
                {hits.map((h, idx) => {
                  const cleaned = cleanSnippetText(h.content);
                  const evidence = extractEvidenceSentence(cleaned, lastQuery || query);
                  const expanded = Boolean(expandedHitIds[h.chunkId]);
                  const location = formatCitationLocation(h.docName, h.chunkIndex, h.page, h.section);
                  return (
                    <motion.div
                      key={h.chunkId}
                      initial={{ opacity: 0, y: 8 }}
                      animate={{ opacity: 1, y: 0 }}
                      transition={{ delay: idx * 0.04, duration: 0.22, ease: EDITORIAL_EASE }}
                      className="py-6 first:pt-2 space-y-3"
                    >
                      {/* Clean Source & Location Line */}
                      <div className="flex flex-wrap items-baseline justify-between gap-3">
                        <div className="flex flex-wrap items-baseline gap-2.5">
                          <span className="font-display italic text-2xl text-[var(--brass)]">
                            {String(idx + 1).padStart(2, '0')}
                          </span>
                          <span className="font-serif-editorial text-lg font-medium text-[var(--ink-primary)]">
                            {h.docName}
                          </span>
                          <span className="text-xs text-[var(--ink-muted)]">·</span>
                          <span className="font-mono-code text-xs text-[var(--ink-secondary)]">{location}</span>
                        </div>
                        <button
                          type="button"
                          onClick={() =>
                            setExpandedHitIds((prev) => ({ ...prev, [h.chunkId]: !prev[h.chunkId] }))
                          }
                          className="inline-flex items-center gap-1 text-xs text-[var(--accent)] hover:underline cursor-pointer"
                        >
                          {expanded ? (
                            <>
                              收起上下文 <ChevronUp className="w-3.5 h-3.5" />
                            </>
                          ) : (
                            <>
                              查看上下文 <ChevronDown className="w-3.5 h-3.5" />
                            </>
                          )}
                        </button>
                      </div>

                      {/* Evidence Sentence Front & Center */}
                      <p className="text-[14px] leading-relaxed text-[var(--ink-primary)] border-l-2 border-[var(--accent)]/60 pl-4">
                        {renderHighlighted(evidence, lastQuery || query)}
                      </p>

                      {expanded && (
                        <pre className="p-4 rounded-xl bg-[var(--bg-surface)] border border-[var(--border-soft)] text-[12px] leading-relaxed text-[var(--ink-secondary)] whitespace-pre-wrap font-mono-code overflow-x-auto max-h-64">
                          {h.content}
                        </pre>
                      )}

                      {/* Honest Raw Retrieval Metrics (no clamped 100% fake progress bars!) */}
                      <div className="flex flex-wrap items-center gap-4 text-[11px] font-mono-code text-[var(--ink-muted)] pl-4">
                        <span className="text-[var(--accent)] font-semibold">RRF {h.rrfScore.toFixed(4)}</span>
                        <span>向量余弦 {h.vectorScore.toFixed(3)}</span>
                        <span>FTS5 词法 {h.lexicalScore.toFixed(3)}</span>
                      </div>
                    </motion.div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Create Collection Drawer */}
      <AtelierDrawer open={drawerOpen} onClose={() => setDrawerOpen(false)} eyebrow="NEW COLLECTION" title="新建知识集合">
        <form onSubmit={(e) => void handleCreateCollection(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">集合名称</label>
            <input required value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="如：Java 课程资料 / 论文笔记" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">简介（可选）</label>
            <input value={newDesc} onChange={(e) => setNewDesc(e.target.value)} placeholder="说明该知识库包含的资料范围" className="w-full hairline-input py-2 text-xs" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">关联工作区</label>
            <select value={newWsId} onChange={(e) => setNewWsId(e.target.value)} className="w-full hairline-input py-2 bg-transparent">
              <option value="" className="bg-[var(--bg-surface)]">不绑定特定工作区</option>
              {workspaces.map((w) => (
                <option key={w.id} value={w.id} className="bg-[var(--bg-surface)]">
                  {w.name}
                </option>
              ))}
            </select>
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            创建集合
          </button>
        </form>
      </AtelierDrawer>
    </div>
  );
};
