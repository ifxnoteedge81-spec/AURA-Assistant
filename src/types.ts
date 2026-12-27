export type NavSection =
  | 'overview'
  | 'assistant'
  | 'scanner'
  | 'inbox'
  | 'simulator'
  | 'rules'
  | 'outreach'
  | 'agent'
  | 'chrome'
  | 'clients'
  | 'security'
  | 'settings'
  | 'source';

export type AssistantTone =
  | 'witty_flirty'
  | 'warm_polite'
  | 'executive_formal'
  | 'sharp_shut_down';

export type GroupAiMode = 'smart_blend' | 'mention_only' | 'active_chat';

export interface KnownGroupMemberItem {
  jid: string;
  lid?: string;
  phone: string;
  name: string;
  isAdmin: boolean;
}

export interface GroupMemberTargetDirective {
  id: string;
  targetJid: string;
  targetPhone: string;
  targetName: string;
  objective: string;
  enabled: boolean;
}

export interface GroupDirectiveConfig {
  groupPrompt: string;
  targets: GroupMemberTargetDirective[];
}

export interface KnownGroupItem {
  jid: string;
  name: string;
  participantCount: number;
  antilinkEnabled: boolean;
  groupAiEnabled: boolean;
  takeoverRemainingMs?: number;
  members?: KnownGroupMemberItem[];
}

export interface StoryWhitelistContact {
  id: string;
  name: string;
  phone: string;
  jid?: string;
  customPrompt?: string;
  enabled: boolean;
}

export interface KnownContactItem {
  jid: string;
  lid?: string;
  phone: string;
  name: string;
  saved?: boolean;
}

export interface DirectCommandLogItem {
  id: string;
  timestamp: string;
  actionType: 'dm_knock' | 'group_mention';
  targetLabel: string;
  targetJid: string;
  mentionedJids: string[];
  instruction: string;
  messageSent: string;
  deliveredLive: boolean;
  usedAi: boolean;
  providerUsed: string;
}

export type ContactPolicyMode = 'normal' | 'long_engage' | 'hold_wait' | 'mute_ai';

export interface ContactPolicyEntry {
  id: string;
  name: string;
  phone: string;
  jid?: string;
  mode: ContactPolicyMode;
  note?: string;
  updatedAt: string;
}

export interface SelfChatTurnItem {
  id: string;
  role: 'owner' | 'assistant';
  text: string;
  mediaKind?: string;
  actionSummary?: string;
  timestamp: string;
}

export interface BotConfig {
  autoreply: boolean;
  aiAssistantEnabled: boolean;
  autoreplyMessage: string;
  firstGreetingTemplate: string;
  ownerName: string;
  ownerProfession: string;
  ownerLocation: string;
  ownerBio: string;
  ownerBoundaries: string;
  strictLogicRules?: string;
  assistantTone: AssistantTone;
  cooldownMs: number;
  dmCooldownAuto?: boolean;
  takeoverPauseMs: number;
  humanTypingEnabled: boolean;
  dailyReplyLimit: number;
  antilinkGroups: Record<string, boolean>;
  groupAiEnabled?: boolean;
  groupAiMode?: GroupAiMode;
  groupReactionEnabled?: boolean;
  groupCooldownMs?: number;
  groupCooldownAuto?: boolean;
  groupAiGroups?: Record<string, boolean>;
  groupDirectives?: Record<string, GroupDirectiveConfig>;
  mediaIntelligenceEnabled?: boolean;
  mediaZeroTokenReplyMode?: boolean;
  storyAutoReadEnabled?: boolean;
  storyAutoReactEnabled?: boolean;
  storyAutoReplyEnabled?: boolean;
  storyCooldownMs?: number;
  storyWhitelistMode?: 'all' | 'selected_only';
  storyAllowedContacts?: StoryWhitelistContact[];
  selfChatCopilotEnabled?: boolean;
  selfChatZeroTokenOnly?: boolean;
  agentModeEnabled?: boolean;
  agentMaxSteps?: number;
  agentRequireApproval?: boolean;
  dailyBriefingEnabled?: boolean;
  contactPolicies?: ContactPolicyEntry[];
  fastReplyMode?: boolean;
  telegramInlineInstantMode?: boolean;
  telegramAntilinkDefault?: boolean;
  selfPingEnabled?: boolean;
  selfPingIntervalMs?: number;
  selfPingCustomUrl?: string;
  replyDelayMs?: number;
  dmReactionEnabled?: boolean;
  humanAutoPacingEnabled?: boolean;
  burstDebounceEnabled?: boolean;
  styleLearningEnabled?: boolean;
  smartEscalationEnabled?: boolean;
  conditionalVisionEnabled?: boolean;
  cognitiveReflectionEnabled?: boolean;
  botGuardEnabled?: boolean;
  botModerationReplyEnabled?: boolean;
  botStaticFallbackEnabled?: boolean;
  callAutoReplyEnabled?: boolean;
  microBurstReplyEnabled?: boolean;
  microBurstSpreadSec?: number;
  microBurstRandomizeDelays?: boolean;
  configUpdatedAt?: string;
}

