import React, { useEffect, useMemo, useState } from 'react';
import {
  Bell,
  BookOpen,
  Briefcase,
  FolderCode,
  MessageSquare,
  Moon,
  Plus,
  Search,
  Settings,
  Sparkles,
  Sun,
} from 'lucide-react';
import type { Conversation } from '../types/api';
import type { NavSection } from './Sidebar';

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
  conversations: Conversation[];
  dark: boolean;
  onSelectSection: (s: NavSection) => void;
  onSelectConversation: (id: string) => void;
  onNewConversation: () => void;
  onToggleDark: () => void;
}

interface ActionItem {
  id: string;
  label: string;
  hint: string;
  icon: React.ComponentType<{ className?: string }>;
  run: () => void;
}

export const CommandPalette: React.FC<CommandPaletteProps> = ({
  open,
  onClose,
  conversations,
  dark,
  onSelectSection,
  onSelectConversation,
  onNewConversation,
  onToggleDark,
}) => {
  const [q, setQ] = useState('');

  useEffect(() => {
    if (open) setQ('');
  }, [open]);

  const actions = useMemo<ActionItem[]>(() => {
    const base: ActionItem[] = [
      { id: 'new-chat', label: '新建一段对话', hint: '对话工作台', icon: Plus, run: () => { onSelectSection('chat'); onNewConversation(); } },
      { id: 'go-chat', label: '前往：对话工作台', hint: 'Chat Studio', icon: MessageSquare, run: () => onSelectSection('chat') },
      { id: 'go-brief', label: '前往：Muse 主动简报与定时任务', hint: 'Briefings', icon: Bell, run: () => onSelectSection('briefings') },
      { id: 'go-ws', label: '前往：工作区与本地代码', hint: 'Workspace', icon: FolderCode, run: () => onSelectSection('workspace') },
      { id: 'go-mem', label: '前往：长期记忆、人物画像与 SOUL.md', hint: 'Memory', icon: Sparkles, run: () => onSelectSection('memory') },
      { id: 'go-rag', label: '前往：本地混合 RAG 知识库', hint: 'Local RAG', icon: BookOpen, run: () => onSelectSection('rag') },
      { id: 'go-life', label: '前往：生活秘书（闹钟 / 计划 / 比价 / 邮件）', hint: 'Life', icon: Briefcase, run: () => onSelectSection('life') },
      { id: 'go-set', label: '前往：大模型路由、MCP 与系统设置', hint: 'Settings', icon: Settings, run: () => onSelectSection('settings') },
      { id: 'theme', label: dark ? '切换为暖纸浅色主题' : '切换为暖炭深色主题', hint: '外观', icon: dark ? Sun : Moon, run: onToggleDark },
    ];
    for (const c of conversations.slice(0, 8)) {
      base.push({
        id: `conv-${c.id}`,
        label: `打开会话：${c.title}`,
        hint: c.modelId,
        icon: MessageSquare,
        run: () => {
          onSelectSection('chat');
          onSelectConversation(c.id);
        },
      });
    }
    if (!q.trim()) return base;
    const kw = q.trim().toLowerCase();
    return base.filter((a) => a.label.toLowerCase().includes(kw) || a.hint.toLowerCase().includes(kw));
  }, [q, conversations, dark, onSelectSection, onSelectConversation, onNewConversation, onToggleDark]);

  if (!open) return null;

  return (
    <div
      onClick={onClose}
      className="fixed inset-0 z-50 bg-black/35 backdrop-blur-xs flex items-start justify-center pt-[14vh] px-4"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-lg rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] shadow-2xl overflow-hidden animate-fade-up"
      >
        <div className="flex items-center gap-2.5 px-4 py-3 border-b border-[var(--border-soft)]">
          <Search className="w-4 h-4 text-[var(--ink-muted)]" />
          <input
            autoFocus
            value={q}
            onChange={(e) => setQ(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Escape') onClose();
              if (e.key === 'Enter' && actions[0]) {
                actions[0].run();
                onClose();
              }
            }}
            placeholder="输入命令、页面或会话名…（Esc 关闭）"
            className="flex-1 bg-transparent text-sm text-[var(--ink-primary)] placeholder:text-[var(--ink-muted)] focus:outline-none"
          />
          <kbd className="text-[10px] font-mono-code px-1.5 py-0.5 rounded-md bg-[var(--bg-canvas)] text-[var(--ink-muted)] border border-[var(--border-soft)]">
            ESC
          </kbd>
        </div>
        <div className="max-h-80 overflow-y-auto p-2 space-y-0.5">
          {actions.length === 0 ? (
            <div className="py-8 text-center text-xs text-[var(--ink-muted)]">没有匹配的快捷指令</div>
          ) : (
            actions.map(({ id, label, hint, icon: Icon, run }) => (
              <button
                key={id}
                type="button"
                onClick={() => {
                  run();
                  onClose();
                }}
                className="w-full flex items-center justify-between gap-3 px-3 py-2.5 rounded-xl text-left text-xs hover:bg-[var(--accent-soft)] hover:text-[var(--accent)] transition-colors cursor-pointer"
              >
                <span className="flex items-center gap-2.5 min-w-0">
                  <Icon className="w-4 h-4 shrink-0 opacity-80" />
                  <span className="truncate font-medium">{label}</span>
                </span>
                <span className="text-[11px] font-mono-code text-[var(--ink-muted)] shrink-0">{hint}</span>
              </button>
            ))
          )}
        </div>
      </div>
    </div>
  );
};
