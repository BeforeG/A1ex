import React, { useEffect, useState } from 'react';
import {
  Activity,
  CheckCircle2,
  Cpu,
  Download,
  Plug,
  Plus,
  Power,
  RefreshCw,
  Save,
  ShieldCheck,
  Terminal,
  Trash2,
  Wrench,
} from 'lucide-react';
import type {
  AuditLogEntry,
  AuthMode,
  CliToolConfig,
  McpServerView,
  McpTransport,
  ProviderView,
  SystemHealth,
  ToolRiskLevel,
  ToolView,
  UsageStat,
} from '../types/api';
import { api } from '../lib/api';

interface SettingsViewProps {
  providers: ProviderView[];
  health: SystemHealth | null;
  onRefreshProviders: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  providers,
  health,
  onRefreshProviders,
  onToast,
}) => {
  const [tab, setTab] = useState<'providers' | 'tools' | 'system'>('providers');

  // Provider edit states
  const [drafts, setDrafts] = useState<
    Record<
      string,
      {
        baseUrl: string;
        defaultModel: string;
        authMode: AuthMode;
        apiKey: string;
        contextWindowOverride: string;
        headersText: string;
        enabled: boolean;
        isDefault: boolean;
      }
    >
  >({});
  const [addingCustom, setAddingCustom] = useState(false);
  const [customId, setCustomId] = useState('');
  const [customName, setCustomName] = useState('');
  const [customUrl, setCustomUrl] = useState('');
  const [customModel, setCustomModel] = useState('');
  const [customKey, setCustomKey] = useState('');
  const [customAuth, setCustomAuth] = useState<AuthMode>('SUBSCRIPTION_PROXY');
  const [testingId, setTestingId] = useState<string | null>(null);
  const [testResults, setTestResults] = useState<Record<string, { ok: boolean; text: string; models: string[] }>>({});

  // Tools / MCP / CLI
  const [tools, setTools] = useState<ToolView[]>([]);
  const [mcpServers, setMcpServers] = useState<McpServerView[]>([]);
  const [cliTools, setCliTools] = useState<CliToolConfig[]>([]);
  const [mcpName, setMcpName] = useState('');
  const [mcpTransport, setMcpTransport] = useState<McpTransport>('STDIO');
  const [mcpCmd, setMcpCmd] = useState('');
  const [mcpUrl, setMcpUrl] = useState('');
  const [cliName, setCliName] = useState('');
  const [cliDesc, setCliDesc] = useState('');
  const [cliTpl, setCliTpl] = useState('');

  // System stats
  const [usage, setUsage] = useState<UsageStat[]>([]);
  const [audit, setAudit] = useState<AuditLogEntry[]>([]);

  useEffect(() => {
    const map: typeof drafts = {};
    for (const p of providers) {
      map[p.id] = {
        baseUrl: p.baseUrl,
        defaultModel: p.defaultModel,
        authMode: p.authMode,
        apiKey: '',
        contextWindowOverride: p.contextWindowOverride ? String(p.contextWindowOverride) : '',
        headersText: Object.entries(p.extraHeaders ?? {})
          .map(([k, v]) => `${k}: ${v}`)
          .join('\n'),
        enabled: p.enabled,
        isDefault: p.isDefault,
      };
    }
    setDrafts(map);
  }, [providers]);

  const loadToolsAndSystem = async () => {
    const [t, m, c, u, a] = await Promise.all([
      api.listTools().catch(() => ({ items: [] })),
      api.listMcpServers().catch(() => ({ items: [] })),
      api.listCliTools().catch(() => ({ items: [] })),
      api.usage().catch(() => ({ items: [] })),
      api.audit(50).catch(() => ({ items: [] })),
    ]);
    setTools(t.items);
    setMcpServers(m.items);
    setCliTools(c.items);
    setUsage(u.items);
    setAudit(a.items);
  };

  useEffect(() => {
    void loadToolsAndSystem();
  }, []);

  const parseHeaders = (raw: string): Record<string, string> => {
    const out: Record<string, string> = {};
    for (const line of raw.split('\n')) {
      const idx = line.indexOf(':');
      if (idx > 0) {
        const k = line.slice(0, idx).trim();
        const v = line.slice(idx + 1).trim();
        if (k) out[k] = v;
      }
    }
    return out;
  };

  const handleSaveProvider = async (p: ProviderView) => {
    const d = drafts[p.id];
    if (!d) return;
    try {
      const ctxVal = d.contextWindowOverride.trim() ? Number(d.contextWindowOverride.trim()) : null;
      await api.saveProvider(p.id, {
        displayName: p.displayName,
        providerType: p.providerType,
        authMode: d.authMode,
        baseUrl: d.baseUrl.trim(),
        apiKey: d.apiKey.trim() || undefined,
        defaultModel: d.defaultModel.trim(),
        extraHeaders: parseHeaders(d.headersText),
        contextWindowOverride: ctxVal && ctxVal > 0 ? ctxVal : null,
        enabled: d.enabled,
        isDefault: d.isDefault,
      });
      await onRefreshProviders();
      onToast(`${p.displayName} 配置已加密保存`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleCreateCustomProvider = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!customId.trim() || !customName.trim() || !customUrl.trim() || !customModel.trim()) return;
    try {
      await api.saveProvider(customId.trim(), {
        displayName: customName.trim(),
        providerType: 'CUSTOM',
        authMode: customAuth,
        baseUrl: customUrl.trim(),
        apiKey: customKey.trim() || undefined,
        defaultModel: customModel.trim(),
        enabled: true,
        isDefault: false,
      });
      setAddingCustom(false);
      setCustomId('');
      setCustomName('');
      setCustomUrl('');
      setCustomModel('');
      setCustomKey('');
      await onRefreshProviders();
      onToast('自定义供应商 / 订阅代理已添加', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleTestProvider = async (id: string) => {
    setTestingId(id);
    try {
      const rep = await api.testProvider(id);
      setTestResults((m) => ({
        ...m,
        [id]: {
          ok: rep.ok,
          text: rep.ok
            ? `连接成功 (${rep.latencyMs}ms)${rep.discoveredModels.length > 0 ? ` · 发现 ${rep.discoveredModels.length} 个模型` : ''}`
            : rep.error || '连接失败',
          models: rep.discoveredModels,
        },
      }));
      if (rep.ok) await onRefreshProviders();
    } catch (err) {
      setTestResults((m) => ({
        ...m,
        [id]: { ok: false, text: (err as Error).message, models: [] },
      }));
    } finally {
      setTestingId(null);
    }
  };

  const handleCreateMcp = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!mcpName.trim()) return;
    try {
      const parts = mcpCmd.trim().split(/\s+/).filter(Boolean);
      await api.createMcpServer({
        name: mcpName.trim(),
        transport: mcpTransport,
        command: mcpTransport === 'STDIO' ? parts[0] ?? '' : null,
        args: mcpTransport === 'STDIO' ? parts.slice(1) : [],
        url: mcpTransport === 'SSE' ? mcpUrl.trim() : null,
        enabled: true,
      });
      setMcpName('');
      setMcpCmd('');
      setMcpUrl('');
      await loadToolsAndSystem();
      onToast('MCP Server 已注册，点击同步即可发现工具', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleCreateCli = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!cliName.trim() || !cliTpl.trim()) return;
    try {
      await api.createCliTool({
        name: cliName.trim(),
        description: cliDesc.trim() || '自定义 CLI 工具',
        commandTemplate: cliTpl.trim(),
        riskLevel: 'COMMAND' as ToolRiskLevel,
        timeoutSeconds: 30,
        enabled: true,
      });
      setCliName('');
      setCliDesc('');
      setCliTpl('');
      await loadToolsAndSystem();
      onToast('自定义 CLI 工具已注册', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const totalTokens = usage.reduce((acc, u) => acc + u.promptTokens + u.completionTokens, 0);

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">
            模型引擎、工具桥接与系统治理
          </h2>
          <p className="text-xs text-[var(--ink-muted)] mt-0.5">
            聚焦精调 DeepSeek、本地 Ollama、Kimi 与 OpenAI / 订阅代理，所有 API Key 经 AES-256-GCM 本地加密
          </p>
        </div>

        <div className="inline-flex rounded-full p-1 bg-[var(--bg-sidebar)] border border-[var(--border-soft)] text-xs">
          {[
            { id: 'providers', label: '大模型路由', icon: Cpu },
            { id: 'tools', label: '工具 / MCP / CLI', icon: Wrench },
            { id: 'system', label: '用量与审计', icon: Activity },
          ].map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              onClick={() => setTab(id as typeof tab)}
              className={`inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 font-medium transition-all cursor-pointer ${
                tab === id
                  ? 'bg-[var(--bg-surface)] text-[var(--accent)] shadow-2xs'
                  : 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)]'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />
              {label}
            </button>
          ))}
        </div>
      </header>

      <div className="flex-1 overflow-y-auto p-6">
        <div className="max-w-5xl mx-auto">
          {tab === 'providers' && (
            <div className="space-y-4">
              <div className="flex justify-end">
                <button
                  type="button"
                  onClick={() => setAddingCustom((v) => !v)}
                  className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-medium border border-[var(--border-strong)] bg-[var(--bg-surface)] hover:bg-[var(--bg-elevated)] cursor-pointer"
                >
                  <Plus className="w-3.5 h-3.5 text-[var(--accent)]" />
                  新增自定义供应商 / 订阅代理
                </button>
              </div>

              {addingCustom && (
                <form
                  onSubmit={(e) => void handleCreateCustomProvider(e)}
                  className="rounded-2xl border border-[var(--accent-ring)] bg-[var(--bg-surface)] p-4 grid grid-cols-1 md:grid-cols-6 gap-2.5 text-xs animate-fade-up"
                >
                  <input required value={customId} onChange={(e) => setCustomId(e.target.value)} placeholder="ID（如 my-relay）" className="rounded-xl px-3 py-2 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={customName} onChange={(e) => setCustomName(e.target.value)} placeholder="显示名称" className="rounded-xl px-3 py-2 border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={customUrl} onChange={(e) => setCustomUrl(e.target.value)} placeholder="https://relay.example.com/v1" className="md:col-span-2 rounded-xl px-3 py-2 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={customModel} onChange={(e) => setCustomModel(e.target.value)} placeholder="默认模型 ID" className="rounded-xl px-3 py-2 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <select value={customAuth} onChange={(e) => setCustomAuth(e.target.value as AuthMode)} className="rounded-xl px-2.5 py-2 border border-[var(--border-soft)] bg-[var(--bg-canvas)]">
                    <option value="SUBSCRIPTION_PROXY">订阅 / 中转代理</option>
                    <option value="API_KEY">API Key</option>
                  </select>
                  <input type="password" value={customKey} onChange={(e) => setCustomKey(e.target.value)} placeholder="API Key / Token" className="md:col-span-4 rounded-xl px-3 py-2 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <button type="submit" className="md:col-span-2 rounded-xl py-2 font-medium bg-[var(--accent)] text-white cursor-pointer">
                    加密保存并添加
                  </button>
                </form>
              )}

              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {providers.map((p) => {
                const d = drafts[p.id];
                if (!d) return null;
                const tr = testResults[p.id];
                return (
                  <div
                    key={p.id}
                    className={`rounded-2xl border p-5 bg-[var(--bg-surface)] space-y-3 transition-all ${
                      p.isDefault ? 'border-[var(--accent-ring)] shadow-xs' : 'border-[var(--border-soft)]'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="font-semibold text-sm text-[var(--ink-primary)]">{p.displayName}</span>
                          {p.isDefault && (
                            <span className="px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--accent-soft)] text-[var(--accent)]">
                              主力默认
                            </span>
                          )}
                        </div>
                        <div className="text-[11px] text-[var(--ink-muted)] font-mono-code">
                          {p.providerType} · {p.hasApiKey ? `密钥 ${p.apiKeyMasked}` : p.providerType === 'OLLAMA' ? '本机免密钥' : '未填密钥'}
                        </div>
                      </div>
                      <label className="inline-flex items-center gap-1.5 text-xs text-[var(--ink-secondary)] cursor-pointer">
                        <input
                          type="checkbox"
                          checked={d.enabled}
                          onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, enabled: e.target.checked } }))}
                          className="accent-[var(--accent)]"
                        />
                        启用
                      </label>
                    </div>

                    <div className="space-y-2 text-xs">
                      <div className="grid grid-cols-2 gap-2">
                        <div>
                          <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">接入模式</label>
                          <select
                            value={d.authMode}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, authMode: e.target.value as AuthMode } }))}
                            className="w-full rounded-xl px-2.5 py-1.5 border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                          >
                            <option value="API_KEY">官方 API Key</option>
                            <option value="SUBSCRIPTION_PROXY">订阅 / 中转代理</option>
                            <option value="LOCAL_NONE">本地无密钥 (Ollama)</option>
                          </select>
                        </div>
                        <div>
                          <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">默认模型</label>
                          <input
                            value={d.defaultModel}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, defaultModel: e.target.value } }))}
                            className="w-full rounded-xl px-2.5 py-1.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                          />
                        </div>
                      </div>

                      <div>
                        <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">Base URL</label>
                        <input
                          value={d.baseUrl}
                          onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, baseUrl: e.target.value } }))}
                          className="w-full rounded-xl px-2.5 py-1.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                        />
                      </div>

                      {d.authMode !== 'LOCAL_NONE' && (
                        <div>
                          <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">API Key / 订阅令牌（留空保持不变）</label>
                          <input
                            type="password"
                            value={d.apiKey}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, apiKey: e.target.value } }))}
                            placeholder={p.hasApiKey ? p.apiKeyMasked : '输入密钥…'}
                            className="w-full rounded-xl px-2.5 py-1.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                          />
                        </div>
                      )}

                      <details className="pt-0.5">
                        <summary className="text-[11px] text-[var(--ink-muted)] cursor-pointer hover:text-[var(--ink-secondary)]">
                          高级配置（上下文窗口覆盖 / 自定义代理请求头）
                        </summary>
                        <div className="mt-2 space-y-2">
                          <input
                            type="number"
                            value={d.contextWindowOverride}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, contextWindowOverride: e.target.value } }))}
                            placeholder="上下文窗口覆盖（留空用模型默认，如 128000）"
                            className="w-full rounded-xl px-2.5 py-1.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                          />
                          <textarea
                            rows={2}
                            value={d.headersText}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, headersText: e.target.value } }))}
                            placeholder="自定义请求头，每行一个（如 X-Subscription-Tier: pro）"
                            className="w-full rounded-xl px-2.5 py-1.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                          />
                        </div>
                      </details>
                    </div>

                    {tr && (
                      <div
                        className={`rounded-xl px-3 py-2 text-[11px] ${
                          tr.ok
                            ? 'bg-[var(--sage-soft)] text-[var(--sage)]'
                            : 'bg-[var(--crimson-soft)] text-[var(--crimson)]'
                        }`}
                      >
                        {tr.text}
                      </div>
                    )}

                    <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                      <label className="inline-flex items-center gap-1.5 text-xs text-[var(--ink-secondary)] cursor-pointer">
                        <input
                          type="checkbox"
                          checked={d.isDefault}
                          onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, isDefault: e.target.checked } }))}
                          className="accent-[var(--accent)]"
                        />
                        设为默认主力
                      </label>
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          disabled={testingId === p.id}
                          onClick={() => void handleTestProvider(p.id)}
                          className="inline-flex items-center gap-1 rounded-full px-3 py-1.5 text-xs border border-[var(--border-strong)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
                        >
                          <RefreshCw className={`w-3 h-3 ${testingId === p.id ? 'animate-spin' : ''}`} />
                          {p.providerType === 'OLLAMA' ? '探测本地模型' : '测试连通'}
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleSaveProvider(p)}
                          className="inline-flex items-center gap-1 rounded-full px-3.5 py-1.5 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer"
                        >
                          <Save className="w-3 h-3" /> 保存
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })}
              </div>
            </div>
          )}

          {tab === 'tools' && (
            <div className="space-y-5">
              {/* Built-in & registered tools */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3">
                <div className="text-xs font-semibold text-[var(--ink-primary)]">
                  Agent 已挂载工具清单 ({tools.length})
                </div>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                  {tools.map((t) => (
                    <div
                      key={t.name}
                      className="rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)] flex items-start justify-between gap-2 text-xs"
                    >
                      <div className="space-y-0.5 min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="font-mono-code font-medium text-[var(--ink-primary)]">{t.name}</span>
                          <span className="px-1.5 py-0.5 rounded-full text-[10px] bg-[var(--bg-surface)] text-[var(--ink-muted)]">
                            {t.riskLevel}
                          </span>
                        </div>
                        <p className="text-[11px] text-[var(--ink-muted)] line-clamp-2">{t.description}</p>
                      </div>
                      <input
                        type="checkbox"
                        checked={t.enabled}
                        onChange={async (e) => {
                          await api.patchTool(t.name, { enabled: e.target.checked });
                          await loadToolsAndSystem();
                        }}
                        className="accent-[var(--accent)] mt-1 cursor-pointer"
                      />
                    </div>
                  ))}
                </div>
              </div>

              {/* MCP Servers */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3">
                <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                  <Plug className="w-4 h-4 text-[var(--accent)]" />
                  外部 MCP Server 注册表（STDIO / SSE JSON-RPC 2.0）
                </div>
                <form onSubmit={(e) => void handleCreateMcp(e)} className="grid grid-cols-1 md:grid-cols-12 gap-2">
                  <input required value={mcpName} onChange={(e) => setMcpName(e.target.value)} placeholder="名称（如 filesystem）" className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <select value={mcpTransport} onChange={(e) => setMcpTransport(e.target.value as McpTransport)} className="md:col-span-2 rounded-xl px-2.5 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]">
                    <option value="STDIO">STDIO 子进程</option>
                    <option value="SSE">HTTP / SSE</option>
                  </select>
                  {mcpTransport === 'STDIO' ? (
                    <input required value={mcpCmd} onChange={(e) => setMcpCmd(e.target.value)} placeholder="启动命令及参数（如 npx -y @modelcontextprotocol/server-memory）" className="md:col-span-5 rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  ) : (
                    <input required value={mcpUrl} onChange={(e) => setMcpUrl(e.target.value)} placeholder="http://127.0.0.1:3001/mcp" className="md:col-span-5 rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  )}
                  <button type="submit" className="md:col-span-2 rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer">
                    添加 MCP
                  </button>
                </form>

                {mcpServers.map((s) => (
                  <div key={s.id} className="rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)] flex items-center justify-between gap-2 text-xs">
                    <div>
                      <span className="font-medium text-[var(--ink-primary)]">{s.name}</span>
                      <span className="ml-2 font-mono-code text-[11px] text-[var(--ink-muted)]">{s.transport} · {s.status}</span>
                    </div>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={async () => {
                          try {
                            await api.syncMcpServer(s.id);
                            await loadToolsAndSystem();
                            onToast(`MCP「${s.name}」工具发现完成`, 'success');
                          } catch (err) {
                            onToast((err as Error).message, 'error');
                          }
                        }}
                        className="px-2.5 py-1 rounded-full text-[11px] bg-[var(--accent-soft)] text-[var(--accent)] cursor-pointer"
                      >
                        发现工具
                      </button>
                      <button
                        type="button"
                        onClick={async () => {
                          await api.deleteMcpServer(s.id);
                          await loadToolsAndSystem();
                        }}
                        className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>

              {/* Custom CLI tools */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3">
                <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                  <Terminal className="w-4 h-4 text-[var(--accent)]" />
                  自定义 CLI 工具适配
                </div>
                <form onSubmit={(e) => void handleCreateCli(e)} className="grid grid-cols-1 md:grid-cols-12 gap-2">
                  <input required value={cliName} onChange={(e) => setCliName(e.target.value)} placeholder="工具名（如 git_log）" className="md:col-span-3 rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input value={cliDesc} onChange={(e) => setCliDesc(e.target.value)} placeholder="用途说明" className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={cliTpl} onChange={(e) => setCliTpl(e.target.value)} placeholder="命令模板（如 git log -n {{count}} --oneline）" className="md:col-span-4 rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <button type="submit" className="md:col-span-2 rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer">
                    注册 CLI
                  </button>
                </form>
                {cliTools.map((c) => (
                  <div key={c.id} className="rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)] flex items-center justify-between text-xs">
                    <div>
                      <span className="font-mono-code font-medium text-[var(--ink-primary)]">{c.name}</span>
                      <span className="ml-2 font-mono-code text-[11px] text-[var(--ink-muted)]">{c.commandTemplate}</span>
                    </div>
                    <button
                      type="button"
                      onClick={async () => {
                        await api.deleteCliTool(c.id);
                        await loadToolsAndSystem();
                      }}
                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}

          {tab === 'system' && (
            <div className="space-y-5">
              {/* Health & actions */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-5 flex flex-wrap items-center justify-between gap-4">
                <div className="space-y-1">
                  <div className="flex items-center gap-2 text-sm font-semibold text-[var(--ink-primary)]">
                    <CheckCircle2 className="w-4 h-4 text-[var(--sage)]" />
                    A1ex 本地引擎运行状态：{health?.status ?? 'CHECKING'}
                  </div>
                  <div className="text-xs font-mono-code text-[var(--ink-muted)]">
                    Java {health?.javaVersion ?? '21'} · 嵌入引擎 {health?.embeddingEngine ?? 'bge-small-zh-v1.5-q'} · 数据目录 {health?.dataDir ?? '~/.a1ex'} · 累计用量 {totalTokens.toLocaleString()} tokens
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={async () => {
                      try {
                        const res = await api.exportBackup();
                        onToast(`本地备份已导出至 ${res.path}`, 'success');
                      } catch (err) {
                        onToast((err as Error).message, 'error');
                      }
                    }}
                    className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium border border-[var(--border-strong)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
                  >
                    <Download className="w-3.5 h-3.5" /> 导出本地备份
                  </button>
                  <button
                    type="button"
                    onClick={async () => {
                      if (!window.confirm('确认优雅关闭本地 A1ex 后端服务？')) return;
                      try {
                        await api.shutdown();
                        onToast('正在执行 SQLite WAL 落盘并安全退出…', 'info');
                      } catch {
                        // expected as server closes
                      }
                    }}
                    className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--crimson)] text-white hover:opacity-90 cursor-pointer"
                  >
                    <Power className="w-3.5 h-3.5" /> 优雅退出
                  </button>
                </div>
              </div>

              {/* Token usage visual bar chart + table */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-[var(--ink-primary)]">模型 Token 用量统计</span>
                  <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">
                    快捷键 Ctrl+K 随时呼出命令面板
                  </span>
                </div>
                {usage.length === 0 ? (
                  <div className="py-5 text-center text-xs text-[var(--ink-muted)]">尚无模型调用记录</div>
                ) : (
                  <>
                    <div className="flex items-end gap-2 h-24 pt-3 px-2 rounded-xl bg-[var(--bg-canvas)] border border-[var(--border-soft)]">
                      {(() => {
                        const recent = usage.slice(0, 12).reverse();
                        const maxVal = Math.max(...recent.map((r) => r.promptTokens + r.completionTokens), 1);
                        return recent.map((u, idx) => {
                          const total = u.promptTokens + u.completionTokens;
                          const pct = Math.max(8, Math.round((total / maxVal) * 100));
                          return (
                            <div key={`${u.day}-${idx}`} className="flex-1 flex flex-col items-center gap-1 h-full justify-end">
                              <div
                                title={`${u.day} · ${u.modelId}: ${total.toLocaleString()} tokens`}
                                className="w-full max-w-[26px] rounded-t-md bg-[var(--accent)]/80 hover:bg-[var(--accent)] transition-all"
                                style={{ height: `${pct}%` }}
                              />
                              <span className="text-[9.5px] font-mono-code text-[var(--ink-muted)] truncate max-w-full">
                                {u.day.slice(5)}
                              </span>
                            </div>
                          );
                        });
                      })()}
                    </div>
                    <div className="overflow-x-auto">
                      <table className="w-full text-xs">
                        <thead>
                          <tr className="text-left text-[var(--ink-muted)] border-b border-[var(--border-soft)]">
                            <th className="py-2">日期</th>
                            <th>供应商</th>
                            <th>模型</th>
                            <th className="text-right">输入 Token</th>
                            <th className="text-right">输出 Token</th>
                            <th className="text-right">预估费用</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-[var(--border-soft)] font-mono-code">
                          {usage.map((u, idx) => (
                            <tr key={`${u.day}-${u.modelId}-${idx}`}>
                              <td className="py-2">{u.day}</td>
                              <td>{u.providerId}</td>
                              <td>{u.modelId}</td>
                              <td className="text-right">{u.promptTokens.toLocaleString()}</td>
                              <td className="text-right">{u.completionTokens.toLocaleString()}</td>
                              <td className="text-right">${Number(u.estimatedCostUsd ?? 0).toFixed(4)}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </>
                )}
              </div>

              {/* Audit log */}
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-2.5">
                <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                  <ShieldCheck className="w-4 h-4 text-[var(--sage)]" />
                  安全与工具执行审计日志（自动脱敏）
                </div>
                <div className="max-h-64 overflow-y-auto divide-y divide-[var(--border-soft)] text-xs">
                  {audit.length === 0 ? (
                    <div className="py-5 text-center text-[var(--ink-muted)]">暂无审计记录</div>
                  ) : (
                    audit.map((a) => (
                      <div key={a.id} className="py-2 flex items-center justify-between gap-2">
                        <div className="min-w-0">
                          <span className="font-mono-code text-[var(--accent)] mr-2">[{a.category}]</span>
                          <span className="font-medium text-[var(--ink-primary)]">{a.action}</span>
                          {a.target && <span className="ml-1.5 text-[var(--ink-muted)] font-mono-code">{a.target}</span>}
                        </div>
                        <span className="text-[11px] font-mono-code text-[var(--ink-muted)] shrink-0">{a.outcome}</span>
                      </div>
                    ))
                  )}
                </div>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
