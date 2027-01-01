import React from 'react';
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
  Settings,
  Sparkles,
  Sun,
  Trash2,
  Volume2,
  VolumeX,
} from 'lucide-react';
import type { Conversation } from '../types/api';
import { AmbientOrb } from './AmbientOrb';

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
  onSelectConversation: (id: string) => void;
  onNewConversation: () => void;
  onDeleteConversation: (id: string) => void;
  unreadBriefings: number;
  pendingApprovals: number;
  streaming: boolean;
  dark: boolean;
  onToggleDark: () => void;
  soundOn: boolean;
  onToggleSound: () => void;
  healthStatus: string;
}

const NAV_ITEMS: Array<{ id: NavSection; label: string; icon: React.ComponentType<{ className?: string }> }> = [
  { id: 'chat', label: '对话工作台', icon: MessageSquare },
  { id: 'briefings', label: '简报与定时', icon: Bell },
  { id: 'workspace', label: '工作区代码', icon: FolderCode },
  { id: 'memory', label: '记忆与画像', icon: Sparkles },
  { id: 'rag', label: '本地知识库', icon: BookOpen },
  { id: 'life', label: '生活秘书', icon: Briefcase },
  { id: 'settings', label: '模型与设置', icon: Settings },
];

export const Sidebar: React.FC<SidebarProps> = ({
  section,
  onSelectSection,
  collapsed,
  onToggleCollapse,
  conversations,
  activeConversationId,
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
}) => {
  return (
    <aside
      className={`flex flex-col shrink-0 h-full border-r border-[var(--border-soft)] bg-[var(--bg-sidebar)] transition-all duration-300 ${
        collapsed ? 'w-[68px]' : 'w-[268px]'
      }`}
    >
      {/* Brand header */}
      <div className="flex items-center justify-between px-3.5 py-3.5 border-b border-[var(--border-soft)]">
        <button
          type="button"
          onClick={() => onSelectSection('chat')}
          className="flex items-center gap-2.5 min-w-0 cursor-pointer group"
        >
          <img
            src="/a1ex-mark.png"
            alt="A1ex"
            className="w-8 h-8 rounded-xl object-cover shadow-xs border border-[var(--border-soft)] shrink-0 group-hover:scale-105 transition-transform"
          />
          {!collapsed && (
            <div className="text-left min-w-0">
              <div className="font-serif-editorial text-lg font-semibold leading-tight tracking-tight text-[var(--ink-primary)]">
                A1ex
              </div>
              <div className="text-[11px] text-[var(--ink-muted)] truncate">
                Personal Agent Harness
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

      {/* Primary New Chat button */}
      <div className="px-3 pt-3 pb-1">
        <button
          type="button"
          onClick={() => {
            onSelectSection('chat');
            onNewConversation();
          }}
          className={`w-full flex items-center justify-center gap-2 rounded-xl py-2.5 px-3 text-sm font-medium transition-all cursor-pointer border border-[var(--border-soft)] bg-[var(--bg-surface)] hover:bg-[var(--bg-elevated)] hover:border-[var(--border-strong)] shadow-xs text-[var(--ink-primary)]`}
        >
          <Plus className="w-4 h-4 text-[var(--accent)] shrink-0" />
          {!collapsed && <span>新建对话</span>}
        </button>
      </div>

      {/* Space navigation */}
      <nav className="px-2.5 py-2 space-y-0.5">
        {NAV_ITEMS.map(({ id, label, icon: Icon }) => {
          const active = section === id;
          const badge =
            id === 'briefings' && unreadBriefings > 0
              ? unreadBriefings
              : id === 'chat' && pendingApprovals > 0
                ? pendingApprovals
                : 0;
          return (
            <button
              key={id}
              type="button"
              onClick={() => onSelectSection(id)}
              title={collapsed ? label : undefined}
              className={`w-full flex items-center justify-between gap-2.5 rounded-xl px-2.5 py-2 text-[13.5px] transition-all cursor-pointer ${
                active
                  ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                  : 'text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] hover:text-[var(--ink-primary)]'
              }`}
            >
              <span className="flex items-center gap-2.5 min-w-0">
                <Icon className="w-4 h-4 shrink-0" />
                {!collapsed && <span className="truncate">{label}</span>}
              </span>
              {!collapsed && badge > 0 && (
                <span className="px-1.5 py-0.5 text-[10px] font-semibold rounded-full bg-[var(--accent)] text-white">
                  {badge}
                </span>
              )}
            </button>
          );
        })}
      </nav>

      {/* Recent conversations */}
      {!collapsed && (
        <div className="flex-1 min-h-0 flex flex-col mt-2 border-t border-[var(--border-soft)]">
          <div className="px-4 pt-3 pb-1.5 text-[11px] font-medium uppercase tracking-wider text-[var(--ink-muted)]">
            最近会话
          </div>
          <div className="flex-1 overflow-y-auto px-2 pb-2 space-y-0.5">
            {conversations.length === 0 ? (
              <div className="px-3 py-4 text-xs text-[var(--ink-muted)] text-center">
                暂无会话，点击上方开始一段新交流
              </div>
            ) : (
              conversations.map((conv) => {
                const isActive = section === 'chat' && conv.id === activeConversationId;
                return (
                  <div
                    key={conv.id}
                    className={`group flex items-center justify-between gap-1 rounded-xl px-2.5 py-2 text-[13px] transition-colors cursor-pointer ${
                      isActive
                        ? 'bg-[var(--bg-surface)] text-[var(--ink-primary)] font-medium shadow-2xs border border-[var(--border-soft)]'
                        : 'text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] hover:text-[var(--ink-primary)]'
                    }`}
                    onClick={() => {
                      onSelectSection('chat');
                      onSelectConversation(conv.id);
                    }}
                  >
                    <span className="truncate flex-1">{conv.title || '未命名会话'}</span>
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
              })
            )}
          </div>
        </div>
      )}

      {/* Footer companion status & controls */}
      <div className="mt-auto border-t border-[var(--border-soft)] p-2.5 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <AmbientOrb
            size={30}
            active={streaming}
            tone={pendingApprovals > 0 ? 'amber' : 'warm'}
            title={streaming ? 'A1ex 正在思考与执行' : `本地引擎：${healthStatus}`}
            onClick={() => onSelectSection('memory')}
          />
          {!collapsed && (
            <div className="min-w-0">
              <div className="text-[12px] font-medium text-[var(--ink-primary)] truncate">
                {streaming ? '执行中…' : healthStatus === 'UP' ? '本地就绪' : '连接中…'}
              </div>
              <div className="text-[10.5px] text-[var(--ink-muted)] truncate">
                127.0.0.1 · SQLite WAL
              </div>
            </div>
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
              title={dark ? '切换暖纸浅色模式' : '切换暖炭深色模式'}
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