export interface SelfPingHistoryItem {
  at: string;
  ok: boolean;
  status: number | null;
  latencyMs: number;
  targetUrl: string;
  error?: string;
}

export interface SelfPingStatusSnapshot {
  enabled: boolean;
  envDisabled: boolean;
  running: boolean;
  intervalMs: number;
  targetUrl: string;
  targetSource:
    | 'dashboard_custom'
    | 'env_self_ping_url'
    | 'env_render_external_url'
    | 'env_space_host'
    | 'env_app_url'
    | 'learned_public_host'
    | 'loopback_fallback';
  isExternalTarget: boolean;
  learnedPublicBaseUrl: string;
  customUrl: string;
  totalPings: number;
  successCount: number;
  failCount: number;
  consecutiveFailures: number;
  lastPingAt: string | null;
  lastPingOk: boolean | null;
  lastHttpStatus: number | null;
  lastLatencyMs: number | null;
  lastError: string | null;
  recentHistory: SelfPingHistoryItem[];
}

export interface MediaStoryFeedItem {
  id: string;
  timestamp: string;
  source: 'story' | 'dm' | 'group' | 'simulator';
  senderName: string;
  senderJid: string;
  kind: 'photo' | 'video' | 'gif' | 'sticker' | 'story_text' | 'audio' | 'reaction' | 'text';
  sentiment:
    | 'praise_portrait'
    | 'good_positive'
    | 'bad_critique'
    | 'funny_laugh'
    | 'logical_debate'
    | 'affection_like'
    | 'greeting_casual';
  banglaSceneLabel: string;
  compactContextLine: string;
  reactionSent: string;
  replySent: string;
  tokensUsedForRead: 0;
  replyMode: 'zero_token' | 'hybrid_text_ai' | 'read_only';
}

export interface ZeroTokenMediaStats {
  totalReadsToday: number;
  photoReads: number;
  videoReads: number;
  stickerReads: number;
  storyReads: number;
  reactionReads: number;
  zeroTokenRepliesToday: number;
  tokensSpentReadingMedia: 0;
}

export interface DictionaryEntry {
  id: string;
  term: string;
  meaning: string;
  district: string;
  language: 'bn_dialect' | 'bn_en' | 'en_slang';
  replyStyleHint?: string;
}

export interface ChatTurn {
  role: 'user' | 'assistant';
  text: string;
  timestamp: string;
}

export interface ChatMemoryRecord {
  chatId: string;
  contactJid: string;
  contactName: string;
  detectedDistrict: string;
  lastSummary: string;
  turns: ChatTurn[];
  archiveCount?: number;
  updatedAt: string;
}

export interface InboxNoteRecord {
  id: string;
  contactJid: string;
  contactName: string;
  summary: string;
  urgency: 'normal' | 'important';
  resolved: boolean;
  createdAt: string;
}

export interface BotLogEntry {
  id: string;
  timestamp: string;
  category: 'system' | 'pairing' | 'gemini' | 'antilink' | 'autoreply' | 'simulator' | 'cloud';
  actor: string;
  summary: string;
  outcome: 'success' | 'blocked' | 'info' | 'error';
}

export interface DailyReplyStats {
  date: string;
  count: number;
  limit: number;
}

export interface ActiveTakeoverItem {
  jid: string;
  phone: string;
  remainingMs: number;
  resumeAt: string;
}

export interface TokenCategoryStats {
  calls: number;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  avgTokensPerMsg: number;
}

export interface TokenKeySlotTelemetry {
  slot: number;
  requestsToday: number;
  tokensToday: number;
  primaryCooldownSec: number;
  liteCooldownSec: number;
  dailyExhausted: boolean;
  lastError: string | null;
  status: 'ready' | 'cooldown' | 'daily_exhausted';
}

