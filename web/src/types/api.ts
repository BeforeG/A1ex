export type ProviderType = 'DEEPSEEK' | 'OLLAMA' | 'KIMI' | 'OPENAI' | 'CUSTOM';
export type AuthMode = 'API_KEY' | 'SUBSCRIPTION_PROXY' | 'LOCAL_NONE';
export type ApprovalPolicy = 'ASK_BEFORE_RUN' | 'AUTO_APPROVE_WORKSPACE' | 'DENY';
export type MessageRole = 'SYSTEM' | 'USER' | 'ASSISTANT' | 'TOOL';
export type MemoryLayer = 'EPISODIC' | 'SEMANTIC' | 'PROCEDURAL';
export type TraitCategory = 'IDENTITY' | 'HABIT' | 'INTEREST' | 'WORK_STYLE' | 'GOAL' | 'PREFERENCE';
export type ToolRiskLevel = 'READ_ONLY' | 'MUTATING' | 'COMMAND' | 'EXTERNAL';
export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'DENIED' | 'EXPIRED';
export type McpTransport = 'STDIO' | 'SSE';
export type ScheduleType = 'CRON' | 'ONCE';

export interface ItemsResponse<T> {
  items: T[];
  total?: number;
}

export interface ApiError {
  code: string;
  message: string;
  details?: Record<string, unknown>;
  timestamp?: string;
}

export interface SystemHealth {
  status: string;
  version: string;
  javaVersion: string;
  dataDir: string;
  dbStatus: string;
  activeProvider: string | null;
  embeddingEngine?: string;
  uptimeSeconds: number;
}

export interface UsageStat {
  id?: string;
  providerId: string;
  modelId: string;
  day: string;
  promptTokens: number;
  completionTokens: number;
  estimatedCostUsd: number;
}

export interface AuditLogEntry {
  id: string;
  category: string;
  action: string;
  target: string | null;
  outcome: string;
  detailJson: string | null;
  createdAt: string;
}

export interface ProviderView {
  id: string;
  displayName: string;
  providerType: ProviderType;
  authMode: AuthMode;
  baseUrl: string;
  defaultModel: string;
  extraHeaders: Record<string, string>;
  contextWindowOverride: number | null;
  enabled: boolean;
  isDefault: boolean;
  apiKeyMasked: string;
  hasApiKey: boolean;
}

export interface ProviderSaveInput {
  displayName: string;
  providerType: ProviderType;
  authMode: AuthMode;
  baseUrl: string;
  apiKey?: string;
  defaultModel: string;
  extraHeaders?: Record<string, string>;
  contextWindowOverride?: number | null;
  enabled?: boolean;
  isDefault?: boolean;
}

export interface ProviderTestReport {
  ok: boolean;
  latencyMs: number;
  discoveredModels: string[];
  error: string | null;
}

export interface ModelProfile {
  providerId: string;
  modelId: string;
  displayName: string;
  contextWindow: number;
  maxOutputTokens: number;
  supportsTools: boolean;
  supportsReasoning: boolean;
  supportsVision: boolean;
  compactionRatio: number;
  maxToolResultChars: number;
}

export interface Workspace {
  id: string;
  name: string;
  rootPath: string;
  description: string | null;
  approvalPolicy: ApprovalPolicy;
  lastOpenedAt: string;
}

export interface FileTreeNode {
  name: string;
  path: string;
  directory: boolean;
  size: number;
  children?: FileTreeNode[];
}

export interface FileSnapshotItem {
  id: string;
  path: string;
  createdAt: string;
  sizeBytes: number;
}

export interface RagCitation {
  docId: string;
  docName: string;
  chunkIndex: number;
  score: number;
  snippet: string;
}

export interface ToolCallRecord {
  callId: string;
  toolName: string;
  argumentsJson: string;
  success: boolean;
  outputPreview: string;
  durationMs: number;
}

export interface ChatMessage {
  id: string;
  conversationId: string;
  role: MessageRole;
  content: string;
  thinking: string | null;
  toolCalls: ToolCallRecord[];
  citations: RagCitation[];
  promptTokens: number;
  completionTokens: number;
  createdAt: string;
}

