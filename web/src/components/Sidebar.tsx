import React from 'react';
import { motion } from 'motion/react';
import {
  Bell,
  BookOpen,
  Briefcase,
  FolderCode,
  MessageSquare,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Plus,
  Search,
  Settings,
  Sparkles,
  Sun,
  Trash2,
  Volume2,
  VolumeX,
} from 'lucide-react';
import type { Conversation, ToolApprovalRequest } from '../types/api';
import { LivingCompanion } from './LivingCompanion';
import { LUXURY_SPRING } from './MotionPrimitives';

export type NavSection =
  | 'chat'
  | 'briefings'
  | 'workspace'
  | 'memory'
  | 'rag'
  | 'life'
  | 'settings';

interface SidebarProps {
  section: NavSection;
  onSelectSection: (s: NavSection) => void;
  collapsed: boolean;
  onToggleCollapse: () => void;
  conversations: Conversation[];
  activeConversationId: string | null;
  streamingConvIds: Set<string>;
  onSelectConversation: (id: string) => void;
  onNewConversation: () => void;
  onDeleteConversation: (id: string) => void;
  unreadBriefings: number;
  pendingApprovals: ToolApprovalRequest[];
  streaming: boolean;
  dark: boolean;
  onToggleDark: () => void;
  soundOn: boolean;
  onToggleSound: () => void;
  healthStatus: string;
  activeRouteLabel: string;
  briefingPulse?: boolean;
  onJumpToApproval: (conversationId: string) => void;
  onOpenPalette: () => void;
  onOpenSanctuary: () => void;
}

const NAV_GROUPS: Array<{
  title: string;
  items: Array<{ id: NavSection; label: string; icon: React.ComponentType<{ className?: string }> }>;
}> = [
  {
    title: 'ATELIER',
    items: [
      { id: 'chat', label: '对话工作台', icon: MessageSquare },
      { id: 'briefings', label: '简报与定时', icon: Bell },
      { id: 'workspace', label: '工作区代码', icon: FolderCode },
    ],
  },
  {
    title: 'ARCHIVE',
    items: [
      { id: 'memory', label: '记忆与画像', icon: Sparkles },
      { id: 'rag', label: '本地知识库', icon: BookOpen },
      { id: 'life', label: '生活秘书', icon: Briefcase },
    ],
  },
  {
    title: 'SYSTEM',
    items: [{ id: 'settings', label: '模型与设置', icon: Settings }],
  },
];