export interface TokenTelemetrySnapshot {
  date: string;
  todayTotalTokens: number;
  todayPromptTokens: number;
  todayCompletionTokens: number;
  todayTotalCalls: number;
  lifetimeTotalTokens: number;
  lifetimeTotalCalls: number;
  zeroTokenMedia?: ZeroTokenMediaStats;
  byCategory: {
    group: TokenCategoryStats;
    dm: TokenCategoryStats;
    command: TokenCategoryStats;
    summary: TokenCategoryStats;
  };
  avgTokensPerGroupMsg: number | null;
  avgTokensPerDmMsg: number | null;
  avgTokensOverall: number | null;
  whatsappSafeCap: {
    usedToday: number;
    limit: number;
    remaining: number;
  };
  geminiPool: {
    configuredKeysCount: number;
    readyKeysCount: number;
    exhaustedKeysCount: number;
    estimatedRpdPerKey: number;
    totalRpdCapacity: number;
    usedRpdToday: number;
    remainingRpdToday: number;
    estimatedTpdCapacity: number;
    remainingTokensToday: number;
    estimatedGroupMsgsLeft: number;
    estimatedDmMsgsLeft: number;
    slots: TokenKeySlotTelemetry[];
  };
  openRouter: {
    configuredKeysCount: number;
    discoveredFreeModelsCount: number;
    activeFreeModel: string;
    requestsToday: number;
    tokensToday: number;
    keyMeta: {
      checkedAt: string | null;
      limitRemaining: number | null;
      usageDaily: number | null;
      isFreeTier: boolean | null;
    };
  };
  groq?: {
    configuredKeysCount: number;
    discoveredModelsCount: number;
    activeModel: string;
    requestsToday: number;
    tokensToday: number;
  };
  huggingFace?: {
    configuredKeysCount: number;
    discoveredModelsCount: number;
    activeModel: string;
    requestsToday: number;
    tokensToday: number;
  };
  lastCall: {
    at: string;
    provider: 'gemini' | 'openrouter' | 'groq' | 'huggingface';
    model: string;
    category: 'group' | 'dm' | 'command' | 'summary';
    totalTokens: number;
    keySlot?: number;
  } | null;
}

export interface OpenSourcePoolStatsSnapshot {
  providerId: 'groq' | 'huggingface';
  displayName: string;
  configuredKeysCount: number;
  discoveredModelsCount: number;
  activeModel: string;
  modelsSample: string[];
  lastModelsSyncAt: string | null;
  lastCallAt: string | null;
  lastError: string | null;
}

export interface ProviderHealthCheckResult {
  ok: boolean;
  providerId: 'gemini' | 'groq' | 'openrouter' | 'huggingface';
  displayName: string;
  configuredKeysCount: number;
  discoveredModelsCount?: number;
  activeKeySlot?: number;
  testedModel: string;
  latencyMs: number;
  error?: string;
}

export interface AiProvidersTestResponse {
  testedAt: string;
  gemini: ProviderHealthCheckResult;
  groq: ProviderHealthCheckResult;
  openRouter: ProviderHealthCheckResult;
  huggingFace: ProviderHealthCheckResult;
}

export interface BotStatusResponse {
  status: 'disconnected' | 'connecting' | 'awaiting_pairing' | 'connected';
  connectedUser: string | null;
  pairingCode: string | null;
  pairingPhone: string | null;
  sessionExists: boolean;
  lastError: string | null;
  geminiConfigured: boolean;
  groqConfigured?: boolean;
  groqStats?: OpenSourcePoolStatsSnapshot;
  openRouterConfigured?: boolean;
  openRouterStats?: {
    configuredKeysCount: number;
    primaryModel: string;
    lastSummaryAt: string | null;
    lastFallbackAt: string | null;
    lastError: string | null;
    dynamicPool?: {
      discoveredFreeModelsCount: number;
      activeFreeModel: string;
      lastModelsSyncAt: string | null;
      lastModelRotationReason: string | null;
      freeModelsSample: string[];
    };
  };
  huggingFaceConfigured?: boolean;
  huggingFaceStats?: OpenSourcePoolStatsSnapshot;
  tokenTelemetry?: TokenTelemetrySnapshot;
  postgres?: {
    configured: boolean;
    connected: boolean;
    mode: string;
    lastError?: string | null;
  };
  firestoreAdminMode?: string;
  config: BotConfig;
  logs: BotLogEntry[];
  dictionaryCount?: number;
  memoryCount?: number;
  unreadNotesCount?: number;
  dailyReplyStats?: DailyReplyStats;
  activeTakeoversCount?: number;
  antiBanGuards?: AntiBanGuardsSnapshot;
  adaptiveLearning?: AdaptiveLearningSummary;
  cognitiveMemory?: CognitiveMemorySummary;
}

