import React, { useEffect, useState } from 'react';
import {
  ChevronDown,
  ChevronRight,
  FileCode2,
  Folder,
  FolderPlus,
  History,
  RefreshCw,
  RotateCcw,
  Save,
  Shield,
  Trash2,
} from 'lucide-react';
import type { ApprovalPolicy, FileSnapshotItem, FileTreeNode, Workspace } from '../types/api';
import { api } from '../lib/api';

interface WorkspaceViewProps {
  workspaces: Workspace[];
  onRefreshWorkspaces: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const POLICY_LABELS: Record<ApprovalPolicy, string> = {
  ASK_BEFORE_RUN: '修改前人工确认（推荐）',
  AUTO_APPROVE_WORKSPACE: '工作区内自动放行',
  DENY: '只读禁止修改',
};

export const WorkspaceView: React.FC<WorkspaceViewProps> = ({
  workspaces,
  onRefreshWorkspaces,
  onToast,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(workspaces[0]?.id ?? null);
  const [tree, setTree] = useState<FileTreeNode[]>([]);
  const [expandedDirs, setExpandedDirs] = useState<Record<string, boolean>>({});
  const [activeFilePath, setActiveFilePath] = useState<string | null>(null);
  const [fileContent, setFileContent] = useState('');
  const [dirty, setDirty] = useState(false);
  const [saving, setSaving] = useState(false);
  const [snapshotsOpen, setSnapshotsOpen] = useState(false);
  const [snapshots, setSnapshots] = useState<FileSnapshotItem[]>([]);

  const [newName, setNewName] = useState('');
  const [newPath, setNewPath] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [newPolicy, setNewPolicy] = useState<ApprovalPolicy>('ASK_BEFORE_RUN');
  const [adding, setAdding] = useState(false);

  useEffect(() => {
    if (!selectedId && workspaces.length > 0) {
      setSelectedId(workspaces[0].id);
    }
  }, [workspaces, selectedId]);

  const loadTree = async (wsId: string) => {
    try {
      const res = await api.workspaceTree(wsId, '', 3);
      setTree(res.items);
    } catch (e) {
      onToast((e as Error).message, 'error');
    }
  };

  useEffect(() => {
    if (selectedId) {
      setActiveFilePath(null);
      setFileContent('');
      setDirty(false);
      void loadTree(selectedId);
    } else {
      setTree([]);
    }
  }, [selectedId]);

  const loadSnapshots = async (wsId: string, path?: string) => {
    try {
      const res = await api.listWorkspaceSnapshots(wsId, path);
      setSnapshots(res.items);
    } catch {
      setSnapshots([]);
    }
  };

  const handleOpenFile = async (path: string) => {
    if (!selectedId) return;
    try {
      const res = await api.readWorkspaceFile(selectedId, path);
      setActiveFilePath(res.path);
      setFileContent(res.content);
      setDirty(false);
      setSnapshotsOpen(false);
      void loadSnapshots(selectedId, res.path);
    } catch (e) {
      onToast((e as Error).message, 'error');
    }
  };

  const handleSaveFile = async () => {
    if (!selectedId || !activeFilePath) return;
    setSaving(true);
    try {
      await api.saveWorkspaceFile(selectedId, activeFilePath, fileContent);
      setDirty(false);
      await loadSnapshots(selectedId, activeFilePath);
      onToast(`已保存 ${activeFilePath}（已自动生成回滚快照）`, 'success');
    } catch (e) {
      onToast((e as Error).message, 'error');
    } finally {
      setSaving(false);
    }
  };

  const handleRestoreSnapshot = async (snap: FileSnapshotItem) => {
    if (!selectedId) return;
    try {
      await api.restoreWorkspaceSnapshot(selectedId, snap.id);
      const res = await api.readWorkspaceFile(selectedId, snap.path);
      setActiveFilePath(res.path);
      setFileContent(res.content);
      setDirty(false);
      await loadSnapshots(selectedId, snap.path);
      onToast(`已回滚至快照 ${new Date(snap.createdAt).toLocaleString('zh-CN')}（原内容已自动再备份）`, 'success');
    } catch (e) {
      onToast((e as Error).message, 'error');
    }
  };

  const handleAddWorkspace = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newName.trim() || !newPath.trim()) return;
    try {
      const created = await api.createWorkspace({
        name: newName.trim(),
        rootPath: newPath.trim(),
        description: newDesc.trim() || undefined,
        approvalPolicy: newPolicy,
      });
      setNewName('');
      setNewPath('');
      setNewDesc('');
      setAdding(false);
      await onRefreshWorkspaces();
      setSelectedId(created.id);
      onToast(`已注册工作区「${created.name}」`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handlePolicyChange = async (ws: Workspace, policy: ApprovalPolicy) => {
    try {
      await api.updateWorkspace(ws.id, { approvalPolicy: policy });
      await onRefreshWorkspaces();
      onToast('工作区安全策略已更新', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleDeleteWorkspace = async (id: string) => {
    try {
      await api.deleteWorkspace(id);
      if (selectedId === id) setSelectedId(null);
      await onRefreshWorkspaces();
      onToast('已解除工作区绑定（未删除本地文件）', 'info');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const renderNodes = (nodes: FileTreeNode[], depth = 0) =>
    nodes.map((node) => {
      const isOpen = Boolean(expandedDirs[node.path]);
      if (node.directory) {
        return (
          <div key={node.path}>
            <button
              type="button"
              onClick={() => setExpandedDirs((m) => ({ ...m, [node.path]: !m[node.path] }))}
              style={{ paddingLeft: `${depth * 14 + 10}px` }}
              className="w-full flex items-center gap-1.5 py-1.5 pr-2 rounded-lg text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] cursor-pointer text-left"
            >
              {isOpen ? <ChevronDown className="w-3.5 h-3.5 shrink-0" /> : <ChevronRight className="w-3.5 h-3.5 shrink-0" />}
              <Folder className="w-3.5 h-3.5 text-[var(--amber)] shrink-0" />
              <span className="truncate">{node.name}</span>
            </button>
            {isOpen && node.children && renderNodes(node.children, depth + 1)}
          </div>
        );
      }
      const selected = activeFilePath === node.path;
      return (
        <button
          key={node.path}
          type="button"
          onClick={() => void handleOpenFile(node.path)}
          style={{ paddingLeft: `${depth * 14 + 26}px` }}
          className={`w-full flex items-center gap-1.5 py-1.5 pr-2 rounded-lg text-xs cursor-pointer text-left ${
            selected
              ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
              : 'text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)]'
          }`}
        >
          <FileCode2 className="w-3.5 h-3.5 shrink-0 opacity-75" />
          <span className="truncate">{node.name}</span>
        </button>
      );
    });

  const activeWs = workspaces.find((w) => w.id === selectedId);

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">工作区与本地代码</h2>
          <p className="text-xs text-[var(--ink-muted)] mt-0.5">
            所有文件读写严格限定在规范化路径沙箱内，任何写入操作均自动留存本地回滚快照
          </p>
        </div>
        <button
          type="button"
          onClick={() => setAdding((v) => !v)}
          className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer shadow-xs"
        >
          <FolderPlus className="w-3.5 h-3.5" />
          绑定本地目录
        </button>
      </header>

      {adding && (
        <form
          onSubmit={(e) => void handleAddWorkspace(e)}
          className="mx-6 mt-4 p-4 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] grid grid-cols-1 md:grid-cols-4 gap-3 items-end animate-fade-up"
        >
          <div>
            <label className="block text-[11px] text-[var(--ink-muted)] mb-1">工作区名称</label>
            <input
              required
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="例如：A1ex 项目"
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
            />
          </div>
          <div className="md:col-span-2">
            <label className="block text-[11px] text-[var(--ink-muted)] mb-1">本地绝对路径</label>
            <input
              required
              value={newPath}
              onChange={(e) => setNewPath(e.target.value)}
              placeholder="例如：D:\A1ex"
              className="w-full rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
            />
          </div>
          <div>
            <label className="block text-[11px] text-[var(--ink-muted)] mb-1">默认安全策略</label>
            <select
              value={newPolicy}
              onChange={(e) => setNewPolicy(e.target.value as ApprovalPolicy)}
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            >
              {Object.entries(POLICY_LABELS).map(([k, label]) => (
                <option key={k} value={k}>
                  {label}
                </option>
              ))}
            </select>
          </div>
          <div className="md:col-span-3">
            <input
              value={newDesc}
              onChange={(e) => setNewDesc(e.target.value)}
              placeholder="可选描述：项目技术栈或协作说明"
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none"
            />
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setAdding(false)}
              className="px-3.5 py-2 rounded-xl text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
            >
              取消
            </button>
            <button
              type="submit"
              className="px-4 py-2 rounded-xl text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer"
            >
              确认绑定
            </button>
          </div>
        </form>
      )}

      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12 gap-4 p-6">
        {/* Workspace list & file tree */}
        <div className="lg:col-span-4 flex flex-col min-h-0 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] overflow-hidden">
          <div className="p-3 border-b border-[var(--border-soft)] space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-[var(--ink-primary)]">已注册工作区 ({workspaces.length})</span>
              {selectedId && (
                <button
                  type="button"
                  onClick={() => void loadTree(selectedId)}
                  className="p-1 rounded-lg text-[var(--ink-muted)] hover:text-[var(--ink-primary)] cursor-pointer"
                  title="刷新目录树"
                >
                  <RefreshCw className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
            <div className="space-y-1.5 max-h-40 overflow-y-auto">
              {workspaces.map((ws) => (
                <div
                  key={ws.id}
                  onClick={() => setSelectedId(ws.id)}
                  className={`p-2.5 rounded-xl border text-xs cursor-pointer transition-colors ${
                    ws.id === selectedId
                      ? 'border-[var(--accent-ring)] bg-[var(--accent-soft)]/60'
                      : 'border-[var(--border-soft)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-medium text-[var(--ink-primary)] truncate">{ws.name}</span>
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        void handleDeleteWorkspace(ws.id);
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                      title="解绑工作区"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  <div className="text-[11px] font-mono-code text-[var(--ink-muted)] truncate mt-0.5">{ws.rootPath}</div>
                  <div className="mt-2 flex items-center gap-1.5">
                    <Shield className="w-3 h-3 text-[var(--ink-muted)]" />
                    <select
                      value={ws.approvalPolicy}
                      onClick={(e) => e.stopPropagation()}
                      onChange={(e) => void handlePolicyChange(ws, e.target.value as ApprovalPolicy)}
                      className="bg-transparent text-[11px] text-[var(--ink-secondary)] focus:outline-none cursor-pointer"
                    >
                      {Object.entries(POLICY_LABELS).map(([k, label]) => (
                        <option key={k} value={k} className="bg-[var(--bg-surface)]">
                          {label}
                        </option>
                      ))}
                    </select>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="flex-1 overflow-y-auto p-2">
            {!activeWs ? (
              <div className="p-6 text-center text-xs text-[var(--ink-muted)]">
                先点击右上角「绑定本地目录」选择一个项目文件夹
              </div>
            ) : tree.length === 0 ? (
              <div className="p-6 text-center text-xs text-[var(--ink-muted)]">目录为空或加载中…</div>
            ) : (
              renderNodes(tree)
            )}
          </div>
        </div>

        {/* Code editor pane */}
        <div className="lg:col-span-8 flex flex-col min-h-0 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] overflow-hidden">
          <div className="px-4 py-2.5 border-b border-[var(--border-soft)] flex items-center justify-between gap-2 bg-[var(--bg-sidebar)]/50">
            <div className="text-xs font-mono-code text-[var(--ink-secondary)] truncate">
              {activeFilePath ? `${activeWs?.name} / ${activeFilePath}` : '在左侧选择文件进行查看或编辑'}
              {dirty && <span className="ml-2 text-[var(--accent)]">● 未保存</span>}
            </div>
            {activeFilePath && (
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => {
                    const next = !snapshotsOpen;
                    setSnapshotsOpen(next);
                    if (next && selectedId) void loadSnapshots(selectedId, activeFilePath);
                  }}
                  className="inline-flex items-center gap-1 rounded-full px-3 py-1 text-xs border border-[var(--border-strong)] bg-[var(--bg-canvas)] text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] cursor-pointer"
                >
                  <History className="w-3.5 h-3.5" />
                  历史快照 ({snapshots.length})
                </button>
                <button
                  type="button"
                  disabled={!dirty || saving}
                  onClick={() => void handleSaveFile()}
                  className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1 text-xs font-medium bg-[var(--accent)] text-white disabled:opacity-40 cursor-pointer"
                >
                  <Save className="w-3.5 h-3.5" />
                  {saving ? '保存中…' : '保存并备份快照'}
                </button>
              </div>
            )}
          </div>
          {snapshotsOpen && activeFilePath && (
            <div className="px-4 py-2.5 border-b border-[var(--border-soft)] bg-[var(--bg-canvas)] max-h-36 overflow-y-auto space-y-1.5">
              {snapshots.length === 0 ? (
                <div className="text-xs text-[var(--ink-muted)]">该文件暂无历史回滚快照，编辑并保存后将自动生成。</div>
              ) : (
                snapshots.map((s) => (
                  <div key={s.id} className="flex items-center justify-between text-xs">
                    <span className="font-mono-code text-[var(--ink-secondary)]">
                      {new Date(s.createdAt).toLocaleString('zh-CN')} · {s.sizeBytes} bytes
                    </span>
                    <button
                      type="button"
                      onClick={() => void handleRestoreSnapshot(s)}
                      className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-85 cursor-pointer"
                    >
                      <RotateCcw className="w-3 h-3" /> 一键回滚
                    </button>
                  </div>
                ))
              )}
            </div>
          )}
          {activeFilePath ? (
            <textarea
              value={fileContent}
              onChange={(e) => {
                setFileContent(e.target.value);
                setDirty(true);
              }}
              spellCheck={false}
              className="flex-1 w-full p-4 bg-transparent font-mono-code text-[12.5px] leading-relaxed text-[var(--ink-primary)] resize-none focus:outline-none"
            />
          ) : (
            <div className="flex-1 flex items-center justify-center text-sm text-[var(--ink-muted)]">
              支持查看与修改源码、配置及工作区专属 AGENT.md
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
