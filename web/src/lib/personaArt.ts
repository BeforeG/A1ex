import type { Persona, ReasoningEffort, RunApprovalPolicy } from '../types/api';

export function getPersonaArtwork(persona?: Pick<Persona, 'id' | 'name' | 'avatarKey'> | null): string {
  const key = `${persona?.avatarKey ?? ''} ${persona?.id ?? ''} ${persona?.name ?? ''}`.toLowerCase();
  if (
    key.includes('architect') ||
    key.includes('coder') ||
    key.includes('code') ||
    key.includes('砚') ||
    key.includes('架构') ||
    key.includes('代码') ||
    key.includes('工程')
  ) {
    return '/art/persona-architect.jpg';
  }
  if (
    key.includes('scholar') ||
    key.includes('mentor') ||
    key.includes('academic') ||
    key.includes('拾阶') ||
    key.includes('导师') ||
    key.includes('学术') ||
    key.includes('研究')
  ) {
    return '/art/persona-scholar.jpg';
  }
  if (
    key.includes('muse') ||
    key.includes('secretary') ||
    key.includes('life') ||
    key.includes('知时') ||
    key.includes('秘书') ||
    key.includes('生活') ||
    key.includes('晨报')
  ) {
    return '/art/persona-muse.jpg';
  }
  return '/art/persona-companion.jpg';
}

export function isApprovalRememberable(
  toolName?: string | null,
  argumentsJson?: string | null,
  riskLevel?: string | null,
): boolean {
  const name = (toolName ?? '').toLowerCase();
  if (!name) return false;
  if (riskLevel === 'DESTRUCTIVE' || riskLevel === 'EXTERNAL') return false;
  if (
    name.startsWith('mcp__') ||
    name.startsWith('cli__') ||
    name.includes('command') ||
    name.includes('shell') ||
    name.includes('exec') ||
    name.includes('email') ||
    name.includes('delete') ||
    name.includes('remove')
  ) {
    return false;
  }
  if (argumentsJson) {
    try {
      const parsed = JSON.parse(argumentsJson) as Record<string, unknown>;
      const action = String(parsed.action ?? '').toLowerCase();
      if (action === 'delete' || action === 'remove' || action === 'send' || action === 'run_now') {
        return false;
      }
    } catch {
      // ignore non-JSON arguments
    }
  }
  return true;
}

export function formatCitationLocation(
  docName: string,
  chunkIndex: number,
  page?: number | null,
  section?: string | null,
): string {
  const isPdf = docName.toLowerCase().endsWith('.pdf');
  const parts: string[] = [];
  if (section && section.trim()) {
    parts.push(section.trim());
  }
  if (isPdf && typeof page === 'number' && page > 0) {
    parts.push(`第 ${page} 页`);
  }
  if (parts.length === 0) {
    parts.push(`片段 ${chunkIndex + 1}`);
  }
  return parts.join(' · ');
}

export interface ApprovalModeMeta {
  id: RunApprovalPolicy;
  shortLabel: string;
  label: string;
  desc: string;
  badgeClass: string;
}

export const RUN_APPROVAL_MODES: ApprovalModeMeta[] = [
  {
    id: 'READ_ONLY',
    shortLabel: '只读规划',
    label: '只读规划 (Read-Only)',
    desc: '仅放行只读检索与浏览，禁止所有文件修改、命令、记忆写入和日程变更',
    badgeClass: 'bg-[var(--indigo-soft)] text-[var(--indigo)] border-[var(--indigo)]/25',
  },
  {
    id: 'ASK_BEFORE_RUN',
    shortLabel: '每次询问',
    label: '每次询问 (Ask)',
    desc: '只读自动放行；文件写入、日程/计划变更与命令均先征求确认',
    badgeClass: 'bg-[var(--amber-soft)] text-[var(--amber)] border-[var(--amber)]/28',
  },
  {
    id: 'AUTO_APPROVE_WORKSPACE',
    shortLabel: '工作区自动',
    label: '工作区写入自动 (Workspace Auto)',
    desc: '仅自动放行绑定工作区内的文件写入；命令、MCP、删除与外发仍逐次确认',
    badgeClass: 'bg-[var(--sage-soft)] text-[var(--sage)] border-[var(--sage)]/28',
  },
  {
    id: 'FULL_AUTO',
    shortLabel: '全自动本地',
    label: '全自动本地 (Full Auto · 仅本次会话)',
    desc: '自动放行工作区写入及本地闹钟/计划/定时/比价，命令/CLI/MCP/删除/发信仍受保护，重启自动降回询问',
    badgeClass: 'bg-[var(--accent-soft)] text-[var(--accent)] border-[var(--accent)]/30',
  },
];

export function getApprovalModeMeta(policy?: RunApprovalPolicy | null): ApprovalModeMeta {
  return RUN_APPROVAL_MODES.find((m) => m.id === policy) ?? RUN_APPROVAL_MODES[1];
}

export const REASONING_EFFORT_LABELS: Record<ReasoningEffort, { short: string; label: string; desc: string }> = {
  OFF: { short: '关闭思考', label: '关闭 (Off)', desc: '快速直出回复，不触发深度推理链' },
  LOW: { short: '轻度思考', label: '轻度 (Low)', desc: '简短规划与校验，兼顾速度与准确度' },
  MEDIUM: { short: '标准思考', label: '标准 (Medium)', desc: '平衡推理深度与响应时长' },
  HIGH: { short: '深度思考', label: '深度 (High)', desc: '充分推演复杂架构、代码与多步任务' },
};