export interface AntiBanGuardsSnapshot {
  delayedBlueTickEnabled: boolean;
  gaussianJitterEnabled: boolean;
  pendingReadReceipts: number;
  rateLimiter: {
    globalCount60s: number;
    globalMax60s: number;
    perChatMax10s: number;
    activeChatsTracked: number;
    blockedCount: number;
  };
  similarityGuard: {
    trackedRecentOutbound: number;
    variationsApplied: number;
  };
  whisperVoice: {
    available: boolean;
    model: string;
    transcriptionsCount: number;
    lastLatencyMs: number;
  };
  deafSessionHealth: {
    socketConnectedAtMs: number;
    lastInboundEventAtMs: number;
    inboundEventsCount: number;
  };
}

export interface AdaptiveLearningSummary {
  styleLearningEnabled: boolean;
  smartEscalationEnabled: boolean;
  observedOwnerMessages: number;
  learnedContactsCount: number;
  correctionsCount: number;
  avgConfidence: number;
  overrideRatePct: number;
  duplicateActionsBlocked: number;
  escalationsTriggered: number;
}

export interface CognitiveMemorySummary {
  cognitiveReflectionEnabled: boolean;
  trackedContactsCount: number;
  totalEpisodes: number;
  openEpisodes: number;
  activeFacts: number;
  supersededFacts: number;
  reflectionRunsCount: number;
  lastReflectionAt: string | null;
  synonymClustersCount: number;
  conditionalVision?: {
    enabled: boolean;
    maxBytes: number;
    analysesCount: number;
    lastLatencyMs: number;
  };
}

export interface EpisodicEventItem {
  id: string;
  chatId: string;
  contactJid: string;
  contactName: string;
  category:
    | 'money_loan'
    | 'promise_commitment'
    | 'meeting_schedule'
    | 'complaint_issue'
    | 'personal_milestone'
    | 'general_event';
  summary: string;
  amountHint?: string;
  status: 'open' | 'resolved' | 'superseded';
  importance: number;
  occurredAt: string;
  updatedAt: string;
}

export interface SemanticFactItem {
  id: string;
  chatId: string;
  contactJid: string;
  factKey: string;
  factValue: string;
  confidence: number;
  validFrom: string;
  invalidatedAt: string | null;
  supersededById?: string;
  source: 'deterministic_reflection' | 'ai_reflection' | 'owner_explicit';
}

export interface CognitiveContactSnapshot {
  chatId: string;
  contactJid: string;
  contactName: string;
  activeFacts: SemanticFactItem[];
  supersededFactsCount: number;
  openEpisodesCount: number;
  episodes: EpisodicEventItem[];
}

export interface CognitiveStatusResponse extends CognitiveMemorySummary {
  ok: boolean;
  conditionalVisionEnabled: boolean;
  visionAnalysesCount: number;
  visionLastLatencyMs: number;
  contacts: CognitiveContactSnapshot[];
  openEpisodesList: EpisodicEventItem[];
}

export interface CorrectionRuleItem {
  id: string;
  scope: 'global' | 'contact';
  chatId?: string;
  contactLabel?: string;
  source: 'owner_takeover_diff' | 'self_chat_explicit';
  badExample: string;
  preferredStyle: string;
  createdAt: string;
  hitCount: number;
}

export interface DecisionAuditItem {
  id: string;
  timestamp: string;
  channel: 'dm' | 'group' | 'story' | 'self' | 'schedule' | 'action';
  chatHash: string;
  label: string;
  providerUsed: string;
  latencyMs: number;
  stateBefore: string;
  stateAfter: string;
  priorityTier: 'critical' | 'high' | 'normal' | 'low';
  slaScore: number;
  confidenceScore: number;
  escalationAction: 'send_normally' | 'send_safe_holding' | 'escalate_to_self_chat';
  pronounApplied: 'tui' | 'tumi' | 'apni' | 'mixed' | 'unknown';
  styleHintsCount: number;
  correctionsAppliedCount: number;
  decisionReason: string;
  outcome: 'sent' | 'holding' | 'escalated' | 'dedup_blocked' | 'silent' | 'failed';
}

