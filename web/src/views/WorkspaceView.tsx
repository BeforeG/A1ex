import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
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
import { AtelierDrawer, EDITORIAL_EASE } from '../components/MotionPrimitives';

interface WorkspaceViewProps {
  workspaces: Workspace[];
  onRefreshWorkspaces: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const POLICY_LABELS: Record<ApprovalPolicy, string> = {
  ASK_BEFORE_RUN: '修改前人工确认',
  AUTO_APPROVE_WORKSPACE: '工作区写入自动',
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
  const [editorTarget, setEditorTarget] = useState<{ workspaceId: string; path: string } | null>(null);
  const [fileContent, setFileContent] = useState('');
  const [dirty, setDirty] = useState(false);
  const [saving, setSaving] = useState(false);
  const [snapshotsOpen, setSnapshotsOpen] = useState(false);
  const [snapshots, setSnapshots] = useState<FileSnapshotItem[]>([]);

  const selectedIdRef = useRef<string | null>(selectedId);
  const openSeqRef = useRef(0);
  const treeSeqRef = useRef(0);
  const contentRevRef = useRef(0);

  const activeFilePath = editorTarget && editorTarget.workspaceId === selectedId ? editorTarget.path : null;

  useEffect(() => {
    selectedIdRef.current = selectedId;
  }, [selectedId]);

  const [newName, setNewName] = useState('');
  const [newPath, setNewPath] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [newPolicy, setNewPolicy] = useState<ApprovalPolicy>('ASK_BEFORE_RUN');
  const [drawerOpen, setDrawerOpen] = useState(false);

  useEffect(() => {
    if (!selectedId && workspaces.length > 0) setSelectedId(workspaces[0].id);
  }, [workspaces, selectedId]);

  const loadTree = async (wsId: string) => {
    const seq = ++treeSeqRef.current;
    try {
      const res = await api.workspaceTree(wsId, '', 3);
      if (seq === treeSeqRef.current && selectedIdRef.current === wsId) {
        setTree(res.items);
      }
    } catch (e) {
      if (seq === treeSeqRef.current) {
        onToast((e as Error).message, 'error');
      }
    }
  };

  useEffect(() => {
    openSeqRef.current += 1;
    setEditorTarget(null);
    setFileContent('');
    setDirty(false);
    setSnapshots([]);
    setSnapshotsOpen(false);
    if (selectedId) {
      void loadTree(selectedId);
    } else {
      setTree([]);
    }
  }, [selectedId]);

  const handleSelectWorkspace = (wsId: string) => {
    if (wsId === selectedId) return;
    if (dirty && !window.confirm('当前文件有未保存的修改，确定切换工作区并放弃更改吗？')) {
      return;
    }
    setSelectedId(wsId);
  };

  const loadSnapshots = async (wsId: string, path?: string) => {
    try {
      const res = await api.listWorkspaceSnapshots(wsId, path);
      if (selectedIdRef.current === wsId) {
        setSnapshots(res.items);
      }
    } catch {
      setSnapshots([]);
    }
  };

  const handleOpenFile = async (path: string) => {
    const wsId = selectedId;
    if (!wsId) return;
    if (editorTarget?.workspaceId === wsId && editorTarget.path === path) return;
    if (dirty && !window.confirm('当前文件有未保存的修改，确定切换并放弃更改吗？')) {
      return;
    }
    const seq = ++openSeqRef.current;
    try {
      const res = await api.readWorkspaceFile(wsId, path);
      // Drop stale response if user switched workspace or opened another file in the meantime!
      if (seq !== openSeqRef.current || selectedIdRef.current !== wsId) return;
      contentRevRef.current += 1;
      setEditorTarget({ workspaceId: wsId, path: res.path });
      setFileContent(res.content);
      setDirty(false);
      setSnapshotsOpen(false);
      void loadSnapshots(wsId, res.path);
    } catch (e) {
      if (seq === openSeqRef.current) {
        onToast((e as Error).message, 'error');
      }
    }
  };

  const handleSaveFile = async () => {
    if (!editorTarget || editorTarget.workspaceId !== selectedId) return;
    const { workspaceId: targetWs, path: targetPath } = editorTarget;
    const contentAtStart = fileContent;
    const revAtStart = contentRevRef.current;
    setSaving(true);
    try {
      await api.saveWorkspaceFile(targetWs, targetPath, contentAtStart);
      // Only clear dirty if user did NOT edit again while saving!
      if (contentRevRef.current === revAtStart) {
        setDirty(false);
      }
      await loadSnapshots(targetWs, targetPath);
      onToast(`已保存 ${targetPath}（已生成回滚快照）`, 'success');
    } catch (e) {
      onToast((e as Error).message, 'error');
    } finally {
      setSaving(false);
    }
  };

  const handleRestoreSnapshot = async (snap: FileSnapshotItem) => {
    const wsId = selectedId;
    if (!wsId) return;
    if (dirty && !window.confirm('回滚快照将覆盖当前未保存修改，确认继续吗？')) return;
    const seq = ++openSeqRef.current;
    try {
      await api.restoreWorkspaceSnapshot(wsId, snap.id);
      const res = await api.readWorkspaceFile(wsId, snap.path);
      if (seq !== openSeqRef.current || selectedIdRef.current !== wsId) return;
      contentRevRef.current += 1;
      setEditorTarget({ workspaceId: wsId, path: res.path });
      setFileContent(res.content);
      setDirty(false);
      await loadSnapshots(wsId, snap.path);
      onToast(`已回滚至快照 ${new Date(snap.createdAt).toLocaleString('zh-CN')}`, 'success');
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
      setDrawerOpen(false);
      await onRefreshWorkspaces();
      setSelectedId(created.id);
      onToast(`已绑定工作区「${created.name}」`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handlePolicyChange = async (ws: Workspace, policy: ApprovalPolicy) => {
    try {
      await api.updateWorkspace(ws.id, { approvalPolicy: policy });
      await onRefreshWorkspaces();
      onToast('工作区默认策略已更新', 'success');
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
              style={{ paddingLeft: `${depth * 14 + 16}px` }}
              className="w-full flex items-center gap-1.5 py-1.5 pr-3 text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface)] cursor-pointer text-left"
            >
              {isOpen ? <ChevronDown className="w-3.5 h-3.5 shrink-0" /> : <ChevronRight className="w-3.5 h-3.5 shrink-0" />}
              <Folder className="w-3.5 h-3.5 text-[var(--brass)] shrink-0" />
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
          style={{ paddingLeft: `${depth * 14 + 32}px` }}
          className={`relative w-full flex items-center gap-1.5 py-1.5 pr-3 text-xs cursor-pointer text-left transition-colors ${
            selected
              ? 'bg-[var(--bg-surface)] text-[var(--accent)] font-medium'
              : 'text-[var(--ink-secondary)] hover:bg-[var(--bg-surface)]/60'
          }`}
        >
          {selected && <span className="absolute left-0 top-0 bottom-0 w-[2.5px] bg-[var(--accent)]" />}
          <FileCode2 className="w-3.5 h-3.5 shrink-0 opacity-75" />
          <span className="truncate">{node.name}</span>
        </button>
      );
    });

  const activeWs = workspaces.find((w) => w.id === selectedId);

  return (
    <div className="h-full flex flex-col overflow-hidden">
      <header className="shrink-0 px-8 lg:px-12 py-6 border-b border-[var(--border-soft)] flex flex-wrap items-end justify-between gap-4">
        <div>
          <div className="eyebrow">SANDBOXED CODEBASE · AUTOMATIC SNAPSHOTS</div>
          <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)] mt-1">
            工作区与本地代码
          </h1>
        </div>
        <button
          type="button"
          onClick={() => setDrawerOpen(true)}
          className="tactile-btn inline-flex items-center gap-2 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
        >
          <FolderPlus className="w-4 h-4" />
          绑定本地目录
        </button>
      </header>

      {/* Borderless IDE Hairline Split */}
      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12">
        {/* Left: Workspace Selector + File Explorer */}
        <div className="lg:col-span-4 border-r border-[var(--border-soft)] flex flex-col min-h-0">
          <div className="border-b border-[var(--border-soft)]">
            <div className="px-6 py-3 flex items-center justify-between border-b border-[var(--border-soft)]">
              <span className="eyebrow">WORKSPACES · {workspaces.length}</span>
              {selectedId && (
                <button
                  type="button"
                  onClick={() => void loadTree(selectedId)}
                  className="p-1 text-[var(--ink-muted)] hover:text-[var(--ink-primary)] cursor-pointer"
                  title="刷新目录树"
                >
                  <RefreshCw className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
            <div className="divide-y divide-[var(--border-soft)] max-h-48 overflow-y-auto">
              {workspaces.map((ws) => (
                <div
                  key={ws.id}
                  onClick={() => handleSelectWorkspace(ws.id)}
                  className={`relative px-6 py-3.5 text-xs cursor-pointer transition-colors ${
                    ws.id === selectedId ? 'bg-[var(--bg-surface)]' : 'hover:bg-[var(--bg-surface)]/55'
                  }`}
                >
                  {ws.id === selectedId && <span className="absolute left-0 top-0 bottom-0 w-[3px] bg-[var(--accent)]" />}
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-medium text-[13.5px] text-[var(--ink-primary)] truncate">{ws.name}</span>
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        void handleDeleteWorkspace(ws.id);
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer p-0.5"
                      title="解绑工作区"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  <div className="text-[11px] font-mono-code text-[var(--ink-muted)] truncate mt-0.5">{ws.rootPath}</div>
                  <div className="mt-2 flex items-center gap-1.5">
                    <Shield className="w-3 h-3 text-[var(--brass)]" />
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

          <div className="flex-1 overflow-y-auto py-2">
            {!activeWs ? (
              <div className="px-6 py-10 text-xs text-[var(--ink-muted)]">点击右上角「绑定本地目录」选择一个项目文件夹。</div>
            ) : tree.length === 0 ? (
              <div className="px-6 py-10 text-xs text-[var(--ink-muted)]">目录为空或加载中…</div>
            ) : (
              renderNodes(tree)
            )}
          </div>
        </div>

        {/* Right: Code Editor */}
        <div className="lg:col-span-8 flex flex-col min-h-0 bg-[var(--bg-surface)]/75">
          <div className="px-6 py-3 border-b border-[var(--border-soft)] flex items-center justify-between gap-2">
            <div className="text-xs font-mono-code text-[var(--ink-secondary)] truncate">
              {activeFilePath ? `${activeWs?.name} / ${activeFilePath}` : '在左侧选择文件查看或编辑'}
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
                  className="inline-flex items-center gap-1.5 px-3 py-1 rounded-lg text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-canvas)] cursor-pointer"
                >
                  <History className="w-3.5 h-3.5" />
                  快照 ({snapshots.length})
                </button>
                <button
                  type="button"
                  disabled={!dirty || saving}
                  onClick={() => void handleSaveFile()}
                  className="tactile-btn inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] disabled:opacity-35 cursor-pointer"
                >
                  <Save className="w-3.5 h-3.5" />
                  {saving ? '保存中…' : '保存并快照'}
                </button>
              </div>
            )}
          </div>
          <AnimatePresence>
            {snapshotsOpen && activeFilePath && (
              <motion.div
                initial={{ height: 0, opacity: 0 }}
                animate={{ height: 'auto', opacity: 1 }}
                exit={{ height: 0, opacity: 0 }}
                transition={{ duration: 0.2, ease: EDITORIAL_EASE }}
                className="overflow-hidden border-b border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              >
                <div className="px-6 py-3 max-h-36 overflow-y-auto divide-y divide-[var(--border-soft)]">
                  {snapshots.length === 0 ? (
                    <div className="text-xs text-[var(--ink-muted)] py-1">该文件暂无历史回滚快照。</div>
                  ) : (
                    snapshots.map((s) => (
                      <div key={s.id} className="py-1.5 flex items-center justify-between text-xs">
                        <span className="font-mono-code text-[var(--ink-secondary)]">
                          {new Date(s.createdAt).toLocaleString('zh-CN')} · {s.sizeBytes} bytes
                        </span>
                        <button
                          type="button"
                          onClick={() => void handleRestoreSnapshot(s)}
                          className="inline-flex items-center gap-1 text-[11px] text-[var(--accent)] hover:underline cursor-pointer font-medium"
                        >
                          <RotateCcw className="w-3 h-3" /> 回滚至此版本
                        </button>
                      </div>
                    ))
                  )}
                </div>
              </motion.div>
            )}
          </AnimatePresence>
          {activeFilePath ? (
            <textarea
              value={fileContent}
              onChange={(e) => {
                contentRevRef.current += 1;
                setFileContent(e.target.value);
                setDirty(true);
              }}
              spellCheck={false}
              className="flex-1 w-full px-8 py-6 bg-transparent font-mono-code text-[13px] leading-relaxed text-[var(--ink-primary)] resize-none focus:outline-none"
            />
          ) : (
            <div className="flex-1 flex flex-col items-center justify-center text-xs text-[var(--ink-muted)] gap-2">
              <FileCode2 className="w-7 h-7 opacity-30 text-[var(--brass)]" />
              <span className="font-serif-editorial text-lg text-[var(--ink-secondary)]">代码与配置审阅台</span>
              <span>所有修改自动经过路径规范化校验并留存回滚快照</span>
            </div>
          )}
        </div>
      </div>

      <AtelierDrawer open={drawerOpen} onClose={() => setDrawerOpen(false)} eyebrow="BIND DIRECTORY" title="绑定本地工作区">
        <form onSubmit={(e) => void handleAddWorkspace(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">工作区名称</label>
            <input required value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="如：A1ex 项目" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">本地绝对路径</label>
            <input required value={newPath} onChange={(e) => setNewPath(e.target.value)} placeholder="如：D:\A1ex" className="w-full hairline-input py-2 font-mono-code" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">默认安全策略</label>
            <select value={newPolicy} onChange={(e) => setNewPolicy(e.target.value as ApprovalPolicy)} className="w-full hairline-input py-2 bg-transparent">
              {Object.entries(POLICY_LABELS).map(([k, label]) => (
                <option key={k} value={k} className="bg-[var(--bg-surface)]">
                  {label}
                </option>
              ))}
            </select>
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">备注说明（可选）</label>
            <input value={newDesc} onChange={(e) => setNewDesc(e.target.value)} placeholder="技术栈或协作说明" className="w-full hairline-input py-2" />
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            确认绑定
          </button>
        </form>
      </AtelierDrawer>
    </div>
  );
};