export const Sidebar: React.FC<SidebarProps> = ({
  section,
  onSelectSection,
  collapsed,
  onToggleCollapse,
  conversations,
  activeConversationId,
  streamingConvIds,
  onSelectConversation,
  onNewConversation,
  onDeleteConversation,
  unreadBriefings,
  pendingApprovals,
  streaming,
  dark,
  onToggleDark,
  soundOn,
  onToggleSound,
  healthStatus,
  activeRouteLabel,
  briefingPulse = false,
  onJumpToApproval,
  onOpenPalette,
  onOpenSanctuary,
}) => {
  return (
    <aside
      className={`relative z-20 flex flex-col shrink-0 h-full border-r border-[var(--border-soft)] bg-[var(--bg-sidebar)]/95 transition-[width] duration-300 ease-[cubic-bezier(0.16,1,0.3,1)] ${
        collapsed ? 'w-[70px]' : 'w-[264px]'
      }`}
    >
      {/* Editorial Brand Header */}
      <div className="flex items-center justify-between px-4 py-4">
        <button
          type="button"
          onClick={() => onSelectSection('chat')}
          className="flex items-center gap-2.5 min-w-0 cursor-pointer group"
        >
          <div className="w-8 h-8 rounded-[9px] overflow-hidden shadow-xs shrink-0 ring-1 ring-black/8 dark:ring-white/15 group-hover:scale-105 transition-transform">
            <img src="/a1ex-mark.png" alt="A1ex" className="w-full h-full object-cover" />
          </div>
          {!collapsed && (
            <div className="text-left min-w-0">
              <div className="font-display text-[22px] leading-none text-[var(--ink-primary)]">A1ex</div>
              <div className="text-[9.5px] font-mono-code uppercase tracking-[0.2em] text-[var(--ink-muted)] mt-1">
                Personal Atelier
              </div>
            </div>
          )}
        </button>
        <button
          type="button"
          onClick={onToggleCollapse}
          title={collapsed ? '展开侧栏' : '收起侧栏'}
          className="p-1.5 rounded-lg text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] transition-colors cursor-pointer"
        >
          {collapsed ? <PanelLeftOpen className="w-4 h-4" /> : <PanelLeftClose className="w-4 h-4" />}
        </button>
      </div>

      {/* Primary Action Strip */}
      <div className="px-3.5 pb-3 flex items-center gap-1.5">
        <button
          type="button"
          onClick={() => {
            onSelectSection('chat');
            onNewConversation();
          }}
          className="tactile-btn flex-1 flex items-center justify-center gap-2 rounded-xl py-2.5 px-3 text-[12.5px] font-medium cursor-pointer bg-[var(--ink-primary)] text-[var(--bg-canvas)] hover:opacity-92"
        >
          <Plus className="w-3.5 h-3.5 shrink-0" />
          {!collapsed && <span>新建对话</span>}
        </button>
        {!collapsed && (
          <button
            type="button"
            onClick={onOpenPalette}
            title="快速命令面板 (Ctrl+K)"
            className="inline-flex items-center gap-1 px-2.5 py-2.5 rounded-xl text-[11px] font-mono-code text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] transition-colors cursor-pointer"
          >
            <Search className="w-3.5 h-3.5" />
          </button>
        )}
      </div>

      {/* Architectural Grouped Navigation */}
      <nav className="px-2.5 py-1 space-y-3.5">
        {NAV_GROUPS.map((group) => (
          <div key={group.title} className="space-y-0.5">
            {!collapsed && (
              <div className="px-2.5 pb-1 text-[9.5px] font-mono-code uppercase tracking-[0.22em] text-[var(--ink-muted)]">
                {group.title}
              </div>
            )}
            {group.items.map(({ id, label, icon: Icon }) => {
              const active = section === id;
              const badge =
                id === 'briefings' && unreadBriefings > 0
                  ? unreadBriefings
                  : id === 'chat' && pendingApprovals.length > 0
                    ? pendingApprovals.length
                    : 0;
              return (
                <button
                  key={id}
                  type="button"
                  onClick={() => onSelectSection(id)}
                  title={collapsed ? label : undefined}
                  className={`relative w-full flex items-center justify-between gap-2.5 rounded-lg px-2.5 py-2 text-[13.5px] transition-colors cursor-pointer ${
                    active
                      ? 'text-[var(--ink-primary)] font-medium'
                      : 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]/65'
                  }`}
                >
                  {active && (
                    <motion.div
                      layoutId="sidebar-nav-pill"
                      transition={LUXURY_SPRING}
                      className="absolute inset-0 rounded-lg bg-[var(--bg-surface)] shadow-2xs"
                    >
                      <span className="absolute left-0 top-1.5 bottom-1.5 w-[2.5px] rounded-r-full bg-[var(--accent)]" />
                    </motion.div>
                  )}
                  <span className="relative z-10 flex items-center gap-2.5 min-w-0">
                    <Icon className={`w-[15px] h-[15px] shrink-0 ${active ? 'text-[var(--accent)]' : 'opacity-75'}`} />
                    {!collapsed && <span className="truncate">{label}</span>}
                  </span>
                  {!collapsed && badge > 0 && (
                    <span className="relative z-10 px-1.5 py-0.5 text-[10px] font-mono-code font-semibold rounded-full bg-[var(--accent)] text-white">
                      {badge}
                    </span>
                  )}
                  {!collapsed && id === 'briefings' && briefingPulse && badge === 0 && (
                    <motion.span
                      initial={{ scale: 0.4, opacity: 0 }}
                      animate={{ scale: [1, 1.35, 1], opacity: 1 }}
                      transition={{ duration: 0.6 }}
                      className="relative z-10 w-2 h-2 rounded-full bg-[var(--accent)]"
                    />
                  )}
                </button>
              );
            })}
          </div>
        ))}
      </nav>

      {/* Recent Conversations — hidden when empty so non-chat pages never show an awkward placeholder */}
      {!collapsed && conversations.length > 0 && (
        <div className="flex-1 min-h-0 flex flex-col mt-4 pt-3 border-t border-[var(--border-soft)]">
          <div className="px-4 pb-1.5 flex items-center justify-between">
            <span className="text-[9.5px] font-mono-code uppercase tracking-[0.22em] text-[var(--ink-muted)]">
              THREADS
            </span>
            <span className="text-[10px] font-mono-code text-[var(--ink-muted)]">{conversations.length}</span>
          </div>
          <div className="flex-1 overflow-y-auto px-2.5 pb-2 space-y-0.5">
            {conversations.map((conv) => {
              const isActive = section === 'chat' && conv.id === activeConversationId;
              const isRunning = streamingConvIds.has(conv.id);
              const convPending = pendingApprovals.some((a) => a.conversationId === conv.id);
              return (
                <div
                  key={conv.id}
                  className={`group flex items-center justify-between gap-1.5 rounded-lg px-2.5 py-2 text-[13px] transition-colors cursor-pointer ${
                    isActive
                      ? 'bg-[var(--bg-surface)] text-[var(--ink-primary)] font-medium'
                      : 'text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)]/75 hover:text-[var(--ink-primary)]'
                  }`}
                  onClick={() => {
                    onSelectSection('chat');
                    onSelectConversation(conv.id);
                  }}
                >
                  <span className="flex items-center gap-2 min-w-0 flex-1">
                    {convPending ? (
                      <span className="w-1.5 h-1.5 rounded-full bg-[var(--amber)] animate-pulse shrink-0" />
                    ) : isRunning ? (
                      <span className="w-1.5 h-1.5 rounded-full bg-[var(--accent)] animate-pulse shrink-0" />
                    ) : null}
                    <span className="truncate">{conv.title || '未命名会话'}</span>
                  </span>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      onDeleteConversation(conv.id);
                    }}
                    title="删除会话"
                    className="opacity-0 group-hover:opacity-100 p-1 rounded-md text-[var(--ink-muted)] hover:text-[var(--crimson)] transition-opacity cursor-pointer"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Quiet Living Companion Footer */}
      <div className="mt-auto border-t border-[var(--border-soft)] px-3 py-3 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2.5 min-w-0">
          <LivingCompanion
            size={32}
            active={streaming}
            tone={pendingApprovals.length > 0 ? 'amber' : 'warm'}
            showHalo={streaming || pendingApprovals.length > 0}
            title={pendingApprovals.length > 0 ? '点击前往待审批对话' : '点击进入 A1ex 静心庇护所'}
            onClick={() => {
              if (pendingApprovals.length > 0) {
                onJumpToApproval(pendingApprovals[0].conversationId);
              } else {
                onOpenSanctuary();
              }
            }}
          />
          {!collapsed && (
            <button
              type="button"
              onClick={() => {
                if (pendingApprovals.length > 0) {
                  onJumpToApproval(pendingApprovals[0].conversationId);
                } else {
                  onOpenSanctuary();
                }
              }}
              className="min-w-0 text-left cursor-pointer group"
            >
              <div className="text-[12px] font-medium text-[var(--ink-primary)] group-hover:text-[var(--accent)] transition-colors truncate">
                {pendingApprovals.length > 0
                  ? `待审批 (${pendingApprovals.length}) · 前往`
                  : streaming
                    ? '思考与执行中…'
                    : healthStatus === 'UP'
                      ? '本地服务已连接'
                      : '连接中…'}
              </div>
              <div className="text-[10px] font-mono-code text-[var(--ink-muted)] truncate">
                {activeRouteLabel}
              </div>
            </button>
          )}
        </div>
        {!collapsed && (
          <div className="flex items-center gap-0.5">
            <button
              type="button"
              onClick={onToggleSound}
              title={soundOn ? '关闭提示音' : '开启提示音'}
              className="p-1.5 rounded-lg text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] transition-colors cursor-pointer"
            >
              {soundOn ? <Volume2 className="w-3.5 h-3.5" /> : <VolumeX className="w-3.5 h-3.5" />}
            </button>
            <button
              type="button"
              onClick={onToggleDark}
              title={dark ? '切换暖纸浅色' : '切换暖炭深色'}
              className="p-1.5 rounded-lg text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] transition-colors cursor-pointer"
            >
              {dark ? <Sun className="w-3.5 h-3.5" /> : <Moon className="w-3.5 h-3.5" />}
            </button>
          </div>
        )}
      </div>
    </aside>
  );
};