export interface LearningStatusResponse {
  ok: boolean;
  styleLearningEnabled: boolean;
  smartEscalationEnabled: boolean;
  globalVoice: {
    observedMessages: number;
    avgWordsPerReply: number;
    topEmojis: string[];
    promotedPhrases: string[];
    languageMix: {
      bangla: number;
      banglish: number;
      english: number;
    };
    lastObservedAt: string | null;
  };
  learnedContactsCount: number;
  correctionsCount: number;
  activeStatesCount: number;
  auditLogsCount: number;
  metrics: {
    totalDecisions: number;
    autoRepliesSent: number;
    holdingRepliesSent: number;
    escalationsTriggered: number;
    ownerTakeoverCorrections: number;
    explicitCorrectionsLearned: number;
    duplicateActionsBlocked: number;
    idempotencyHits: number;
    avgConfidence: number;
    avgLatencyMs: number;
    overrideRatePct: number;
  };
  recentCorrections: CorrectionRuleItem[];
  recentAudits: DecisionAuditItem[];
}

export interface SourceFileItem {
  name: string;
  content: string;
}

export type ClientConnectionStatus =
  | 'disconnected'
  | 'connecting'
  | 'awaiting_pairing'
  | 'connected'
  | 'suspended';

export interface ClientGroupRule {
  groupJid: string;
  groupName: string;
  enabled: boolean;
  deleteLinks: boolean;
  deleteStickers: boolean;
  deleteMedia: boolean;
  warnEnabled: boolean;
  maxWarnings: number;
  kickOnLimit: boolean;
  warningTemplate: string;
  kickTemplate: string;
  userWarnings: Record<string, number>;
}

export interface ClientKeywordReply {
  id: string;
  keyword: string;
  reply: string;
  enabled: boolean;
}

export interface ClientBotStats {
  deletedCount: number;
  warnedCount: number;
  kickedCount: number;
  savedRepliesSent: number;
  lastActivityAt: string | null;
}

export interface ClientBotLogEntry {
  id: string;
  timestamp: string;
  category: 'pairing' | 'moderation' | 'savedreply' | 'command' | 'system';
  actor: string;
  summary: string;
  outcome: 'success' | 'blocked' | 'info' | 'error';
}

export interface ClientKnownGroup {
  jid: string;
  name: string;
  participantCount: number;
  botIsAdmin: boolean;
}

export interface ClientBotItem {
  botId: string;
  ownerId: string;
  clientName: string;
  phoneNumber: string;
  active: boolean;
  clientAccessKey: string;
  ownerLocked?: boolean;
  hasOwnerPin?: boolean;
  deviceMemoryOnly?: boolean;
  moderateAllGroups: boolean;
  defaultModeration: Omit<ClientGroupRule, 'groupJid' | 'groupName' | 'userWarnings'>;
  groupRules: Record<string, ClientGroupRule>;
  savedReplyEnabled: boolean;
  savedReplyMessage: string;
  savedReplyCooldownMs: number;
  keywordReplies: ClientKeywordReply[];
  stats: ClientBotStats;
  createdAt: string;
  updatedAt: string;
  status: ClientConnectionStatus;
  connectedUser: string | null;
  pairingCode: string | null;
  pairingPhone: string | null;
  sessionExists: boolean;
  lastError: string | null;
  logs: ClientBotLogEntry[];
  knownGroups: ClientKnownGroup[];
}

export const BENGALI_AUTOREPLY_EXACT =
  'ওয়ালাইকুমুস সালাম! আমি ওনার অ্যাসিস্ট্যান্ট বলছিলাম। স্যার তো এই মুহূর্তে ব্যস্ত আছেন বা স্যার এই মুহূর্তে অফলাইনে আছেন বা স্যার এই মুহূর্তে নেই। স্যার আসলে আপনাকে নক করবেন।';

export type OutreachEmailProvider = 'gmail_oauth' | 'smtp_profile' | 'resend_http' | 'brevo_http' | 'custom_http';

export interface PublicEmailSenderProfile {
  id: string;
  email: string;
  label: string;
  type: 'smtp_gmail' | 'smtp_custom';
  host: string;
  port: number;
  active: boolean;
  hasSecret: boolean;
  maskedSecret: string;
  createdAt: string;
}

export interface OutreachSafetyPolicy {
  dailyEmailLimit: number;
  dailyWhatsappLimit: number;
  whatsappMinDelayMs: number;
  whatsappMaxDelayMs: number;
  emailDelayMs: number;
  preferredEmailProvider: OutreachEmailProvider;
  zeroTokenDraftDefault: boolean;
  defaultLanguage: 'bn' | 'en';
  defaultOfferPitch: string;
  crawlContactSubpages: boolean;
  maxSitesPerSearch: number;
}

