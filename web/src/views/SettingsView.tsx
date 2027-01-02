import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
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
import {
  AtelierDrawer,
  EDITORIAL_EASE,
  SpringSwitch,
  SpringTabs,
} from '../components/MotionPrimitives';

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
  const [customDrawerOpen, setCustomDrawerOpen] = useState(false);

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
  const [customId, setCustomId] = useState('');
  const [customName, setCustomName] = useState('');
  const [customUrl, setCustomUrl] = useState('');
  const [customModel, setCustomModel] = useState('');
  const [customKey, setCustomKey] = useState('');
  const [customAuth, setCustomAuth] = useState<AuthMode>('SUBSCRIPTION_PROXY');
  const [testingId, setTestingId] = useState<string | null>(null);
  const [testResults, setTestResults] = useState<Record<string, { ok: boolean; text: string; models: string[] }>>({});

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
      setCustomDrawerOpen(false);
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
    <div className="h-full flex flex-col overflow-hidden">
      <header className="shrink-0 px-8 lg:px-12 pt-7 pb-0 border-b border-[var(--border-soft)]">
        <div className="flex flex-wrap items-end justify-between gap-4 pb-5">
          <div>
            <div className="eyebrow">MODEL ENGINE · GOVERNANCE · AES-256-GCM VAULT</div>
            <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)] mt-1">
              模型路由、工具与系统治理
            </h1>
          </div>
          {tab === 'providers' && (
            <button
              type="button"
              onClick={() => setCustomDrawerOpen(true)}
              className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" /> 新增自定义代理
            </button>
          )}
        </div>

        <SpringTabs
          layoutId="settings-tabs-pill"
          value={tab}
          onChange={setTab}
          items={[
            { id: 'providers', label: '大模型路由', icon: Cpu, badge: providers.length },
            { id: 'tools', label: '工具 / MCP / CLI', icon: Wrench, badge: tools.length },
            { id: 'system', label: '用量与审计', icon: Activity },
          ]}
        />
      </header>

      <div className="flex-1 overflow-y-auto px-8 lg:px-12 py-8">
        <div className="max-w-5xl">
          <AnimatePresence mode="wait">
            {tab === 'providers' && (
              <motion.div
                key="providers"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="border-t border-[var(--border-soft)] grid grid-cols-1 md:grid-cols-2"
              >
                {providers.map((p, idx) => {
                  const d = drafts[p.id];
                  if (!d) return null;
                  const tr = testResults[p.id];
                  return (
                    <div
                      key={p.id}
                      className={`p-7 border-b border-[var(--border-soft)] space-y-4 transition-colors hover:bg-[var(--bg-surface)]/55 ${
                        idx % 2 === 0 ? 'md:border-r' : ''
                      }`}
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div>
                          <div className="flex items-center gap-2.5">
                            <span
                              className={`w-2 h-2 rounded-full ${
                                p.enabled && (p.hasApiKey || p.authMode === 'LOCAL_NONE')
                                  ? 'bg-[var(--sage)]'
                                  : 'bg-[var(--ink-muted)]/40'
                              }`}
                            />
                            <span className="font-display text-2xl text-[var(--ink-primary)]">{p.displayName}</span>
                            {p.isDefault && (
                              <span className="eyebrow text-[var(--accent)]">DEFAULT</span>
                            )}
                          </div>
                          <div className="text-[11px] font-mono-code text-[var(--ink-muted)] mt-0.5">
                            {p.providerType} · {p.hasApiKey ? p.apiKeyMasked : p.providerType === 'OLLAMA' ? '本机免密钥' : '未填密钥'}
                          </div>
                        </div>
                        <SpringSwitch
                          checked={d.enabled}
                          onChange={(v) => setDrafts((m) => ({ ...m, [p.id]: { ...d, enabled: v } }))}
                        />
                      </div>

                      <div className="space-y-3 text-xs">
                        <div className="grid grid-cols-2 gap-4">
                          <div>
                            <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">接入模式</label>
                            <select
                              value={d.authMode}
                              onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, authMode: e.target.value as AuthMode } }))}
                              className="w-full hairline-input py-1.5 bg-transparent"
                            >
                              <option value="API_KEY" className="bg-[var(--bg-surface)]">官方 API Key</option>
                              <option value="SUBSCRIPTION_PROXY" className="bg-[var(--bg-surface)]">订阅 / 中转代理</option>
                              <option value="LOCAL_NONE" className="bg-[var(--bg-surface)]">本地无密钥 (Ollama)</option>
                            </select>
                          </div>
                          <div>
                            <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">默认模型</label>
                            <input
                              value={d.defaultModel}
                              onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, defaultModel: e.target.value } }))}
                              className="w-full hairline-input py-1.5 font-mono-code"
                            />
                          </div>
                        </div>

                        <div>
                          <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">Base URL</label>
                          <input
                            value={d.baseUrl}
                            onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, baseUrl: e.target.value } }))}
                            className="w-full hairline-input py-1.5 font-mono-code"
                          />
                        </div>

                        {d.authMode !== 'LOCAL_NONE' && (
                          <div>
                            <label className="block text-[10.5px] text-[var(--ink-muted)] mb-1">API Key（留空保持不变）</label>
                            <input
                              type="password"
                              value={d.apiKey}
                              onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, apiKey: e.target.value } }))}
                              placeholder={p.hasApiKey ? p.apiKeyMasked : '输入密钥…'}
                              className="w-full hairline-input py-1.5 font-mono-code"
                            />
                          </div>
                        )}

                        <details className="pt-1">
                          <summary className="text-[11px] text-[var(--ink-muted)] cursor-pointer hover:text-[var(--ink-primary)]">
                            高级配置（上下文覆盖 / 自定义代理请求头）
                          </summary>
                          <div className="mt-3 space-y-2.5">
                            <input
                              type="number"
                              value={d.contextWindowOverride}
                              onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, contextWindowOverride: e.target.value } }))}
                              placeholder="上下文窗口覆盖（留空用模型默认）"
                              className="w-full hairline-input py-1.5 font-mono-code"
                            />
                            <textarea
                              rows={2}
                              value={d.headersText}
                              onChange={(e) => setDrafts((m) => ({ ...m, [p.id]: { ...d, headersText: e.target.value } }))}
                              placeholder="自定义请求头，每行一个（如 X-Tier: pro）"
                              className="w-full rounded-xl p-2.5 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-surface)]"
                            />
                          </div>
                        </details>
                      </div>

                      {tr && (
                        <div className={`text-xs font-medium ${tr.ok ? 'text-[var(--sage)]' : 'text-[var(--crimson)]'}`}>
                          {tr.text}
                        </div>
                      )}

                      <div className="flex items-center justify-between gap-2 pt-2">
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
                            className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface)] cursor-pointer"
                          >
                            <RefreshCw className={`w-3 h-3 ${testingId === p.id ? 'animate-spin' : ''}`} />
                            {p.providerType === 'OLLAMA' ? '探测模型' : '测试连通'}
                          </button>
                          <button
                            type="button"
                            onClick={() => void handleSaveProvider(p)}
                            className="tactile-btn inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
                          >
                            <Save className="w-3 h-3" /> 保存
                          </button>
                        </div>
                      </div>
                    </div>
                  );
                })}
              </motion.div>
            )}

            {tab === 'tools' && (
              <motion.div
                key="tools"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="space-y-10"
              >
                <section className="space-y-4">
                  <div className="eyebrow">REGISTERED AGENT TOOLS · {tools.length}</div>
                  <div className="border-t border-[var(--border-soft)] grid grid-cols-1 md:grid-cols-2">
                    {tools.map((t, idx) => (
                      <div
                        key={t.name}
                        className={`py-4 px-5 border-b border-[var(--border-soft)] flex items-start justify-between gap-4 text-xs ${
                          idx % 2 === 0 ? 'md:border-r' : ''
                        }`}
                      >
                        <div className="space-y-1 min-w-0">
                          <div className="flex items-center gap-2">
                            <span className="font-mono-code font-medium text-[var(--ink-primary)]">{t.name}</span>
                            <span className="text-[10px] font-mono-code text-[var(--brass)]">{t.riskLevel}</span>
                          </div>
                          <p className="text-[11.5px] text-[var(--ink-muted)] line-clamp-2 leading-relaxed">{t.description}</p>
                        </div>
                        <SpringSwitch
                          checked={t.enabled}
                          onChange={async (v) => {
                            await api.patchTool(t.name, { enabled: v });
                            await loadToolsAndSystem();
                          }}
                        />
                      </div>
                    ))}
                  </div>
                </section>

                <section className="space-y-4">
                  <div className="flex items-center gap-2 eyebrow">
                    <Plug className="w-3.5 h-3.5" /> MCP SERVERS (JSON-RPC 2.0)
                  </div>
                  <form onSubmit={(e) => void handleCreateMcp(e)} className="grid grid-cols-1 md:grid-cols-12 gap-3 text-xs items-end">
                    <input required value={mcpName} onChange={(e) => setMcpName(e.target.value)} placeholder="名称（如 filesystem）" className="md:col-span-3 hairline-input py-2" />
                    <select value={mcpTransport} onChange={(e) => setMcpTransport(e.target.value as McpTransport)} className="md:col-span-2 hairline-input py-2 bg-transparent">
                      <option value="STDIO" className="bg-[var(--bg-surface)]">STDIO 子进程</option>
                      <option value="SSE" className="bg-[var(--bg-surface)]">HTTP / SSE</option>
                    </select>
                    {mcpTransport === 'STDIO' ? (
                      <input required value={mcpCmd} onChange={(e) => setMcpCmd(e.target.value)} placeholder="启动命令及参数" className="md:col-span-5 hairline-input py-2 font-mono-code" />
                    ) : (
                      <input required value={mcpUrl} onChange={(e) => setMcpUrl(e.target.value)} placeholder="http://127.0.0.1:3001/mcp" className="md:col-span-5 hairline-input py-2 font-mono-code" />
                    )}
                    <button type="submit" className="tactile-btn md:col-span-2 rounded-xl py-2 font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer">
                      添加 MCP
                    </button>
                  </form>
                  <div className="divide-y divide-[var(--border-soft)]">
                    {mcpServers.map((s) => (
                      <div key={s.id} className="py-3 flex items-center justify-between text-xs">
                        <div>
                          <span className="font-medium text-[var(--ink-primary)]">{s.name}</span>
                          <span className="ml-2 font-mono-code text-[11px] text-[var(--ink-muted)]">{s.transport} · {s.status}</span>
                        </div>
                        <div className="flex items-center gap-3">
                          <button
                            type="button"
                            onClick={async () => {
                              try {
                                await api.syncMcpServer(s.id);
                                await loadToolsAndSystem();
                                onToast(`MCP「${s.name}」工具同步完成`, 'success');
                              } catch (err) {
                                onToast((err as Error).message, 'error');
                              }
                            }}
                            className="text-[var(--accent)] hover:underline cursor-pointer font-medium"
                          >
                            发现工具
                          </button>
                          <button type="button" onClick={async () => { await api.deleteMcpServer(s.id); await loadToolsAndSystem(); }} className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer">
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                </section>

                <section className="space-y-4">
                  <div className="flex items-center gap-2 eyebrow">
                    <Terminal className="w-3.5 h-3.5" /> CUSTOM CLI ADAPTERS
                  </div>
                  <form onSubmit={(e) => void handleCreateCli(e)} className="grid grid-cols-1 md:grid-cols-12 gap-3 text-xs items-end">
                    <input required value={cliName} onChange={(e) => setCliName(e.target.value)} placeholder="工具名（如 git_log）" className="md:col-span-3 hairline-input py-2 font-mono-code" />
                    <input value={cliDesc} onChange={(e) => setCliDesc(e.target.value)} placeholder="用途说明" className="md:col-span-3 hairline-input py-2" />
                    <input required value={cliTpl} onChange={(e) => setCliTpl(e.target.value)} placeholder="git log -n {{count}} --oneline" className="md:col-span-4 hairline-input py-2 font-mono-code" />
                    <button type="submit" className="tactile-btn md:col-span-2 rounded-xl py-2 font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer">
                      注册 CLI
                    </button>
                  </form>
                  <div className="divide-y divide-[var(--border-soft)]">
                    {cliTools.map((c) => (
                      <div key={c.id} className="py-3 flex items-center justify-between text-xs">
                        <div>
                          <span className="font-mono-code font-medium text-[var(--ink-primary)]">{c.name}</span>
                          <span className="ml-2 font-mono-code text-[11px] text-[var(--ink-muted)]">{c.commandTemplate}</span>
                        </div>
                        <button type="button" onClick={async () => { await api.deleteCliTool(c.id); await loadToolsAndSystem(); }} className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer">
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    ))}
                  </div>
                </section>
              </motion.div>
            )}

            {tab === 'system' && (
              <motion.div
                key="system"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="space-y-9"
              >
                <div className="pb-6 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-4">
                  <div className="space-y-1.5">
                    <div className="flex items-center gap-2 text-base font-serif-editorial font-medium text-[var(--ink-primary)]">
                      <CheckCircle2 className="w-4 h-4 text-[var(--sage)]" />
                      本地引擎状态：{health?.status ?? 'CHECKING'}
                    </div>
                    <div className="text-xs font-mono-code text-[var(--ink-muted)]">
                      Java {health?.javaVersion ?? '21'} · {health?.embeddingEngine ?? 'bge-small-zh-v1.5-q'} · {health?.dataDir ?? '~/.a1ex'} · 累计 {totalTokens.toLocaleString()} tokens
                    </div>
                  </div>
                  <div className="flex items-center gap-2.5">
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
                      className="inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-medium border border-[var(--border-strong)] hover:bg-[var(--bg-surface)] cursor-pointer"
                    >
                      <Download className="w-3.5 h-3.5" /> 导出本地备份
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        if (!window.confirm('确认优雅关闭本地 A1ex 后端服务？')) return;
                        try {
                          await api.shutdown(health?.instanceId);
                          onToast('正在执行 SQLite WAL 落盘并安全退出…', 'info');
                        } catch {}
                      }}
                      className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-medium bg-[var(--crimson)] text-white cursor-pointer"
                    >
                      <Power className="w-3.5 h-3.5" /> 优雅退出
                    </button>
                  </div>
                </div>

                <section className="space-y-4">
                  <div className="flex items-center justify-between">
                    <span className="eyebrow">TOKEN TELEMETRY</span>
                    <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">
                      Ctrl+K 命令面板 · Ctrl+Shift+M 瓷猫彩蛋
                    </span>
                  </div>
                  {usage.length === 0 ? (
                    <div className="py-8 text-xs text-[var(--ink-muted)]">尚无模型调用记录</div>
                  ) : (
                    <>
                      <div className="flex items-end gap-2.5 h-28 pt-4 pb-2 border-b border-[var(--border-soft)]">
                        {(() => {
                          const recent = usage.slice(0, 14).reverse();
                          const maxVal = Math.max(...recent.map((r) => r.promptTokens + r.completionTokens), 1);
                          return recent.map((u, idx) => {
                            const total = u.promptTokens + u.completionTokens;
                            const pct = Math.max(8, Math.round((total / maxVal) * 100));
                            return (
                              <div key={`${u.day}-${idx}`} className="flex-1 flex flex-col items-center gap-1.5 h-full justify-end">
                                <motion.div
                                  initial={{ height: 0 }}
                                  animate={{ height: `${pct}%` }}
                                  transition={{ duration: 0.45, delay: idx * 0.03, ease: EDITORIAL_EASE }}
                                  title={`${u.day} · ${u.modelId}: ${total.toLocaleString()} tokens`}
                                  className="w-full max-w-[26px] rounded-t-sm bg-gradient-to-t from-[var(--accent)] to-[var(--brass)]"
                                />
                                <span className="text-[10px] font-mono-code text-[var(--ink-muted)]">{u.day.slice(5)}</span>
                              </div>
                            );
                          });
                        })()}
                      </div>
                      <div className="overflow-x-auto">
                        <table className="w-full text-xs">
                          <thead>
                            <tr className="text-left text-[var(--ink-muted)] border-b border-[var(--border-strong)]">
                              <th className="py-2.5">日期</th>
                              <th>供应商</th>
                              <th>模型</th>
                              <th className="text-right">输入</th>
                              <th className="text-right">输出</th>
                              <th className="text-right">预估费用</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-[var(--border-soft)] font-mono-code">
                            {usage.map((u, idx) => (
                              <tr key={`${u.day}-${u.modelId}-${idx}`}>
                                <td className="py-2.5">{u.day}</td>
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
                </section>

                <section className="space-y-3">
                  <div className="flex items-center gap-2 eyebrow">
                    <ShieldCheck className="w-3.5 h-3.5 text-[var(--sage)]" /> SECURITY AUDIT LEDGER
                  </div>
                  <div className="max-h-72 overflow-y-auto divide-y divide-[var(--border-soft)] border-t border-[var(--border-soft)] text-xs">
                    {audit.length === 0 ? (
                      <div className="py-8 text-[var(--ink-muted)]">暂无审计记录</div>
                    ) : (
                      audit.map((a) => (
                        <div key={a.id} className="py-2.5 flex items-center justify-between gap-2">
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
                </section>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </div>

      <AtelierDrawer open={customDrawerOpen} onClose={() => setCustomDrawerOpen(false)} eyebrow="CUSTOM RELAY" title="新增自定义供应商">
        <form onSubmit={(e) => void handleCreateCustomProvider(e)} className="space-y-5 text-xs">
          <input required value={customId} onChange={(e) => setCustomId(e.target.value)} placeholder="唯一 ID（如 my-relay）" className="w-full hairline-input py-2 font-mono-code" />
          <input required value={customName} onChange={(e) => setCustomName(e.target.value)} placeholder="显示名称" className="w-full hairline-input py-2 text-sm" />
          <input required value={customUrl} onChange={(e) => setCustomUrl(e.target.value)} placeholder="Base URL（如 https://relay.example.com/v1）" className="w-full hairline-input py-2 font-mono-code" />
          <input required value={customModel} onChange={(e) => setCustomModel(e.target.value)} placeholder="默认模型 ID" className="w-full hairline-input py-2 font-mono-code" />
          <select value={customAuth} onChange={(e) => setCustomAuth(e.target.value as AuthMode)} className="w-full hairline-input py-2 bg-transparent">
            <option value="SUBSCRIPTION_PROXY" className="bg-[var(--bg-surface)]">订阅 / 中转代理</option>
            <option value="API_KEY" className="bg-[var(--bg-surface)]">API Key</option>
          </select>
          <input type="password" value={customKey} onChange={(e) => setCustomKey(e.target.value)} placeholder="API Key / Token" className="w-full hairline-input py-2 font-mono-code" />
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            加密保存并添加
          </button>
        </form>
      </AtelierDrawer>
    </div>
  );
};