export interface Conversation {
  id: string;
  title: string;
  workspaceId: string | null;
  providerId: string;
  modelId: string;
  personaId: string | null;
  ragCollectionIds: string[];
  summaryText: string | null;
  summaryUpToMsgId: string | null;
  estimatedTokens: number;
  compactedCount: number;
  archived: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ConversationDetail extends Conversation {
  messages: ChatMessage[];
  contextWindow: number;
  softThreshold: number;
}

export interface CompactionResult {
  beforeTokens: number;
  afterTokens: number;
  compactedMessages: number;
  summaryText: string;
}

export interface ToolApprovalRequest {
  id: string;
  runId: string;
  conversationId: string;
  callId: string;
  toolName: string;
  riskLevel: ToolRiskLevel;
  summary: string;
  argumentsJson: string;
  status: ApprovalStatus;
  note: string | null;
  createdAt: string;
  resolvedAt: string | null;
}

export interface ToolView {
  name: string;
  description: string;
  category: string;
  riskLevel: ToolRiskLevel;
  enabled: boolean;
  approvalPolicy: ApprovalPolicy | null;
  source: string;
}

export interface McpServerView {
  id: string;
  name: string;
  transport: McpTransport;
  command: string | null;
  args: string[];
  env: Record<string, string>;
  url: string | null;
  enabled: boolean;
  status: string;
  tools: Array<{ name: string; description?: string }>;
}

export interface CliToolConfig {
  id: string;
  name: string;
  description: string | null;
  commandTemplate: string;
  riskLevel: ToolRiskLevel;
  timeoutSeconds: number;
  enabled: boolean;
}

export interface IdentityFiles {
  soulMarkdown: string;
  agentMarkdown: string;
  userMarkdown: string;
  workspaceAgentMarkdown: string | null;
}

export interface Persona {
  id: string;
  name: string;
  tagline: string;
  avatarKey: string;
  soulMarkdown: string;
  agentMarkdown: string;
  temperature: number;
  isDefault: boolean;
  builtIn?: boolean;
}

export interface MemoryItem {
  id: string;
  layer: MemoryLayer;
  content: string;
  importance: number;
  confidence: number;
  tags: string[];
  pinned: boolean;
  sourceConversationId: string | null;
  accessCount: number;
  createdAt: string;
  lastAccessedAt: string;
}

export interface UserProfileTrait {
  id: string;
  category: TraitCategory;
  traitKey: string;
  traitValue: string;
  confidence: number;
  evidenceCount: number;
  userVerified: boolean;
  updatedAt: string;
}

export interface UserProfileResponse {
  traits: UserProfileTrait[];
  grouped: Record<TraitCategory, UserProfileTrait[]>;
  summaryMarkdown: string;
  metrics: {
    totalMemories: number;
    verifiedTraits: number;
    totalConversations: number;
    activeHoursHint?: string;
  };
}

export interface RagCollection {
  id: string;
  name: string;
  description: string | null;
  workspaceId: string | null;
  documentCount?: number;
  chunkCount?: number;
  createdAt: string;
}

export interface RagDocument {
  id: string;
  collectionId: string;
  fileName: string;
  sourcePath: string | null;
  mediaType: string;
  charCount: number;
  chunkCount: number;
  createdAt: string;
}

export interface RagSearchHit {
  chunkId: string;
  docId: string;
  docName: string;
  chunkIndex: number;
  content: string;
  rrfScore: number;
  vectorScore: number;
  lexicalScore: number;
}

export interface ScheduledTask {
  id: string;
  name: string;
  description: string | null;
  scheduleType: ScheduleType;
  cronExpression: string | null;
  runAt: string | null;
  prompt: string;
  providerId: string | null;
  modelId: string | null;
  workspaceId: string | null;
  deliverBriefing: boolean;
  enabled: boolean;
  nextRunAt: string | null;
  lastRunAt: string | null;
  lastStatus: string | null;
}

export interface Briefing {
  id: string;
  taskId: string | null;
  title: string;
  category: string;
  contentMarkdown: string;
  unread: boolean;
  pinned: boolean;
  createdAt: string;
}

export interface Alarm {
  id: string;
  title: string;
  triggerAt: string;
  repeatRule: string | null;
  note: string | null;
  soundKey: string | null;
  status: string;
  createdAt: string;
}

export interface PlanItem {
  id: string;
  planId: string;
  title: string;
  done: boolean;
  dueDate: string | null;
  priority: number;
  sortOrder: number;
}

export interface Plan {
  id: string;
  title: string;
  category: string;
  description: string | null;
  targetDate: string | null;
  progress: number;
  items: PlanItem[];
  createdAt: string;
}

export interface PriceSnapshot {
  id: string;
  watchId: string;
  sourceName: string;
  price: number;
  url: string | null;
  inStock: boolean;
  capturedAt: string;
}

export interface PriceWatch {
  id: string;
  productName: string;
  category: string | null;
  targetPrice: number;
  currency: string;
  notes: string | null;
  lowestPrice?: number | null;
  latestPrice?: number | null;
  snapshots: PriceSnapshot[];
  createdAt: string;
}

export interface EmailConfigView {
  id?: string;
  host: string;
  port: number;
  username: string;
  fromAddress: string;
  useTls: boolean;
  hasPassword: boolean;
  passwordMasked: string;
  enabled: boolean;
}

export interface EmailDraft {
  id: string;
  toAddress: string;
  subject: string;
  bodyMarkdown: string;
  status: string;
  errorMessage: string | null;
  sentAt: string | null;
  createdAt: string;
}

export interface PlanStep {
  index: number;
  title: string;
  status: string;
}

export interface StreamEventPayload {
  event: string;
  data: Record<string, unknown>;
}