export interface OutreachLeadItem {
  id: string;
  name: string;
  sourceUrl: string;
  domain: string;
  topic: string;
  emails: string[];
  phones: string[];
  whatsappVerifiedPhones: string[];
  whatsappCheckedAt: string | null;
  snippet: string;
  emailSentCount: number;
  lastEmailSentAt: string | null;
  whatsappSentCount: number;
  lastWhatsappSentAt: string | null;
  createdAt: string;
}

export interface WebResearchHistoryItem {
  id: string;
  query: string;
  providerUsed: 'tavily' | 'serper' | 'duckduckgo' | 'gemini_search' | 'direct_url';
  tokensSpent: number;
  summary: string;
  urls: { title: string; url: string; snippet: string }[];
  emailsFound: number;
  phonesFound: number;
  createdAt: string;
}

export interface OutreachDispatchLogItem {
  id: string;
  timestamp: string;
  channel: 'email' | 'whatsapp';
  provider: string;
  recipient: string;
  leadName: string;
  subject?: string;
  messagePreview: string;
  status: 'sent' | 'failed' | 'skipped';
  error?: string;
  tokensSpent: number;
}

export interface OutreachStateResponse {
  memoryRssMb: number;
  policy: OutreachSafetyPolicy;
  stats: {
    date: string;
    emailsSentToday: number;
    whatsappSentToday: number;
    totalLeads: number;
    whatsappVerifiedCount: number;
  };
  capabilities: {
    tavilyConfigured: boolean;
    serperConfigured: boolean;
    geminiSearchConfigured: boolean;
    openRouterConfigured: boolean;
    smtpProfileConfigured?: boolean;
    resendConfigured: boolean;
    brevoConfigured: boolean;
    customEmailWebhookConfigured: boolean;
    whatsappConnected: boolean;
  };
  emailSenders?: PublicEmailSenderProfile[];
  whatsappQueue: {
    active: boolean;
    total: number;
    processed: number;
    sent: number;
    failed: number;
    currentRecipient: string | null;
    nextSendAt: string | null;
  };
  leads: OutreachLeadItem[];
  researchHistory: WebResearchHistoryItem[];
  dispatchLogs: OutreachDispatchLogItem[];
}

export interface AgentExecutionStep {
  stepNumber: number;
  toolName: string;
  argsPreview: string;
  outcome: 'ok' | 'error';
  resultSummary: string;
  timestamp: string;
}

export interface AgentRunRecord {
  id: string;
  source: 'self_chat' | 'dashboard' | 'schedule';
  goal: string;
  status: 'running' | 'completed' | 'failed';
  providerUsed: 'gemini' | 'openrouter' | 'hybrid' | 'zero_token';
  modelUsed: string;
  tokensUsed: number;
  steps: AgentExecutionStep[];
  finalReport: string;
  error?: string;
  startedAt: string;
  completedAt?: string;
}

export interface AgentScheduleItem {
  id: string;
  title: string;
  goal: string;
  intervalMinutes: number;
  enabled: boolean;
  notifySelfChat: boolean;
  lastRunAt: string | null;
  nextRunAt: string;
  lastSummary: string | null;
  createdAt: string;
}

export interface WatchdogHealEvent {
  timestamp: string;
  trigger: string;
  actionsTaken: string[];
  rssBeforeMb: number;
  rssAfterMb: number;
  botStatus: string;
  ok: boolean;
}

export interface WatchdogStatusSnapshot {
  enabled: boolean;
  intervalMs: number;
  cycleCount: number;
  totalHealsApplied: number;
  processErrorsIntercepted: number;
  lastErrorIntercepted: string | null;
  recentEvents: WatchdogHealEvent[];
}

export interface FirestoreAdminDiagnostics {
  configuredProjectId: string;
  configuredDatabaseId: string;
  serviceAccountProjectId: string | null;
  projectMatch: boolean | null;
  mode: string;
  hasServiceAccountEnv: boolean;
  initError: string | null;
}

export interface MobileOffloadWorkerInfo {
  workerId: string;
  deviceLabel: string;
  deviceMemoryGb: number | null;
  networkType: string;
  lastHeartbeatAt: number;
  jobsCompleted: number;
}

export interface MobileOffloadStatusSnapshot {
  activeWorkers: MobileOffloadWorkerInfo[];
  queuedCount: number;
  claimedCount: number;
  completedCount: number;
  recentJobs: Array<{
    id: string;
    type: string;
    status: string;
    createdAt: string;
    completedAt?: string;
    error?: string;
  }>;
}

export interface TelegramBotStatusSnapshot {
  configured: boolean;
  botUsername: string | null;
  botName: string | null;
  ownerIdsCount: number;
  webhookUrl: string | null;
  pendingUpdates: number;
  lastWebhookError: string | null;
  lastSetupAt: string | null;
  trackedChatsCount: number;
  imageGenerationReady: boolean;
}

export interface SystemEnvStatusResponse {
  runtime: {
    platform: string;
    isTermux: boolean;
    isVercel?: boolean;
    isNetlify?: boolean;
    isRender?: boolean;
    nodeVersion: string;
    port: number;
    nodeEnv: string;
    memoryMb: number;
    uptimeSec: number;
    selfPingEnabled: boolean;
    selfPingIntervalMs?: number;
    selfPingTargetUrl?: string;
    selfPingIsExternal?: boolean;
    ownerEmail: string;
    telegramBotConfigured?: boolean;
  };
  geminiKeysCount: number;
  openRouterKeysCount: number;
  groqKeysCount?: number;
  huggingFaceKeysCount?: number;
  firestore: FirestoreAdminDiagnostics;
  envItems: Array<{
    key: string;
    category: string;
    configured: boolean;
    detail: string;
  }>;
}

export interface ChromeStepRecord {
  stepNumber: number;
  action: string;
  targetDescription: string;
  reasonBn: string;
  outcome: 'ok' | 'paused' | 'error';
  urlAfter: string;
  timestamp: string;
}

export interface ChromeTaskRecord {
  id: string;
  source: 'dashboard' | 'telegram' | 'agent';
  goal: string;
  startUrl?: string;
  status: 'running' | 'waiting_human_input' | 'completed' | 'failed' | 'stopped';
  pauseReasonBn?: string;
  pauseKind?: 'otp' | 'captcha' | '2fa' | 'manual_confirm';
  currentUrl: string;
  currentTitle: string;
  backendUsed: 'remote_cdp' | 'local_chrome' | 'companion_bridge' | 'unconfigured';
  steps: ChromeStepRecord[];
  finalSummary: string;
  startedAt: string;
  updatedAt: string;
  completedAt?: string;
}

export interface ChromeSavedAccount {
  id: string;
  label: string;
  domain: string;
  loginUrl: string;
  username: string;
  hasPassword: boolean;
  passwordPreview: string;
  totpHint?: string;
  notes?: string;
  autoUseInTasks: boolean;
  updatedAt: string;
}

export interface ChromeSignupIdentity {
  fullName: string;
  defaultEmail: string;
  defaultPhone: string;
  usernamePrefix: string;
  country: string;
  dateOfBirth: string;
  hasDefaultPassword: boolean;
}

export interface ChromeStatusSnapshot {
  backendMode: 'remote_cdp' | 'local_chrome' | 'companion_bridge' | 'unconfigured';
  remoteCdpConfigured: boolean;
  remoteCdpMasked: string;
  localChromePath: string | null;
  companionOnline: boolean;
  companionWorker: {
    workerId: string;
    deviceLabel: string;
    lastHeartbeatAt: number;
    currentUrl: string;
    currentTitle: string;
  } | null;
  headless: boolean;
  isServerless: boolean;
  currentUrl: string;
  currentTitle: string;
  screenshotDataUrl: string;
  lastScreenshotAt: string;
  elementsCount: number;
  tasks: ChromeTaskRecord[];
  activeTask: ChromeTaskRecord | null;
  accounts: ChromeSavedAccount[];
  identity: ChromeSignupIdentity;
}

export type ScannedChatBoxKind = 'private' | 'group' | 'self';
export type ScannedMediaKind =
  | 'text'
  | 'photo'
  | 'video'
  | 'voice'
  | 'sticker'
  | 'document'
  | 'link'
  | 'reaction';

export interface ScannedChatSummaryItem {
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  kind: ScannedChatBoxKind;
  totalMessages: number;
  ownerMessages: number;
  otherMessages: number;
  assistantMessages: number;
  uniqueSpeakersCount: number;
  topSpeakers: Array<{ name: string; count: number }>;
  mediaCounts: Record<ScannedMediaKind, number>;
  lastMessagePreview: string;
  lastMessageSpeaker: string;
  firstMessageAt: string | null;
  lastMessageAt: string | null;
  canPullDeeper: boolean;
  hasArchive: boolean;
  lastSummary: string;
  detectedDistrict: string;
}

export interface ScannedChatsListResponse {
  ok: boolean;
  connected: boolean;
  anchorsCount: number;
  totals: {
    totalChats: number;
    privateChats: number;
    groupChats: number;
    selfChats: number;
    totalMessages: number;
  };
  chats: ScannedChatSummaryItem[];
}

export interface ScannedMessageItem {
  id: string;
  role: 'owner' | 'assistant' | 'other' | 'member';
  speaker: string;
  rawText: string;
  text: string;
  timestamp: string;
  timestampMs: number;
  dhakaTime: string;
  mediaKind: ScannedMediaKind;
  hasLink: boolean;
  links: string[];
  source: 'memory' | 'archive' | 'postgres' | 'firestore' | 'realtime' | 'self_chat';
}

export interface ScannedSpeakerStat {
  name: string;
  role: 'owner' | 'assistant' | 'other' | 'member';
  count: number;
  percentage: number;
  wordCount: number;
  firstSeen: string;
  lastSeen: string;
}

export interface ScannedPairwiseSummary {
  speakerA: string;
  speakerB: string;
  speakerACount: number;
  speakerBCount: number;
  totalMatched: number;
  backAndForthTurns: number;
}

export interface ScannedChatReportResponse {
  ok: boolean;
  connected: boolean;
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  kind: ScannedChatBoxKind;
  totalMessagesRaw: number;
  totalMessagesFiltered: number;
  ownerMessages: number;
  otherMessages: number;
  assistantMessages: number;
  mediaCounts: Record<ScannedMediaKind, number>;
  firstMessageAt: string | null;
  lastMessageAt: string | null;
  activeDaysCount: number;
  peakHourDhaka: string | null;
  bySpeaker: ScannedSpeakerStat[];
  allSpeakers: string[];
  dailyActivity: Array<{ date: string; count: number }>;
  extractedLinks: string[];
  extractedPhones: string[];
  extractedAmounts: string[];
  topKeywords: Array<{ word: string; count: number }>;
  sourcesUsed: string[];
  canPullDeeper: boolean;
  lastSummary: string;
  detectedDistrict: string;
  pairwise: ScannedPairwiseSummary | null;
  messages: ScannedMessageItem[];
  truncated: boolean;
  cognitiveFacts: Array<{
    id: string;
    factKey: string;
    factValue: string;
    confidence: number;
    validFrom: string;
  }>;
  cognitiveEpisodes: Array<{
    id: string;
    category: string;
    summary: string;
    amountHint?: string;
    status: string;
    occurredAt: string;
  }>;
}

export interface GlobalScanSearchHit {
  chatId: string;
  chatName: string;
  kind: ScannedChatBoxKind;
  speaker: string;
  role: 'owner' | 'assistant' | 'other' | 'member';
  text: string;
  timestamp: string;
  dhakaTime: string;
  mediaKind: ScannedMediaKind;
}

export type ChatMissionArchetype =
  | 'business_deal'
  | 'client_handling'
  | 'channel_growth'
  | 'girlfriend_care'
  | 'impress_romance'
  | 'custom_goal';

export type ChatMissionScope = 'dm' | 'group_funnel';

export type ChatMissionStatus =
  | 'active'
  | 'paused'
  | 'completed'
  | 'stopped_by_target';

export type MissionLanguageStyle =
  | 'english_banglish_mix'
  | 'banglish_bangla_mix'
  | 'adaptive_mirror';

export interface GroupResponderState {
  senderJid: string;
  senderPhone: string;
  senderName: string;
  replyCount: number;
  warmthScore: number;
  isWarmLead: boolean;
  lastMessage: string;
  lastRepliedAt: string;
  dmFollowupStatus: 'none' | 'pending_approval' | 'sent' | 'converted' | 'declined';
}

export interface MissionHistoryScanSummary {
  scannedTurnsCount: number;
  scannedSources: string[];
  lastTopicSummary: string;
  detectedPronoun: 'tui' | 'tumi' | 'apni' | 'unknown';
  ownerSampleLines: string[];
  scannedAt: string;
}

export interface ChatMissionRecord {
  id: string;
  scope: ChatMissionScope;
  archetype: ChatMissionArchetype;
  targetJid: string;
  targetPhone: string;
  targetName: string;
  goal: string;
  channelUrl: string;
  languageStyle: MissionLanguageStyle;
  microBurstEnabled: boolean;
  autoDmWarmResponders: boolean;
  status: ChatMissionStatus;
  knockSentCount: number;
  targetRepliesCount: number;
  botTurnsCount: number;
  lastKnockText: string;
  lastTargetMessage: string;
  lastBotReplyText: string;
  outcomeNote: string;
  historyScan: MissionHistoryScanSummary | null;
  warmResponders: Record<string, GroupResponderState>;
  createdAt: string;
  updatedAt: string;
}


