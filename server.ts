import 'dotenv/config';
import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import pino from 'pino';
import { ThinkingLevel } from '@google/genai';
import makeWASocket, {
  Browsers,
  DisconnectReason,
  decryptPollVote,
  downloadMediaMessage,
  fetchLatestBaileysVersion,
  isJidGroup,
  jidNormalizedUser,
  makeCacheableSignalKeyStore,
  useMultiFileAuthState,
} from '@whiskeysockets/baileys';
import type { Contact, GroupMetadata, GroupParticipant, proto, WAMessage, WASocket } from '@whiskeysockets/baileys';
import {
  DEFAULT_FIRST_GREETING,
  DEFAULT_OWNER_BIO,
  DEFAULT_OWNER_BOUNDARIES,
  DEFAULT_STRICT_LOGIC_RULES,
  STARTER_REGIONAL_DICTIONARY,
  findMatchingGroupTarget,
  findRelevantDictionaryEntries,
  generateDirectCommandText,
  generateExecutiveAssistantReply,
  generateGroupCloneAction,
  generateZeroTokenHoldReply,
  parseUploadedDictionary,
  sanitizeId,
  type AssistantTone,
  type ChatMemoryRecord,
  type ChatTurn,
  type ContactPolicyEntry,
  type ContactPolicyMode,
  type DictionaryEntry,
  type GroupAiMode,
  type GroupCloneResult,
  type GroupDirectiveConfig,
  type GroupMemberTargetDirective,
  type InboxNoteRecord,
  type StoryWhitelistContact,
} from './server/assistantEngine.ts';
import {
  redactSecretsInText,
  runZeroTokenSelfChatCopilot,
  type GroupModActionType,
  type SelfChatPendingDraft,
  type SelfChatTurnItem,
} from './server/selfChatCopilot.ts';
import {
  WhatsappRealtimeHub,
  containsBadWord,
  formatDhakaDateTime,
  parseBanglaDurationMs,
  parseDhakaScheduleTimestamp,
  pickSmartMessageReaction,
} from './server/whatsappRealtimeHub.ts';
import {
  registerWebOutreachRoutes,
  type WebOutreachController,
} from './server/webResearchOutreach.ts';
import { GeminiKeyPool } from './server/geminiKeyPool.ts';
import { OpenRouterReader } from './server/openRouterReader.ts';
import {
  createGroqAutoPool,
  createHuggingFaceAutoPool,
} from './server/openSourceAutoPool.ts';
import {
  GlobalOutboundRateLimiter,
  HumanBurstDebouncer,
  OutboundSimilarityGuard,
  computeAdaptiveReplyDelayMs,
  computeHumanReadReceiptDelayMs,
  computeSmartConversationPacing,
} from './server/humanPacing.ts';
import { TokenTelemetryTracker } from './server/tokenTelemetry.ts';
import { buildZeroTokenMemorySummary } from './server/localMemorySummarizer.ts';
import {
  CONDITIONAL_VISION_MAX_BYTES,
  analyzeImageWithGeminiVision,
  analyzeSimulatedMediaZeroToken,
  generateZeroTokenMediaReply,
  readMediaMessageZeroToken,
  shouldTriggerConditionalVision,
  unwrapBaileysMessageContent,
  type MediaInsight,
  type SimulatedMediaInput,
} from './server/mediaReader.ts';
import {
  appendArchiveTurn,
  clearArchiveTurns,
  getAllArchivedChatIds,
  getArchiveCount,
  getArchiveTurns,
  recallRelevantOlderTurns,
  syncArchiveTurns,
} from './server/memoryArchive.ts';
import {
  adminDeleteDocument,
  adminLoadCollection,
  adminLoadDocument,
  adminLoadSubCollection,
  adminSaveDocument,
  adminSaveSubDocument,
  getAdminFirestore,
  getFirestoreAdminDiagnostics,
} from './server/firestoreAdmin.ts';
import {
  AutonomousAgentEngine,
  registerAutonomousAgentRoutes,
} from './server/autonomousAgent.ts';
import {
  MobileOffloadQueueManager,
  registerMobileOffloadRoutes,
} from './server/mobileOffloadQueue.ts';
import {
  SelfHealingWatchdog,
  repairCorruptJsonFiles,
} from './server/selfHealingWatchdog.ts';
import {
  SelfPingEngine,
  clampSelfPingIntervalMs,
  normalizeKeepAliveBaseUrl,
  type SelfPingStatusSnapshot,
} from './server/selfPingEngine.ts';
import {
  getPostgresStatus,
  isPostgresConfigured,
  pgBulkInsertDictionaryEntries,
  pgClearDictionary,
  pgClosePool,
  pgDeleteChatMemory,
  pgDeleteDictionaryEntry,
  pgDeleteNote,
  pgDeleteSessionBackup,
  pgFindRelevantDictionaryEntries,
  pgGetChatArchive,
  pgGetDictionaryCount,
  pgLoadDictionary,
  pgLoadNotes,
  pgLoadRecentMemories,
  pgLoadSessionBackup,
  pgLoadSettings,
  pgLoadSingleContact,
  pgLogAiUsage,
  pgQueryDictionaryPage,
  pgRecallOlderMessages,
  pgSaveChatMemory,
  pgSaveDictionaryEntries,
  pgSaveNote,
  pgSaveSessionBackup,
  pgSaveSettings,
  pgSaveLearningState,
  pgLoadLearningState,
  pgAppendDecisionAudit,
  pgLoadRecentDecisionAudits,
  pgSaveCognitiveState,
  pgLoadCognitiveState,
  pgSaveChatMissionsState,
  pgLoadChatMissionsState,
} from './server/postgresStore.ts';
import {
  OWNER_EMAIL,
  checkRateLimit,
  clearCustomDashboardPin,
  clearRateLimit,
  createMathChallenge,
  exportSecurityPinForCloud,
  getClientIp,
  getTelegramOwnerIds,
  hydrateSecurityPinFromCloud,
  isPinConfigured,
  issuePreAuthToken,
  issueSessionToken,
  pruneExpiredRateLimits,
  recordAuthFailure,
  requireOwnerAuth,
  setCustomDashboardPin,
  verifyConfiguredPin,
  verifyGoogleFirebaseIdToken,
  verifyMathChallenge,
  verifyPreAuthToken,
  verifyTelegramWebAppInitData,
} from './server/authSecurity.ts';
import { ClientBotManager, normalizeClientPhoneDigits, type ClientBotPatchInput } from './server/clientBotManager.ts';
import {
  TelegramBotController,
  getTelegramBotToken,
  registerTelegramRoutes,
} from './server/telegramBot.ts';
import {
  ChromeBrowserAgent,
  registerChromeRoutes,
} from './server/chromeBrowserAgent.ts';
import {
  HarnessSuite104,
  registerHarnessRoutes,
  type PendingApprovalItem,
} from './server/harnessSuite104.ts';
import {
  AdaptiveAlgorithmEngine,
  type PronounRegister,
  type RelationshipTier,
} from './server/adaptiveAlgorithmEngine.ts';
import { CognitiveMemoryEngine, isLowSignalPing } from './server/cognitiveMemoryEngine.ts';
import {
  ChatScannerAnchorStore,
  buildChatSummaryRow,
  buildScannedChatReport,
  detectChatBoxKind,
  formatReportAsCsv,
  formatReportAsTxt,
  parseRawTurnToScannedMessage,
  type ChatTurnWithSource,
  type GlobalScanSearchHit,
  type ScannedMediaKind,
} from './server/chatScannerEngine.ts';
import {
  LiquidControlEngine,
  formatZeroTokenDailyBriefing,
  getDhakaBriefingSlot,
} from './server/liquidControlEngine.ts';
import {
  ChatMissionEngine,
  computeStaggeredMicroBurstPlan,
  splitIntoHumanMicroBubbles,
  summarizeScannedHistory,
  type ChatMissionArchetype,
  type ChatMissionRecord,
  type ChatMissionScope,
  type ChatMissionStatus,
  type MissionHistoryScanSummary,
  type MissionLanguageStyle,
} from './server/chatMissionEngine.ts';

const harnessSuite = new HarnessSuite104();
const realtimeHub = new WhatsappRealtimeHub();
const adaptiveEngine = new AdaptiveAlgorithmEngine('./bot-learning-brain.json');
const cognitiveEngine = new CognitiveMemoryEngine('./bot-cognitive-memory.json');
const chatScannerAnchors = new ChatScannerAnchorStore();
const chatMissionEngine = new ChatMissionEngine({ persistPath: './bot-chat-missions.json' });

const PORT = Number(process.env.PORT || (process.env.SPACE_ID || process.env.SPACE_HOST ? 7860 : 3000));
const PREFIX = '.';
const AUTH_DIR = path.resolve(process.env.AUTH_DIR || './auth_info_baileys');
const CONFIG_FILE = path.resolve('./bot-config.json');
const DICTIONARY_FILE = path.resolve('./bot-dictionary.json');
const MEMORIES_FILE = path.resolve('./bot-memories.json');
const NOTES_FILE = path.resolve('./bot-notes.json');
const GROUP_MEMBERS_FILE = path.resolve('./bot-group-members.json');
const GROUPS_META_FILE = path.resolve('./bot-group-meta.json');
const CONTACTS_FILE = path.resolve('./bot-contacts.json');
const STORIES_FILE = path.resolve('./bot-stories.json');
const SELF_CHAT_FILE = path.resolve('./bot-self-chat.json');
const BOT_SOURCE_DIR = path.resolve('./bot');

export const BENGALI_AUTOREPLY_TEXT =
  'ওয়ালাইকুমুস সালাম! আমি ওনার অ্যাসিস্ট্যান্ট বলছিলাম। স্যার তো এই মুহূর্তে ব্যস্ত আছেন বা স্যার এই মুহূর্তে অফলাইনে আছেন বা স্যার এই মুহূর্তে নেই। স্যার আসলে আপনাকে নক করবেন।';

interface KnownGroupMemberRecord {
  jid: string;
  lid?: string;
  phone: string;
  name: string;
  isAdmin: boolean;
}

interface KnownGroupMetaRecord {
  jid: string;
  name: string;
  participantCount: number;
  updatedAt: string;
}

interface KnownContactRecord {
  jid?: string;
  lid?: string;
  phone: string;
  name: string;
  saved?: boolean;
  updatedAt: string;
}

interface BotConfig {
  autoreply: boolean;
  aiAssistantEnabled: boolean;
  autoreplyMessage: string;
  firstGreetingTemplate: string;
  ownerName: string;
  ownerProfession: string;
  ownerLocation: string;
  ownerBio: string;
  ownerBoundaries: string;
  strictLogicRules: string;
  assistantTone: AssistantTone;
  cooldownMs: number;
  dmCooldownAuto: boolean;
  replyDelayMs: number;
  takeoverPauseMs: number;
  humanTypingEnabled: boolean;
  humanAutoPacingEnabled: boolean;
  burstDebounceEnabled: boolean;
  styleLearningEnabled: boolean;
  smartEscalationEnabled: boolean;
  conditionalVisionEnabled: boolean;
  cognitiveReflectionEnabled: boolean;
  dailyReplyLimit: number;
  antilinkGroups: Record<string, boolean>;
  groupAiEnabled: boolean;
  groupAiMode: GroupAiMode;
  dmReactionEnabled: boolean;
  groupReactionEnabled: boolean;
  groupCooldownMs: number;
  groupCooldownAuto: boolean;
  groupAiGroups: Record<string, boolean>;
  groupDirectives: Record<string, GroupDirectiveConfig>;
  mediaIntelligenceEnabled: boolean;
  mediaZeroTokenReplyMode: boolean;
  storyAutoReadEnabled: boolean;
  storyAutoReactEnabled: boolean;
  storyAutoReplyEnabled: boolean;
  storyCooldownMs: number;
  storyWhitelistMode: 'all' | 'selected_only';
  storyAllowedContacts: StoryWhitelistContact[];
  selfChatCopilotEnabled: boolean;
  selfChatZeroTokenOnly: boolean;
  contactPolicies: ContactPolicyEntry[];
  botGuardEnabled: boolean;
  botModerationReplyEnabled: boolean;
  botStaticFallbackEnabled: boolean;
  callAutoReplyEnabled: boolean;
  fastReplyMode?: boolean;
  telegramInlineInstantMode?: boolean;
  telegramAntilinkDefault?: boolean;
  selfPingEnabled?: boolean;
  selfPingIntervalMs?: number;
  selfPingCustomUrl?: string;
  agentModeEnabled?: boolean;
  agentMaxSteps?: number;
  agentRequireApproval?: boolean;
  dailyBriefingEnabled?: boolean;
  microBurstReplyEnabled?: boolean;
  microBurstSpreadSec?: number;
  microBurstRandomizeDelays?: boolean;
  configUpdatedAt: string;
}

interface DirectCommandLogItem {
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

interface MediaStoryFeedItem {
  id: string;
  timestamp: string;
  source: 'story' | 'dm' | 'group' | 'simulator';
  senderName: string;
  senderJid: string;
  kind: MediaInsight['kind'];
  sentiment: MediaInsight['sentiment'];
  banglaSceneLabel: string;
  compactContextLine: string;
  reactionSent: string;
  replySent: string;
  tokensUsedForRead: 0;
  replyMode: 'zero_token' | 'hybrid_text_ai' | 'read_only';
}

interface BotLogEntry {
  id: string;
  timestamp: string;
  category: 'system' | 'pairing' | 'gemini' | 'antilink' | 'autoreply' | 'simulator' | 'cloud';
  actor: string;
  summary: string;
  outcome: 'success' | 'blocked' | 'info' | 'error';
}

interface SimulatorRequest {
  text: string;
  chatType: 'private' | 'group_bot_admin' | 'group_bot_non_admin' | 'self' | 'story';
  senderIsGroupAdmin?: boolean;
  groupJid?: string;
  contactJid?: string;
  contactName?: string;
  senderJid?: string;
  media?: SimulatedMediaInput;
}

// ----------------------------------------------------------------------------
// Server-Side Dual-AI Engines: 5-Key Gemini Responder + OpenRouter Reader
// ----------------------------------------------------------------------------
const geminiPool = new GeminiKeyPool();
const openRouterReader = new OpenRouterReader();
const groqReader = createGroqAutoPool();
const huggingFaceReader = createHuggingFaceAutoPool();
const dmBurstDebouncer = new HumanBurstDebouncer<WAMessage>(4_800);
const outboundRateLimiter = new GlobalOutboundRateLimiter({
  perChatMax: 5,
  perChatWindowMs: 10_000,
  globalMax: 24,
  globalWindowMs: 60_000,
});
const outboundSimilarityGuard = new OutboundSimilarityGuard(10 * 60_000);
const pendingReadReceiptTimers = new Set<ReturnType<typeof setTimeout>>();

let socketConnectedAtMs = 0;
let lastInboundEventAtMs = 0;
let inboundEventsCount = 0;
let whisperTranscriptionsCount = 0;
let whisperLastLatencyMs = 0;
let visionAnalysesCount = 0;
let visionLastLatencyMs = 0;

function scheduleHumanReadReceipt(
  sock: WASocket,
  key: WAMessage['key'],
  textLength = 0
) {
  if (!key?.id || !key?.remoteJid) return;
  const delayMs = computeHumanReadReceiptDelayMs(textLength);
  const timer = setTimeout(() => {
    pendingReadReceiptTimers.delete(timer);
    if (isShuttingDown || currentSocket !== sock) return;
    void sock.readMessages([key]).catch(() => {});
  }, delayMs);
  pendingReadReceiptTimers.add(timer);
  timer.unref?.();
}

function clearPendingReadReceiptTimers() {
  for (const t of pendingReadReceiptTimers) clearTimeout(t);
  pendingReadReceiptTimers.clear();
}

async function tryTranscribeVoiceNoteWithGroq(
  msg: WAMessage,
  sock: WASocket
): Promise<string | null> {
  if (!groqReader.hasKeys()) return null;
  const { unwrapped } = unwrapBaileysMessageContent(msg.message);
  const audioMsg = unwrapped?.audioMessage;
  if (!audioMsg) return null;
  const durationSec = Number(audioMsg.seconds || 0);
  const byteLen = Number(audioMsg.fileLength || 0);
  if (durationSec > 180 || byteLen > 24 * 1024 * 1024) return null;
  try {
    const buffer = (await downloadMediaMessage(
      msg,
      'buffer',
      {},
      {
        logger: pino({ level: 'silent' }),
        reuploadRequest: sock.updateMediaMessage,
      }
    )) as Buffer;
    if (!buffer || buffer.length < 256 || buffer.length > 24 * 1024 * 1024) return null;
    const res = await groqReader.transcribeAudio({
      audioBuffer: buffer,
      mimeType: audioMsg.mimetype || 'audio/ogg',
    });
    whisperTranscriptionsCount += 1;
    whisperLastLatencyMs = res.latencyMs;
    return res.text;
  } catch (err) {
    console.warn('[Groq Whisper] Voice transcription skipped:', (err as Error).message.slice(0, 120));
    return null;
  }
}

async function tryAnalyzeImageWithConditionalVision(
  msg: WAMessage,
  sock: WASocket,
  isSelfChat: boolean,
  caption: string
): Promise<string | null> {
  if (botConfig.conditionalVisionEnabled === false) return null;
  if (!geminiPool.hasKeys()) return null;
  const { unwrapped } = unwrapBaileysMessageContent(msg.message);
  const imageMsg = unwrapped?.imageMessage;
  if (!imageMsg) return null;
  const byteLen = Number(imageMsg.fileLength || 0);
  if (byteLen > CONDITIONAL_VISION_MAX_BYTES) return null;
  try {
    const buffer = (await downloadMediaMessage(
      msg,
      'buffer',
      {},
      {
        logger: pino({ level: 'silent' }),
        reuploadRequest: sock.updateMediaMessage,
      }
    )) as Buffer;
    if (!buffer || buffer.length < 64 || buffer.length > CONDITIONAL_VISION_MAX_BYTES) return null;
    const res = await analyzeImageWithGeminiVision({
      imageBuffer: buffer,
      mimeType: imageMsg.mimetype || 'image/jpeg',
      caption,
      isSelfChat,
      keyPool: geminiPool,
      onKeyRotate: (rot) => {
        tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
      },
    });
    if (!res) return null;
    visionAnalysesCount += 1;
    visionLastLatencyMs = res.latencyMs;
    if (res.tokenUsage) {
      tokenTelemetry.recordUsage({
        provider: 'gemini',
        model: res.model,
        keySlot: res.keySlot,
        category: isSelfChat ? 'command' : 'dm',
        promptTokens: res.tokenUsage.promptTokens,
        completionTokens: res.tokenUsage.completionTokens,
        totalTokens: res.tokenUsage.totalTokens,
      });
    }
    return res.summary;
  } catch (err) {
    console.warn('[ConditionalVision] Image analysis skipped:', (err as Error).message.slice(0, 120));
    return null;
  }
}
const tokenTelemetry = new TokenTelemetryTracker('./bot-token-usage.json');

const baileysLogger = pino({ level: 'silent' });

// ----------------------------------------------------------------------------
// Persistent Local + Cloud State Loaders & Savers
// ----------------------------------------------------------------------------
function defaultConfig(): BotConfig {
  return {
    autoreply: false,
    aiAssistantEnabled: true,
    autoreplyMessage: BENGALI_AUTOREPLY_TEXT,
    firstGreetingTemplate: DEFAULT_FIRST_GREETING,
    ownerName: 'Sir',
    ownerProfession: 'Software & Automation Developer',
    ownerLocation: 'Dhaka, Bangladesh',
    ownerBio: DEFAULT_OWNER_BIO,
    ownerBoundaries: DEFAULT_OWNER_BOUNDARIES,
    strictLogicRules: DEFAULT_STRICT_LOGIC_RULES,
    assistantTone: 'witty_flirty',
    cooldownMs: 0,
    dmCooldownAuto: true,
    replyDelayMs: 0,
    takeoverPauseMs: 30 * 60 * 1000,
    humanTypingEnabled: true,
    humanAutoPacingEnabled: true,
    burstDebounceEnabled: true,
    styleLearningEnabled: true,
    smartEscalationEnabled: true,
    conditionalVisionEnabled: true,
    cognitiveReflectionEnabled: true,
    dailyReplyLimit: 120,
    antilinkGroups: { '120363041928374655@g.us': true },
    groupAiEnabled: false,
    groupAiMode: 'smart_blend',
    dmReactionEnabled: true,
    groupReactionEnabled: true,
    groupCooldownMs: 6000,
    groupCooldownAuto: true,
    groupAiGroups: {},
    groupDirectives: {},
    mediaIntelligenceEnabled: true,
    mediaZeroTokenReplyMode: true,
    storyAutoReadEnabled: true,
    storyAutoReactEnabled: true,
    storyAutoReplyEnabled: true,
    storyCooldownMs: 15 * 60 * 1000,
    storyWhitelistMode: 'all',
    storyAllowedContacts: [],
    selfChatCopilotEnabled: true,
    selfChatZeroTokenOnly: true,
    contactPolicies: [],
    botGuardEnabled: true,
    botModerationReplyEnabled: true,
    botStaticFallbackEnabled: true,
    callAutoReplyEnabled: true,
    fastReplyMode: true,
    telegramInlineInstantMode: true,
    telegramAntilinkDefault: false,
    selfPingEnabled: true,
    selfPingIntervalMs: 150_000,
    selfPingCustomUrl: '',
    agentModeEnabled: true,
    agentMaxSteps: 5,
    agentRequireApproval: false,
    dailyBriefingEnabled: true,
    microBurstReplyEnabled: true,
    microBurstSpreadSec: 55,
    microBurstRandomizeDelays: true,
    configUpdatedAt: '',
  };
}

function loadJsonFile<T>(filePath: string, fallback: T): T {
  try {
    if (fs.existsSync(filePath)) {
      return JSON.parse(fs.readFileSync(filePath, 'utf8')) as T;
    }
  } catch (err) {
    console.warn(`[Storage] Failed reading ${path.basename(filePath)}:`, err);
  }
  return fallback;
}

function saveJsonFile(filePath: string, data: unknown) {
  try {
    fs.writeFileSync(filePath, JSON.stringify(data, null, 2), 'utf8');
  } catch (err) {
    console.error(`[Storage] Failed writing ${path.basename(filePath)}:`, err);
  }
}

function saveJsonFileAsync(filePath: string, data: unknown) {
  void fs.promises.writeFile(filePath, JSON.stringify(data, null, 2), 'utf8').catch((err) => {
    console.error(`[Storage] Failed async writing ${path.basename(filePath)}:`, err);
  });
}

function normalizeGroupDirectives(raw: unknown): Record<string, GroupDirectiveConfig> {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return {};
  }
  const result: Record<string, GroupDirectiveConfig> = {};
  for (const [jid, val] of Object.entries(raw as Record<string, unknown>).slice(0, 200)) {
    if (!jid || !val || typeof val !== 'object') continue;
    const item = val as Partial<GroupDirectiveConfig>;
    const groupPrompt = typeof item.groupPrompt === 'string' ? item.groupPrompt.slice(0, 3000) : '';
    const targetsRaw = Array.isArray(item.targets) ? item.targets : [];
    const targets: GroupMemberTargetDirective[] = [];
    for (const t of targetsRaw.slice(0, 50)) {
      if (!t || typeof t !== 'object') continue;
      const targetObj = t as Partial<GroupMemberTargetDirective>;
      const targetName = String(targetObj.targetName || '').trim().slice(0, 120);
      const targetJid = String(targetObj.targetJid || '').trim().slice(0, 128);
      const targetPhone = String(targetObj.targetPhone || '').replace(/\D/g, '').slice(0, 24);
      const objective = String(targetObj.objective || '').trim().slice(0, 1500);
      if (!objective || (!targetName && !targetJid && !targetPhone)) continue;
      targets.push({
        id:
          typeof targetObj.id === 'string' && targetObj.id.trim()
            ? targetObj.id.trim().slice(0, 64)
            : sanitizeId(`tgt_${Date.now()}_${targets.length}`),
        targetJid,
        targetPhone,
        targetName: targetName || (targetPhone ? `+${targetPhone}` : targetJid.split('@')[0]),
        objective,
        enabled: targetObj.enabled !== false,
      });
    }
    if (groupPrompt.trim() || targets.length > 0) {
      result[jid] = { groupPrompt, targets };
    }
  }
  return result;
}

function normalizePhoneForWa(rawPhone: string | undefined | null): string {
  const ascii = String(rawPhone || '').replace(/[০-৯]/g, (d) => String('০১২৩৪৫৬৭৮৯'.indexOf(d)));
  const digits = ascii.replace(/\D/g, '');
  if (!digits) return '';
  if (/^01[3-9]\d{8}$/.test(digits)) {
    return `88${digits}`;
  }
  if (/^1[3-9]\d{8}$/.test(digits)) {
    return `880${digits}`;
  }
  return digits.slice(0, 15);
}

function normalizeStoryAllowedContacts(raw: unknown): StoryWhitelistContact[] {
  if (!Array.isArray(raw)) return [];
  const out: StoryWhitelistContact[] = [];
  const seen = new Set<string>();
  for (const item of raw.slice(0, 200)) {
    if (!item || typeof item !== 'object') continue;
    const obj = item as Partial<StoryWhitelistContact>;
    const name = String(obj.name || '').trim().slice(0, 120);
    const phone = normalizePhoneForWa(obj.phone || obj.jid);
    const rawJid = String(obj.jid || '').trim().slice(0, 128);
    const jid = rawJid || (phone ? `${phone}@s.whatsapp.net` : '');
    const customPrompt = typeof obj.customPrompt === 'string' ? obj.customPrompt.trim().slice(0, 500) : '';
    if (!name && !phone && !jid) continue;
    const dedupeKey = phone ? `pn:${phone}` : jid ? `jid:${jid}` : `name:${name.toLowerCase()}`;
    if (seen.has(dedupeKey)) continue;
    seen.add(dedupeKey);
    out.push({
      id:
        typeof obj.id === 'string' && obj.id.trim()
          ? obj.id.trim().slice(0, 64)
          : sanitizeId(`story_wl_${Date.now()}_${out.length}`),
      name: name || (phone ? `+${phone}` : jid.split('@')[0]),
      phone,
      jid: jid || undefined,
      customPrompt: customPrompt || undefined,
      enabled: obj.enabled !== false,
    });
  }
  return out;
}

function normalizeContactPolicies(raw: unknown): ContactPolicyEntry[] {
  if (!Array.isArray(raw)) return [];
  const validModes: ContactPolicyMode[] = ['normal', 'long_engage', 'hold_wait', 'mute_ai'];
  const out: ContactPolicyEntry[] = [];
  const seen = new Set<string>();
  for (const item of raw.slice(0, 200)) {
    if (!item || typeof item !== 'object') continue;
    const obj = item as Partial<ContactPolicyEntry>;
    const mode: ContactPolicyMode = validModes.includes(obj.mode as ContactPolicyMode)
      ? (obj.mode as ContactPolicyMode)
      : 'normal';
    const name = String(obj.name || '').trim().slice(0, 120);
    const phone = normalizePhoneForWa(obj.phone || obj.jid);
    const rawJid = String(obj.jid || '').trim().slice(0, 128);
    const jid = rawJid || (phone ? `${phone}@s.whatsapp.net` : '');
    const note = typeof obj.note === 'string' ? obj.note.trim().slice(0, 240) : '';
    if (!name && !phone && !jid) continue;
    const dedupeKey = phone ? `pn:${phone}` : jid ? `jid:${jid}` : `name:${name.toLowerCase()}`;
    if (seen.has(dedupeKey)) continue;
    seen.add(dedupeKey);
    out.push({
      id:
        typeof obj.id === 'string' && obj.id.trim()
          ? obj.id.trim().slice(0, 64)
          : sanitizeId(`cpol_${Date.now()}_${out.length}`),
      name: name || (phone ? `+${phone}` : jid.split('@')[0]),
      phone,
      jid: jid || undefined,
      mode,
      note: note || undefined,
      updatedAt: typeof obj.updatedAt === 'string' && obj.updatedAt ? obj.updatedAt : new Date().toISOString(),
    });
  }
  return out;
}

function parseConfigTimestampMs(raw: unknown): number {
  if (typeof raw === 'string' && raw.trim()) {
    const ms = Date.parse(raw);
    return Number.isFinite(ms) ? ms : 0;
  }
  if (raw && typeof (raw as { toDate?: () => Date }).toDate === 'function') {
    const ms = (raw as { toDate: () => Date }).toDate().getTime();
    return Number.isFinite(ms) ? ms : 0;
  }
  return 0;
}

function normalizeConfig(raw: Partial<BotConfig>): BotConfig {
  const base = defaultConfig();
  const validTones: AssistantTone[] = ['witty_flirty', 'warm_polite', 'executive_formal', 'sharp_shut_down'];
  const rawDailyLimit = typeof raw.dailyReplyLimit === 'number' ? raw.dailyReplyLimit : base.dailyReplyLimit;
  return {
    autoreply: typeof raw.autoreply === 'boolean' ? raw.autoreply : base.autoreply,
    aiAssistantEnabled: typeof raw.aiAssistantEnabled === 'boolean' ? raw.aiAssistantEnabled : base.aiAssistantEnabled,
    autoreplyMessage:
      typeof raw.autoreplyMessage === 'string' && raw.autoreplyMessage.trim()
        ? raw.autoreplyMessage
        : base.autoreplyMessage,
    firstGreetingTemplate:
      typeof raw.firstGreetingTemplate === 'string' && raw.firstGreetingTemplate.trim()
        ? raw.firstGreetingTemplate
        : base.firstGreetingTemplate,
    ownerName: typeof raw.ownerName === 'string' ? raw.ownerName : base.ownerName,
    ownerProfession: typeof raw.ownerProfession === 'string' ? raw.ownerProfession : base.ownerProfession,
    ownerLocation: typeof raw.ownerLocation === 'string' ? raw.ownerLocation : base.ownerLocation,
    ownerBio: typeof raw.ownerBio === 'string' ? raw.ownerBio : base.ownerBio,
    ownerBoundaries: typeof raw.ownerBoundaries === 'string' ? raw.ownerBoundaries : base.ownerBoundaries,
    strictLogicRules:
      typeof raw.strictLogicRules === 'string' && raw.strictLogicRules.trim()
        ? raw.strictLogicRules
        : base.strictLogicRules,
    assistantTone: validTones.includes(raw.assistantTone as AssistantTone)
      ? (raw.assistantTone as AssistantTone)
      : base.assistantTone,
    cooldownMs: typeof raw.cooldownMs === 'number' && raw.cooldownMs >= 0 ? raw.cooldownMs : base.cooldownMs,
    dmCooldownAuto: typeof raw.dmCooldownAuto === 'boolean' ? raw.dmCooldownAuto : base.dmCooldownAuto,
    replyDelayMs:
      typeof raw.replyDelayMs === 'number' && Number.isFinite(raw.replyDelayMs)
        ? Math.max(0, Math.min(120_000, Math.round(raw.replyDelayMs)))
        : base.replyDelayMs,
    takeoverPauseMs:
      typeof raw.takeoverPauseMs === 'number' && raw.takeoverPauseMs >= 0
        ? raw.takeoverPauseMs
        : base.takeoverPauseMs,
    humanTypingEnabled:
      typeof raw.humanTypingEnabled === 'boolean' ? raw.humanTypingEnabled : base.humanTypingEnabled,
    humanAutoPacingEnabled:
      typeof raw.humanAutoPacingEnabled === 'boolean'
        ? raw.humanAutoPacingEnabled
        : base.humanAutoPacingEnabled,
    burstDebounceEnabled:
      typeof raw.burstDebounceEnabled === 'boolean'
        ? raw.burstDebounceEnabled
        : base.burstDebounceEnabled,
    styleLearningEnabled:
      typeof raw.styleLearningEnabled === 'boolean'
        ? raw.styleLearningEnabled
        : base.styleLearningEnabled,
    smartEscalationEnabled:
      typeof raw.smartEscalationEnabled === 'boolean'
        ? raw.smartEscalationEnabled
        : base.smartEscalationEnabled,
    conditionalVisionEnabled:
      typeof raw.conditionalVisionEnabled === 'boolean'
        ? raw.conditionalVisionEnabled
        : base.conditionalVisionEnabled,
    cognitiveReflectionEnabled:
      typeof raw.cognitiveReflectionEnabled === 'boolean'
        ? raw.cognitiveReflectionEnabled
        : base.cognitiveReflectionEnabled,
    dailyReplyLimit: Math.max(1, Math.min(5000, Math.round(rawDailyLimit))),
    antilinkGroups:
      raw.antilinkGroups && typeof raw.antilinkGroups === 'object'
        ? raw.antilinkGroups
        : base.antilinkGroups,
    groupAiEnabled: typeof raw.groupAiEnabled === 'boolean' ? raw.groupAiEnabled : base.groupAiEnabled,
    groupAiMode:
      raw.groupAiMode === 'smart_blend' ||
      raw.groupAiMode === 'mention_only' ||
      raw.groupAiMode === 'active_chat'
        ? raw.groupAiMode
        : base.groupAiMode,
    dmReactionEnabled:
      typeof raw.dmReactionEnabled === 'boolean'
        ? raw.dmReactionEnabled
        : base.dmReactionEnabled,
    groupReactionEnabled:
      typeof raw.groupReactionEnabled === 'boolean'
        ? raw.groupReactionEnabled
        : base.groupReactionEnabled,
    groupCooldownMs:
      typeof raw.groupCooldownMs === 'number' && raw.groupCooldownMs >= 0
        ? Math.min(3_600_000, raw.groupCooldownMs)
        : base.groupCooldownMs,
    groupCooldownAuto:
      typeof raw.groupCooldownAuto === 'boolean'
        ? raw.groupCooldownAuto
        : base.groupCooldownAuto,
    groupAiGroups:
      raw.groupAiGroups && typeof raw.groupAiGroups === 'object'
        ? raw.groupAiGroups
        : base.groupAiGroups,
    groupDirectives: normalizeGroupDirectives(raw.groupDirectives),
    mediaIntelligenceEnabled:
      typeof raw.mediaIntelligenceEnabled === 'boolean'
        ? raw.mediaIntelligenceEnabled
        : base.mediaIntelligenceEnabled,
    mediaZeroTokenReplyMode:
      typeof raw.mediaZeroTokenReplyMode === 'boolean'
        ? raw.mediaZeroTokenReplyMode
        : base.mediaZeroTokenReplyMode,
    storyAutoReadEnabled:
      typeof raw.storyAutoReadEnabled === 'boolean'
        ? raw.storyAutoReadEnabled
        : base.storyAutoReadEnabled,
    storyAutoReactEnabled:
      typeof raw.storyAutoReactEnabled === 'boolean'
        ? raw.storyAutoReactEnabled
        : base.storyAutoReactEnabled,
    storyAutoReplyEnabled:
      typeof raw.storyAutoReplyEnabled === 'boolean'
        ? raw.storyAutoReplyEnabled
        : base.storyAutoReplyEnabled,
    storyCooldownMs:
      typeof raw.storyCooldownMs === 'number' && raw.storyCooldownMs >= 0
        ? Math.min(86_400_000, raw.storyCooldownMs)
        : base.storyCooldownMs,
    storyWhitelistMode: raw.storyWhitelistMode === 'selected_only' ? 'selected_only' : 'all',
    storyAllowedContacts: normalizeStoryAllowedContacts(raw.storyAllowedContacts),
    selfChatCopilotEnabled:
      typeof raw.selfChatCopilotEnabled === 'boolean'
        ? raw.selfChatCopilotEnabled
        : base.selfChatCopilotEnabled,
    selfChatZeroTokenOnly:
      typeof raw.selfChatZeroTokenOnly === 'boolean'
        ? raw.selfChatZeroTokenOnly
        : base.selfChatZeroTokenOnly,
    contactPolicies: normalizeContactPolicies(raw.contactPolicies),
    botGuardEnabled:
      typeof raw.botGuardEnabled === 'boolean' ? raw.botGuardEnabled : base.botGuardEnabled,
    botModerationReplyEnabled:
      typeof raw.botModerationReplyEnabled === 'boolean'
        ? raw.botModerationReplyEnabled
        : base.botModerationReplyEnabled,
    botStaticFallbackEnabled:
      typeof raw.botStaticFallbackEnabled === 'boolean'
        ? raw.botStaticFallbackEnabled
        : base.botStaticFallbackEnabled,
    callAutoReplyEnabled:
      typeof raw.callAutoReplyEnabled === 'boolean'
        ? raw.callAutoReplyEnabled
        : base.callAutoReplyEnabled,
    agentModeEnabled:
      typeof raw.agentModeEnabled === 'boolean'
        ? raw.agentModeEnabled
        : base.agentModeEnabled !== false,
    agentMaxSteps:
      typeof raw.agentMaxSteps === 'number' && Number.isFinite(raw.agentMaxSteps)
        ? Math.max(2, Math.min(6, Math.round(raw.agentMaxSteps)))
        : base.agentMaxSteps ?? 5,
    agentRequireApproval:
      typeof raw.agentRequireApproval === 'boolean'
        ? raw.agentRequireApproval
        : base.agentRequireApproval === true,
    dailyBriefingEnabled:
      typeof raw.dailyBriefingEnabled === 'boolean'
        ? raw.dailyBriefingEnabled
        : base.dailyBriefingEnabled !== false,
    microBurstReplyEnabled:
      typeof raw.microBurstReplyEnabled === 'boolean'
        ? raw.microBurstReplyEnabled
        : base.microBurstReplyEnabled !== false,
    microBurstSpreadSec:
      typeof raw.microBurstSpreadSec === 'number' && Number.isFinite(raw.microBurstSpreadSec)
        ? Math.max(0, Math.min(120, Math.round(raw.microBurstSpreadSec)))
        : base.microBurstSpreadSec ?? 55,
    microBurstRandomizeDelays:
      typeof raw.microBurstRandomizeDelays === 'boolean'
        ? raw.microBurstRandomizeDelays
        : base.microBurstRandomizeDelays !== false,
    fastReplyMode: typeof raw.fastReplyMode === 'boolean' ? raw.fastReplyMode : base.fastReplyMode,
    telegramInlineInstantMode:
      typeof raw.telegramInlineInstantMode === 'boolean'
        ? raw.telegramInlineInstantMode
        : base.telegramInlineInstantMode,
    telegramAntilinkDefault:
      typeof raw.telegramAntilinkDefault === 'boolean'
        ? raw.telegramAntilinkDefault
        : base.telegramAntilinkDefault,
    selfPingEnabled: typeof raw.selfPingEnabled === 'boolean' ? raw.selfPingEnabled : base.selfPingEnabled,
    selfPingIntervalMs: clampSelfPingIntervalMs(
      typeof raw.selfPingIntervalMs === 'number' ? raw.selfPingIntervalMs : base.selfPingIntervalMs
    ),
    selfPingCustomUrl:
      typeof raw.selfPingCustomUrl === 'string' ? normalizeKeepAliveBaseUrl(raw.selfPingCustomUrl) : base.selfPingCustomUrl,
    configUpdatedAt: typeof raw.configUpdatedAt === 'string' ? raw.configUpdatedAt : base.configUpdatedAt,
  };
}

const MAX_RAM_DICTIONARY_ITEMS = 500;
let botConfig: BotConfig = normalizeConfig(loadJsonFile<Partial<BotConfig>>(CONFIG_FILE, {}));
let dictionaryEntries: DictionaryEntry[] = loadJsonFile<DictionaryEntry[]>(DICTIONARY_FILE, []).slice(
  0,
  MAX_RAM_DICTIONARY_ITEMS
);
let totalDictionaryCount: number = dictionaryEntries.length;
let chatMemories: Record<string, ChatMemoryRecord> = loadJsonFile<Record<string, ChatMemoryRecord>>(MEMORIES_FILE, {});
let inboxNotes: InboxNoteRecord[] = loadJsonFile<InboxNoteRecord[]>(NOTES_FILE, []);
let knownGroupMembers: Record<string, Record<string, KnownGroupMemberRecord>> = loadJsonFile<
  Record<string, Record<string, KnownGroupMemberRecord>>
>(GROUP_MEMBERS_FILE, {});
let knownGroupsMeta: Record<string, KnownGroupMetaRecord> = loadJsonFile<Record<string, KnownGroupMetaRecord>>(
  GROUPS_META_FILE,
  {}
);
let knownContacts: Record<string, KnownContactRecord> = loadJsonFile<Record<string, KnownContactRecord>>(
  CONTACTS_FILE,
  {}
);
let recentMediaStories: MediaStoryFeedItem[] = loadJsonFile<MediaStoryFeedItem[]>(
  STORIES_FILE,
  []
).slice(0, 60);
let selfChatHistory: SelfChatTurnItem[] = loadJsonFile<SelfChatTurnItem[]>(
  SELF_CHAT_FILE,
  []
).slice(-50);
let pendingSelfChatDraft: SelfChatPendingDraft | null = null;
let outreachController: WebOutreachController | null = null;
const mobileOffloadQueue = new MobileOffloadQueueManager();
let autonomousAgentEngine: AutonomousAgentEngine | null = null;
const liquidControlEngine = new LiquidControlEngine();
let selfHealingWatchdog: SelfHealingWatchdog | null = null;
let selfPingEngine: SelfPingEngine | null = null;
let cloudLearnedPublicBaseUrl = '';
let getRuntimeSelfPingSnapshot: () => SelfPingStatusSnapshot = () => ({
  enabled: true,
  envDisabled: process.env.ENABLE_SELF_PING === 'false',
  running: false,
  intervalMs: 150_000,
  targetUrl: '',
  targetSource: 'loopback_fallback',
  isExternalTarget: false,
  learnedPublicBaseUrl: '',
  customUrl: '',
  totalPings: 0,
  successCount: 0,
  failCount: 0,
  consecutiveFailures: 0,
  lastPingAt: null,
  lastPingOk: null,
  lastHttpStatus: null,
  lastLatencyMs: null,
  lastError: null,
  recentHistory: [],
});
const processedSelfMsgIds = new Map<string, number>();
const recentSelfBotTextCache = new Map<string, number>();
const recentDirectCommands: DirectCommandLogItem[] = [];
const lidToPhoneCache = new Map<string, string>();
const phoneToLidCache = new Map<string, string>();
let activeCloudOwnerId: string = process.env.FIREBASE_OWNER_UID || 'server_admin';

function isPhoneJid(jid: string | undefined | null): boolean {
  if (!jid) return false;
  const lower = jid.toLowerCase();
  return lower.endsWith('@s.whatsapp.net') || lower.endsWith('@c.us');
}

function isLidJid(jid: string | undefined | null): boolean {
  if (!jid) return false;
  return jid.toLowerCase().endsWith('@lid');
}

function extractPhoneDigitsOnly(jidOrPhone: string | undefined | null): string {
  if (!jidOrPhone) return '';
  const trimmed = String(jidOrPhone).trim();
  if (trimmed.includes('@')) {
    if (!isPhoneJid(trimmed)) return '';
    return extractDigits(trimmed);
  }
  const digits = trimmed.replace(/\D/g, '');
  if (digits.length < 7 || digits.length > 15) return '';
  return digits;
}

function isDefaultNumericLabel(label: string | undefined | null): boolean {
  if (!label) return true;
  const trimmed = label.trim();
  return !trimmed || /^\+?\d{5,}$/.test(trimmed) || /^Member(?:\s+\(LID|\s+•)/i.test(trimmed);
}

function rebuildContactIndexes() {
  for (const rec of Object.values(knownContacts)) {
    const lidDigits = extractDigits(rec.lid);
    const pnDigits = extractPhoneDigitsOnly(rec.phone || rec.jid);
    if (lidDigits && pnDigits) {
      lidToPhoneCache.set(lidDigits, pnDigits);
      phoneToLidCache.set(pnDigits, lidDigits);
    }
  }
}

function sanitizeKnownGroupMembersOnBoot() {
  let dirty = false;
  for (const [groupJid, bucket] of Object.entries(knownGroupMembers)) {
    if (!bucket || typeof bucket !== 'object') {
      delete knownGroupMembers[groupJid];
      dirty = true;
      continue;
    }
    for (const [key, rec] of Object.entries(bucket)) {
      const cleanJid = (rec.jid || '').split(':')[0];
      const cleanLid = rec.lid ? rec.lid.split(':')[0] : isLidJid(cleanJid) ? cleanJid : undefined;
      const lidDigits = extractDigits(cleanLid);
      const cachedPn = lidDigits ? lidToPhoneCache.get(lidDigits) : undefined;
      const rawPhone = (rec.phone || '').replace(/\D/g, '');

      // Never treat an opaque @lid ID as a real phone number
      const isFakeLidPhone =
        Boolean(rawPhone) &&
        ((lidDigits && rawPhone === lidDigits && !isPhoneJid(cleanJid)) ||
          (isLidJid(cleanJid) && rawPhone === extractDigits(cleanJid)));

      const verifiedPhone = cachedPn || (isFakeLidPhone ? '' : extractPhoneDigitsOnly(isPhoneJid(cleanJid) ? cleanJid : rawPhone));
      const cleanName = (rec.name || '').trim();
      const nameIsFakeLidNumber =
        Boolean(cleanName) &&
        lidDigits &&
        cleanName.replace(/\D/g, '') === lidDigits &&
        !verifiedPhone;

      const nextRec: KnownGroupMemberRecord = {
        jid: verifiedPhone ? `${verifiedPhone}@s.whatsapp.net` : cleanJid,
        lid: cleanLid,
        phone: verifiedPhone,
        name: nameIsFakeLidNumber
          ? `Member • ${lidDigits.slice(-4)}`
          : cleanName || (verifiedPhone ? `+${verifiedPhone}` : lidDigits ? `Member • ${lidDigits.slice(-4)}` : 'Member'),
        isAdmin: Boolean(rec.isAdmin),
      };
      if (
        nextRec.jid !== rec.jid ||
        nextRec.phone !== rec.phone ||
        nextRec.name !== rec.name ||
        nextRec.lid !== rec.lid
      ) {
        bucket[key] = nextRec;
        dirty = true;
      }
    }
  }
  if (dirty) {
    scheduleSaveGroupMembers();
  }
}

rebuildContactIndexes();
sanitizeKnownGroupMembersOnBoot();

const clientBotManager = new ClientBotManager({
  getOwnerId: () => activeCloudOwnerId,
  onEvent: (summary, outcome) => pushLog('system', 'Client Bots', summary, outcome || 'info'),
});

let contactsSaveTimer: ReturnType<typeof setTimeout> | null = null;
function scheduleSaveContacts() {
  if (contactsSaveTimer) return;
  contactsSaveTimer = setTimeout(() => {
    contactsSaveTimer = null;
    saveJsonFileAsync(CONTACTS_FILE, knownContacts);
  }, 1500);
  contactsSaveTimer.unref?.();
}

let groupMembersSaveTimer: ReturnType<typeof setTimeout> | null = null;
function scheduleSaveGroupMembers() {
  if (groupMembersSaveTimer) return;
  groupMembersSaveTimer = setTimeout(() => {
    groupMembersSaveTimer = null;
    saveJsonFileAsync(GROUP_MEMBERS_FILE, knownGroupMembers);
  }, 1500);
  groupMembersSaveTimer.unref?.();
}

let groupsMetaSaveTimer: ReturnType<typeof setTimeout> | null = null;
function scheduleSaveGroupsMeta() {
  if (groupsMetaSaveTimer) return;
  groupsMetaSaveTimer = setTimeout(() => {
    groupsMetaSaveTimer = null;
    saveJsonFileAsync(GROUPS_META_FILE, knownGroupsMeta);
  }, 1500);
  groupsMetaSaveTimer.unref?.();
}

let identityGraphSyncTimer: ReturnType<typeof setTimeout> | null = null;
function scheduleIdentityGraphSync() {
  if (identityGraphSyncTimer) return;
  identityGraphSyncTimer = setTimeout(() => {
    identityGraphSyncTimer = null;
    try {
      adaptiveEngine.syncIdentityDirectory(collectDirectoryContacts(), collectAllKnownGroupSummaries());
    } catch {
      // non-fatal
    }
  }, 1200);
  identityGraphSyncTimer.unref?.();
}

function findContactForIdentity(params: { jid?: string; lid?: string; phone?: string }): KnownContactRecord | null {
  const pnDigits =
    extractPhoneDigitsOnly(params.phone) ||
    extractPhoneDigitsOnly(isPhoneJid(params.jid) ? params.jid : '');
  const lidDigits = extractDigits(params.lid || (isLidJid(params.jid) ? params.jid : ''));
  const mappedPn = !pnDigits && lidDigits ? lidToPhoneCache.get(lidDigits) : undefined;
  const resolvedPn = pnDigits || mappedPn || '';

  if (resolvedPn && knownContacts[`pn:${resolvedPn}`]) {
    return knownContacts[`pn:${resolvedPn}`];
  }
  if (lidDigits && knownContacts[`lid:${lidDigits}`]) {
    return knownContacts[`lid:${lidDigits}`];
  }
  return null;
}

function upsertContactRecord(input: {
  id?: string;
  lid?: string;
  phoneNumber?: string;
  pn?: string;
  name?: string;
  notify?: string;
  verifiedName?: string;
  saved?: boolean;
}): KnownContactRecord | null {
  const rawId = (input.id || '').split(':')[0];
  const rawLid = (input.lid || (isLidJid(rawId) ? rawId : '')).split(':')[0];
  const pnCandidate = input.phoneNumber || input.pn || (isPhoneJid(rawId) ? rawId : '');
  const phone = extractPhoneDigitsOnly(pnCandidate);
  const lidDigits = extractDigits(rawLid);

  if (!phone && !lidDigits) return null;

  if (lidDigits && phone) {
    lidToPhoneCache.set(lidDigits, phone);
    phoneToLidCache.set(phone, lidDigits);
  }

  const resolvedPn = phone || (lidDigits ? lidToPhoneCache.get(lidDigits) || '' : '');
  const primaryKey = resolvedPn ? `pn:${resolvedPn}` : `lid:${lidDigits}`;
  const lidBucketKey = lidDigits ? `lid:${lidDigits}` : '';

  const existingPrimary = knownContacts[primaryKey];
  const existingLidOnly = lidBucketKey && lidBucketKey !== primaryKey ? knownContacts[lidBucketKey] : undefined;
  const existing = existingPrimary || existingLidOnly;

  const candidateNames = [input.name, input.verifiedName, input.notify]
    .map((v) => (v || '').trim())
    .filter((v) => Boolean(v) && !isDefaultNumericLabel(v));
  const bestName =
    candidateNames[0] ||
    (existing?.name && !isDefaultNumericLabel(existing.name) ? existing.name : '') ||
    (resolvedPn ? `+${resolvedPn}` : '');

  const record: KnownContactRecord = {
    jid: resolvedPn ? `${resolvedPn}@s.whatsapp.net` : existing?.jid,
    lid: rawLid || (phone && phoneToLidCache.get(phone) ? `${phoneToLidCache.get(phone)}@lid` : existing?.lid),
    phone: resolvedPn || existing?.phone || '',
    name: bestName || existing?.name || '',
    saved: input.saved ?? existing?.saved,
    updatedAt: new Date().toISOString(),
  };

  knownContacts[primaryKey] = record;
  if (existingLidOnly && lidBucketKey !== primaryKey) {
    delete knownContacts[lidBucketKey];
  }

  // Retroactively enrich any cached group member entry matching this contact
  let membersUpdated = false;
  for (const bucket of Object.values(knownGroupMembers)) {
    for (const [mKey, m] of Object.entries(bucket)) {
      const mLidDigits = extractDigits(m.lid || (isLidJid(m.jid) ? m.jid : ''));
      const mPnDigits = extractPhoneDigitsOnly(m.phone || (isPhoneJid(m.jid) ? m.jid : ''));
      const matchesLid = Boolean(lidDigits && mLidDigits && lidDigits === mLidDigits);
      const matchesPn = Boolean(resolvedPn && mPnDigits && resolvedPn === mPnDigits);
      if (matchesLid || matchesPn) {
        const nextPhone = resolvedPn || m.phone;
        const nextName =
          record.name && !isDefaultNumericLabel(record.name)
            ? record.name
            : m.name && !isDefaultNumericLabel(m.name)
              ? m.name
              : nextPhone
                ? `+${nextPhone}`
                : m.name;
        const nextJid = nextPhone ? `${nextPhone}@s.whatsapp.net` : m.jid;
        if (nextPhone !== m.phone || nextName !== m.name || nextJid !== m.jid || (record.lid && record.lid !== m.lid)) {
          bucket[mKey] = {
            ...m,
            jid: nextJid,
            lid: m.lid || record.lid,
            phone: nextPhone,
            name: nextName,
          };
          membersUpdated = true;
        }
      }
    }
  }

  scheduleSaveContacts();
  if (membersUpdated) {
    scheduleSaveGroupMembers();
  }
  scheduleIdentityGraphSync();
  return record;
}

function upsertGroupMemberRecord(groupJid: string, member: Partial<KnownGroupMemberRecord> & { jid: string }) {
  if (!groupJid || !member.jid) return;
  const cleanJid = member.jid.split(':')[0];
  const cleanLid = (member.lid || (isLidJid(cleanJid) ? cleanJid : '')).split(':')[0] || undefined;
  const lidDigits = extractDigits(cleanLid);

  let phone = extractPhoneDigitsOnly(member.phone) || extractPhoneDigitsOnly(isPhoneJid(cleanJid) ? cleanJid : '');
  if (!phone && lidDigits) {
    phone = lidToPhoneCache.get(lidDigits) || '';
  }
  if (phone && lidDigits) {
    lidToPhoneCache.set(lidDigits, phone);
    phoneToLidCache.set(phone, lidDigits);
  }

  const contact = findContactForIdentity({ jid: cleanJid, lid: cleanLid, phone });
  if (!phone && contact?.phone) {
    phone = contact.phone;
  }

  const bucket = (knownGroupMembers[groupJid] ||= {});
  const key = phone || (lidDigits ? `lid:${lidDigits}` : cleanJid);
  const lidFallbackKey = lidDigits ? `lid:${lidDigits}` : '';

  const existing =
    bucket[key] ||
    (lidFallbackKey && bucket[lidFallbackKey]) ||
    (lidDigits ? bucket[lidDigits] : undefined);

  // Clean up duplicate old LID-keyed entries once resolved to a real phone key
  if (phone) {
    if (lidFallbackKey && lidFallbackKey !== key && bucket[lidFallbackKey]) delete bucket[lidFallbackKey];
    if (lidDigits && lidDigits !== key && bucket[lidDigits]) delete bucket[lidDigits];
  }

  const incomingName = (member.name || '').trim();
  const contactName = (contact?.name || '').trim();
  const existingName = (existing?.name || '').trim();

  const resolvedName =
    (!isDefaultNumericLabel(contactName) ? contactName : '') ||
    (!isDefaultNumericLabel(incomingName) ? incomingName : '') ||
    (!isDefaultNumericLabel(existingName) ? existingName : '') ||
    (phone ? `+${phone}` : lidDigits ? `Member • ${lidDigits.slice(-4)}` : 'Member');

  const resolvedJid = phone
    ? `${phone}@s.whatsapp.net`
    : existing?.jid && isPhoneJid(existing.jid)
      ? existing.jid
      : cleanJid;

  bucket[key] = {
    jid: resolvedJid,
    lid: cleanLid || existing?.lid || contact?.lid,
    phone: phone || existing?.phone || '',
    name: resolvedName,
    isAdmin: member.isAdmin ?? existing?.isAdmin ?? false,
  };
  scheduleSaveGroupMembers();
}

async function resolveLidToPnDigits(sock: WASocket | null | undefined, lidJid: string): Promise<string> {
  if (!lidJid) return '';
  const lidDigits = extractDigits(lidJid);
  if (!lidDigits) return '';
  const cached = lidToPhoneCache.get(lidDigits);
  if (cached) return cached;

  const lidMapping = (
    sock as unknown as {
      signalRepository?: { lidMapping?: { getPNForLID?: (lid: string) => Promise<string | null> } };
    } | null | undefined
  )?.signalRepository?.lidMapping;

  if (lidMapping && typeof lidMapping.getPNForLID === 'function') {
    try {
      const normalizedLid = lidJid.includes('@') ? lidJid.split(':')[0] : `${lidDigits}@lid`;
      const pnRaw = await withTimeout(
        Promise.resolve(lidMapping.getPNForLID(normalizedLid)),
        350,
        'Baileys getPNForLID'
      ).catch(() => null);
      const pnDigits = extractPhoneDigitsOnly(pnRaw);
      if (pnDigits) {
        lidToPhoneCache.set(lidDigits, pnDigits);
        phoneToLidCache.set(pnDigits, lidDigits);
        return pnDigits;
      }
    } catch {
      // ignore mapping miss
    }
  }
  return '';
}

async function recordParticipantsFromMetadataAsync(
  sock: WASocket | null | undefined,
  groupJid: string,
  metadata: GroupMetadata | null | undefined
) {
  if (!groupJid || !metadata) return;
  if (metadata.subject) {
    const existingMeta = knownGroupsMeta[groupJid];
    const pCount = Array.isArray(metadata.participants)
      ? metadata.participants.length
      : existingMeta?.participantCount || 0;
    if (!existingMeta || existingMeta.name !== metadata.subject || existingMeta.participantCount !== pCount) {
      knownGroupsMeta[groupJid] = {
        jid: groupJid,
        name: metadata.subject,
        participantCount: pCount,
        updatedAt: new Date().toISOString(),
      };
      scheduleSaveGroupsMeta();
    }
  }
  if (!Array.isArray(metadata.participants)) return;
  for (const p of metadata.participants as Array<
    GroupParticipant & { lid?: string; phoneNumber?: string; notify?: string; name?: string }
  >) {
    const rawId = (p.id || '').split(':')[0];
    const rawLid = (p.lid || (isLidJid(rawId) ? rawId : '')).split(':')[0];
    const rawPhoneJid = p.phoneNumber || (isPhoneJid(rawId) ? rawId : '');
    let phoneDigits = extractPhoneDigitsOnly(rawPhoneJid);
    if (!phoneDigits && rawLid && sock) {
      phoneDigits = await resolveLidToPnDigits(sock, rawLid);
    }

    const primaryJid = phoneDigits ? `${phoneDigits}@s.whatsapp.net` : rawId;
    const rawNotify = (p.notify || p.name || '').trim();

    if (phoneDigits && (rawLid || rawNotify)) {
      upsertContactRecord({
        id: primaryJid,
        lid: rawLid || undefined,
        phoneNumber: primaryJid,
        name: p.name,
        notify: p.notify,
      });
    }

    upsertGroupMemberRecord(groupJid, {
      jid: primaryJid,
      lid: rawLid || undefined,
      phone: phoneDigits,
      name: rawNotify,
      isAdmin: p.admin === 'admin' || p.admin === 'superadmin',
    });
  }
  scheduleIdentityGraphSync();
}

async function persistConfigAsync(stampNow = true): Promise<void> {
  if (stampNow || !botConfig.configUpdatedAt) {
    botConfig.configUpdatedAt = new Date().toISOString();
  }
  saveJsonFile(CONFIG_FILE, botConfig);
  await Promise.allSettled([
    withTimeout(
      adminSaveDocument('bot_settings', 'primary', {
        ownerId: activeCloudOwnerId,
        ...botConfig,
      }),
      2_500,
      'Firestore settings write'
    ),
    withTimeout(
      pgSaveSettings(activeCloudOwnerId, botConfig as unknown as Record<string, unknown>),
      2_500,
      'Postgres settings write'
    ),
  ]);
}

function persistConfig(stampNow = true) {
  if (stampNow || !botConfig.configUpdatedAt) {
    botConfig.configUpdatedAt = new Date().toISOString();
  }
  saveJsonFile(CONFIG_FILE, botConfig);
  void adminSaveDocument('bot_settings', 'primary', {
    ownerId: activeCloudOwnerId,
    ...botConfig,
  });
  void pgSaveSettings(activeCloudOwnerId, botConfig as unknown as Record<string, unknown>);
}

function findMatchingStoryWhitelistContact(params: {
  jids?: Array<string | undefined | null>;
  phone?: string;
  names?: Array<string | undefined | null>;
}): StoryWhitelistContact | null {
  const allowed = (botConfig.storyAllowedContacts || []).filter((c) => c.enabled !== false);
  if (allowed.length === 0) return null;

  const candidateJids = new Set(
    (params.jids || [])
      .map((j) => (j || '').split(':')[0].trim().toLowerCase())
      .filter(Boolean)
  );
  const candidatePhone = normalizePhoneForWa(params.phone);
  const candidateNames = (params.names || [])
    .map((n) => (n || '').trim().toLowerCase())
    .filter((n) => n.length >= 2 && !isDefaultNumericLabel(n));

  for (const entry of allowed) {
    const entryJid = (entry.jid || '').split(':')[0].trim().toLowerCase();
    if (entryJid && candidateJids.has(entryJid)) {
      return entry;
    }

    const entryPhone = normalizePhoneForWa(entry.phone || entry.jid);
    if (entryPhone && candidatePhone) {
      if (
        entryPhone === candidatePhone ||
        (entryPhone.length >= 10 && candidatePhone.length >= 10 && entryPhone.slice(-10) === candidatePhone.slice(-10))
      ) {
        return entry;
      }
    }

    const entryName = (entry.name || '').trim().toLowerCase();
    if (entryName.length >= 2 && !isDefaultNumericLabel(entryName)) {
      for (const n of candidateNames) {
        if (
          n === entryName ||
          (entryName.length >= 3 && (n.includes(entryName) || entryName.includes(n)))
        ) {
          return entry;
        }
      }
    }
  }

  return null;
}

function findMatchingContactPolicy(params: {
  jids?: Array<string | undefined | null>;
  phone?: string;
  names?: Array<string | undefined | null>;
}): ContactPolicyEntry | null {
  const list = (botConfig.contactPolicies || []).filter((p) => p.mode && p.mode !== 'normal');
  if (list.length === 0) return null;

  const candidateJids = new Set(
    (params.jids || [])
      .map((j) => (j || '').split(':')[0].trim().toLowerCase())
      .filter(Boolean)
  );
  const candidatePhone = normalizePhoneForWa(params.phone);
  const candidateNames = (params.names || [])
    .map((n) => (n || '').trim().toLowerCase())
    .filter((n) => n.length >= 2 && !isDefaultNumericLabel(n));

  for (const entry of list) {
    const entryJid = (entry.jid || '').split(':')[0].trim().toLowerCase();
    if (entryJid && candidateJids.has(entryJid)) return entry;

    const entryPhone = normalizePhoneForWa(entry.phone || entry.jid);
    if (entryPhone && candidatePhone) {
      if (
        entryPhone === candidatePhone ||
        (entryPhone.length >= 10 && candidatePhone.length >= 10 && entryPhone.slice(-10) === candidatePhone.slice(-10))
      ) {
        return entry;
      }
    }

    const entryName = (entry.name || '').trim().toLowerCase();
    if (entryName.length >= 2 && !isDefaultNumericLabel(entryName)) {
      for (const n of candidateNames) {
        if (n === entryName || (entryName.length >= 3 && (n.includes(entryName) || entryName.includes(n)))) {
          return entry;
        }
      }
    }
  }
  return null;
}

function recordSelfChatTurn(turn: Omit<SelfChatTurnItem, 'id' | 'timestamp'>) {
  const nowIso = new Date().toISOString();
  const redactedText = redactSecretsInText(turn.text);
  const entry: SelfChatTurnItem = {
    id: `sct_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
    timestamp: nowIso,
    ...turn,
    text: redactedText,
  };
  selfChatHistory.push(entry);
  if (selfChatHistory.length > 50) {
    selfChatHistory = selfChatHistory.slice(-50);
  }
  saveJsonFileAsync(SELF_CHAT_FILE, selfChatHistory);

  // Persist Self-Chat permanently across container restarts (PostgreSQL + Firestore Admin)
  const pgText = entry.actionSummary ? `${redactedText} [${entry.actionSummary}]` : redactedText;
  void pgSaveChatMemory(
    activeCloudOwnerId,
    {
      chatId: '__self_chat__',
      contactJid: '__self_chat__',
      contactName: 'Self-Chat Copilot',
      detectedDistrict: 'Standard',
      lastSummary: '',
      turns: [],
      updatedAt: nowIso,
    },
    [
      {
        role: entry.role === 'owner' ? 'user' : 'assistant',
        text: pgText,
        timestamp: nowIso,
      },
    ]
  );
  void adminSaveDocument('bot_settings', 'self_chat_history', {
    ownerId: activeCloudOwnerId,
    turns: selfChatHistory.slice(-50),
    updatedAt: nowIso,
  });
}

function applyCustomPromptHintToInsight(insight: MediaInsight, customPrompt: string): MediaInsight {
  const hint = customPrompt.trim();
  if (!hint) return insight;
  if (/(প্রশংসা|সুন্দর|হ্যান্ডসাম|কিউট|মাশাআল্লাহ|ভালোবাস|লাভ|praise|compliment|cute|love|crush)/iu.test(hint)) {
    return {
      ...insight,
      sentiment: insight.kind === 'photo' || insight.kind === 'video' ? 'praise_portrait' : 'affection_like',
      recommendedReaction: insight.kind === 'photo' ? '😍' : '❤️',
    };
  }
  if (/(ফানি|হাসি|মজা|রোস্ট|funny|roast|joke|meme)/iu.test(hint)) {
    return {
      ...insight,
      sentiment: 'funny_laugh',
      recommendedReaction: '😂',
    };
  }
  if (/(যুক্তি|তর্ক|বুদ্ধি|logic|debate|question)/iu.test(hint)) {
    return {
      ...insight,
      sentiment: 'logical_debate',
      recommendedReaction: '🤔',
    };
  }
  if (/(সমালোচনা|খারাপ|বাজে|critique|roast bad)/iu.test(hint)) {
    return {
      ...insight,
      sentiment: 'bad_critique',
      recommendedReaction: '👀',
    };
  }
  return insight;
}

function collectDirectoryContacts(): Array<{ jid: string; lid?: string; phone: string; name: string; saved?: boolean }> {
  const byKey = new Map<string, { jid: string; lid?: string; phone: string; name: string; saved?: boolean }>();

  const upsert = (item: { jid?: string; lid?: string; phone?: string; name?: string; saved?: boolean }) => {
    const rawJid = (item.jid || '').split(':')[0].trim();
    if (rawJid.endsWith('@g.us') || rawJid.endsWith('@broadcast')) return;
    const phone = normalizePhoneForWa(item.phone || (isPhoneJid(rawJid) ? rawJid : ''));
    const lid = item.lid ? item.lid.split(':')[0] : isLidJid(rawJid) ? rawJid : undefined;
    const jid = phone ? `${phone}@s.whatsapp.net` : rawJid;
    if (!jid) return;

    const key = phone ? `pn:${phone}` : `jid:${jid}`;
    const existing = byKey.get(key);
    const cleanName = (item.name || '').trim();
    const resolvedName =
      cleanName && !isDefaultNumericLabel(cleanName)
        ? cleanName
        : existing?.name && !isDefaultNumericLabel(existing.name)
          ? existing.name
          : phone
            ? `+${phone}`
            : lid
              ? `Member • ${extractDigits(lid).slice(-4)}`
              : jid.split('@')[0];

    byKey.set(key, {
      jid,
      lid: lid || existing?.lid,
      phone: phone || existing?.phone || '',
      name: resolvedName,
      saved: Boolean(item.saved || existing?.saved),
    });
  };

  for (const c of Object.values(knownContacts)) {
    upsert(c);
  }
  for (const bucket of Object.values(knownGroupMembers)) {
    for (const m of Object.values(bucket)) {
      upsert(m);
    }
  }
  for (const mem of Object.values(chatMemories)) {
    if (
      mem.contactJid &&
      mem.chatId !== '__self_chat__' &&
      !mem.contactJid.endsWith('@g.us') &&
      !mem.contactJid.endsWith('@broadcast')
    ) {
      upsert({
        jid: mem.contactJid,
        phone: extractPhoneDigitsOnly(mem.contactJid),
        name: mem.contactName,
      });
    }
  }

  return Array.from(byKey.values())
    .sort((a, b) => a.name.localeCompare(b.name))
    .slice(0, 600);
}

function isGroupAntilinkEnabled(groupJid: string): boolean {
  if (!groupJid || groupJid === '__all__') return false;
  const val = botConfig.antilinkGroups?.[groupJid];
  if (val === true) return true;
  if (val === false) return false;
  return botConfig.antilinkGroups?.['__all__'] === true;
}

function isGroupAiEnabledForGroup(groupJid: string): boolean {
  if (!groupJid || groupJid === '__all__' || !botConfig.groupAiEnabled) return false;
  const val = botConfig.groupAiGroups?.[groupJid];
  if (val === true) return true;
  if (val === false) return false;
  return botConfig.groupAiGroups?.['__all__'] === true;
}

function collectAllKnownGroupSummaries(): Array<{ jid: string; name: string }> {
  const byJid = new Map<string, string>();
  const add = (jid: string, name?: string) => {
    if (!jid || !jid.endsWith('@g.us')) return;
    const metaName = knownGroupsMeta[jid]?.name;
    const memName = chatMemories[sanitizeId(jid)]?.contactName;
    const best =
      (name && name !== jid ? name : '') ||
      (metaName && metaName !== jid ? metaName : '') ||
      (memName && memName !== jid ? memName : '') ||
      byJid.get(jid) ||
      jid;
    byJid.set(jid, best);
  };
  for (const meta of Object.values(knownGroupsMeta)) add(meta.jid, meta.name);
  for (const jid of Object.keys(botConfig.antilinkGroups || {})) add(jid);
  for (const jid of Object.keys(botConfig.groupAiGroups || {})) add(jid);
  for (const jid of Object.keys(botConfig.groupDirectives || {})) add(jid);
  for (const jid of Object.keys(knownGroupMembers || {})) add(jid);
  for (const mem of Object.values(chatMemories)) {
    if (mem.contactJid?.endsWith('@g.us')) add(mem.contactJid, mem.contactName);
  }
  return Array.from(byJid.entries()).map(([jid, name]) => ({ jid, name }));
}

let directoryScanInFlight: Promise<{ contactsCount: number; groupsCount: number; lidMappingsCount: number }> | null = null;
async function runRealtimeDirectoryScan(
  sock: WASocket | null | undefined,
  reason = 'manual'
): Promise<{ contactsCount: number; groupsCount: number; lidMappingsCount: number }> {
  if (directoryScanInFlight) return directoryScanInFlight;
  directoryScanInFlight = (async () => {
    let groupsScanned = 0;
    let lidsResolved = 0;

    if (sock && botStatus === 'connected') {
      try {
        const participating = await withTimeout(
          sock.groupFetchAllParticipating(),
          12_000,
          'Real-time participating groups scan'
        );
        for (const [jid, meta] of Object.entries(participating || {})) {
          groupsScanned += 1;
          await recordParticipantsFromMetadataAsync(sock, jid, meta);
        }
      } catch (err) {
        pushLog('cloud', 'Directory Scan', `Group scan skipped (${reason}): ${(err as Error).message.slice(0, 90)}`, 'info');
      }

      // Attempt to resolve any LID-only contacts/members without a phone via Baileys signalRepository
      for (const rec of Object.values(knownContacts)) {
        if (rec.lid && !rec.phone) {
          const pn = await resolveLidToPnDigits(sock, rec.lid);
          if (pn) {
            lidsResolved += 1;
            upsertContactRecord({ id: `${pn}@s.whatsapp.net`, lid: rec.lid, phoneNumber: pn, name: rec.name, saved: rec.saved });
          }
        }
      }
      for (const [gJid, bucket] of Object.entries(knownGroupMembers)) {
        for (const m of Object.values(bucket)) {
          if (m.lid && !m.phone) {
            const pn = await resolveLidToPnDigits(sock, m.lid);
            if (pn) {
              lidsResolved += 1;
              upsertGroupMemberRecord(gJid, {
                jid: `${pn}@s.whatsapp.net`,
                lid: m.lid,
                phone: pn,
                name: m.name,
                isAdmin: m.isAdmin,
              });
            }
          }
        }
      }
    }

    const contacts = collectDirectoryContacts();
    const groups = collectAllKnownGroupSummaries();
    adaptiveEngine.syncIdentityDirectory(contacts, groups);

    saveJsonFileAsync(CONTACTS_FILE, knownContacts);
    saveJsonFileAsync(GROUPS_META_FILE, knownGroupsMeta);
    saveJsonFileAsync(GROUP_MEMBERS_FILE, knownGroupMembers);

    void adminSaveDocument('bot_settings', 'directory_snapshot', {
      ownerId: activeCloudOwnerId,
      contacts: contacts.slice(0, 350),
      groups: groups.slice(0, 150),
      updatedAt: new Date().toISOString(),
    });

    pushLog(
      'cloud',
      'Directory Scan',
      `Synced ${contacts.length} contacts, ${groups.length} groups (${groupsScanned} live, ${lidsResolved} LID->PN) [${reason}].`,
      'success'
    );
    return {
      contactsCount: contacts.length,
      groupsCount: groups.length,
      lidMappingsCount: lidToPhoneCache.size,
    };
  })().finally(() => {
    directoryScanInFlight = null;
  });
  return directoryScanInFlight;
}

async function saveUnsavedContactAndStartChat(params: {
  phoneOrQuery: string;
  name?: string;
  startLongChat?: boolean;
  initialMessage?: string;
  note?: string;
}): Promise<{
  ok: boolean;
  name: string;
  phone: string;
  jid: string;
  lid?: string;
  verifiedOnWa: boolean;
  sentInitial: boolean;
  startedLongChat: boolean;
  message: string;
}> {
  const cleanPhone = normalizePhoneForWa(params.phoneOrQuery);
  if (!cleanPhone || cleanPhone.length < 8) {
    return {
      ok: false,
      name: params.name || '',
      phone: '',
      jid: '',
      verifiedOnWa: false,
      sentInitial: false,
      startedLongChat: false,
      message: '⚠️ সঠিক ফোন নাম্বার দিন (যেমন `01712345678` বা `+8801712345678`)।',
    };
  }

  let verifiedOnWa = false;
  let canonicalJid = `${cleanPhone}@s.whatsapp.net`;
  let resolvedLid: string | undefined = phoneToLidCache.get(cleanPhone)
    ? `${phoneToLidCache.get(cleanPhone)}@lid`
    : undefined;

  if (currentSocket && botStatus === 'connected') {
    try {
      const checkRes = await withTimeout(
        currentSocket.onWhatsApp(`${cleanPhone}@s.whatsapp.net`),
        5_000,
        'WhatsApp onWhatsApp verify'
      );
      const hit = Array.isArray(checkRes) ? checkRes[0] : undefined;
      if (hit?.exists) {
        verifiedOnWa = true;
        if (hit.jid) canonicalJid = jidNormalizedUser(hit.jid);
        const maybeLid = (hit as { lid?: string }).lid;
        if (maybeLid && isLidJid(maybeLid)) {
          resolvedLid = maybeLid.split(':')[0];
        }
      }
    } catch {
      // non-fatal if verification times out; still save contact locally
    }
  }

  const cleanName = (params.name || '').trim().slice(0, 80);
  const existing = findContactForIdentity({ jid: canonicalJid, lid: resolvedLid, phone: cleanPhone });
  const displayName =
    (cleanName && !isDefaultNumericLabel(cleanName) ? cleanName : '') ||
    (existing?.name && !isDefaultNumericLabel(existing.name) ? existing.name : '') ||
    `+${cleanPhone}`;

  upsertContactRecord({
    id: canonicalJid,
    lid: resolvedLid,
    phoneNumber: cleanPhone,
    name: displayName,
    saved: true,
  });

  let startedLongChat = false;
  if (params.startLongChat) {
    const nextPolicies = normalizeContactPolicies([
      ...(botConfig.contactPolicies || []).filter(
        (p) => normalizePhoneForWa(p.phone || p.jid).slice(-10) !== cleanPhone.slice(-10)
      ),
      {
        id: sanitizeId(`cpol_save_${cleanPhone}`),
        name: displayName,
        phone: cleanPhone,
        jid: canonicalJid,
        mode: 'long_engage' as ContactPolicyMode,
        note: (params.note || 'Unsaved number saved for long-term natural autonomous chat').slice(0, 220),
        updatedAt: new Date().toISOString(),
      },
    ]);
    botConfig = normalizeConfig({
      ...botConfig,
      contactPolicies: nextPolicies,
      configUpdatedAt: new Date().toISOString(),
    });
    persistConfig(true);
    startedLongChat = true;
  }

  let sentInitial = false;
  const openerText = (params.initialMessage || '').trim();
  if (openerText && currentSocket && botStatus === 'connected') {
    try {
      const sent = await sendTrackedMessage(
        currentSocket,
        canonicalJid,
        { text: openerText },
        { bypassHarnessApproval: true }
      );
      if (sent) {
        dailyReplyCount += 1;
        sentInitial = true;
      }
      await recordZeroTokenMediaExchange({
        chatJid: canonicalJid,
        displayName,
        isGroup: false,
        incomingSummary: '[Owner Initiated New Contact]',
        replyText: openerText,
      });
    } catch (err) {
      pushLog('autoreply', displayName, `Initial SMS send failed: ${(err as Error).message}`, 'error');
    }
  }

  adaptiveEngine.syncIdentityDirectory(collectDirectoryContacts(), collectAllKnownGroupSummaries());
  const statusLine = [
    `✅ *কন্টাক্ট সেভ সম্পন্ন!*`,
    `• নাম: *${displayName}*`,
    `• ফোন: *+${cleanPhone}*`,
    `• WhatsApp JID: \`${canonicalJid}\`${resolvedLid ? `\n• LID: \`${resolvedLid}\`` : ''}`,
    `• WhatsApp ভেরিফিকেশন: *${verifiedOnWa ? 'Active on WhatsApp' : botStatus === 'connected' ? 'Saved (Unverified)' : 'Saved Locally'}*`,
    ...(startedLongChat ? ['• অটোনোমাস চ্যাট মোড: *Long-Term Engage ON* (প্রতি উত্তরে আন্তরিকভাবে দীর্ঘ কথা এগিয়ে নেবে)'] : []),
    ...(sentInitial ? [`• প্রথম মেসেজ পাঠানো হয়েছে: "${openerText}"`] : []),
  ].join('\n');

  return {
    ok: true,
    name: displayName,
    phone: cleanPhone,
    jid: canonicalJid,
    lid: resolvedLid,
    verifiedOnWa,
    sentInitial,
    startedLongChat,
    message: statusLine,
  };
}

function persistDictionary() {
  if (dictionaryEntries.length > MAX_RAM_DICTIONARY_ITEMS) {
    dictionaryEntries = dictionaryEntries.slice(0, MAX_RAM_DICTIONARY_ITEMS);
  }
  saveJsonFileAsync(DICTIONARY_FILE, dictionaryEntries);
}

async function resolveRelevantDictionaryForText(incomingText: string): Promise<DictionaryEntry[]> {
  const localMatches = findRelevantDictionaryEntries(incomingText, dictionaryEntries);
  if (!isPostgresConfigured()) {
    return localMatches;
  }

  const pgMatches = await withTimeout(
    pgFindRelevantDictionaryEntries(incomingText, 8),
    350,
    'Postgres dictionary lookup'
  ).catch(() => [] as DictionaryEntry[]);

  if (pgMatches.length === 0) return localMatches;

  const merged: DictionaryEntry[] = [];
  const seen = new Set<string>();
  for (const item of [...pgMatches, ...localMatches]) {
    const key = item.term.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    merged.push(item);
    if (merged.length >= 10) break;
  }
  return merged;
}

function persistMemories() {
  saveJsonFileAsync(MEMORIES_FILE, chatMemories);
}

function persistNotes() {
  saveJsonFileAsync(NOTES_FILE, inboxNotes);
}

const eventLogs: BotLogEntry[] = [];
const groupMetadataCache = new Map<string, { metadata: GroupMetadata; expiresAt: number }>();
const autoReplyCooldowns = new Map<string, number>();
const autoChatDynamicCooldownMs = new Map<string, { ms: number; updatedAt: number }>();
const storyReplyCooldowns = new Map<string, number>();
const processedStoryIds = new Set<string>();
const ownerTakeoverUntil = new Map<string, number>();
const latestInboundSeqByJid = new Map<string, number>();
const groupDiagnosticNoticeAt = new Map<string, number>();
const botSentMessageIds = new Set<string>();
const summaryRefreshInFlight = new Set<string>();
const lastSummaryRefreshAt = new Map<string, number>();

function bumpInboundSeq(jids: Array<string | undefined | null>): number {
  let maxSeq = 0;
  for (const jid of jids) {
    if (!jid) continue;
    const clean = jid.split(':')[0];
    const next = (latestInboundSeqByJid.get(clean) || 0) + 1;
    latestInboundSeqByJid.set(clean, next);
    if (next > maxSeq) maxSeq = next;
  }
  return maxSeq;
}

function pushThrottledGroupDiag(
  key: string,
  intervalMs: number,
  actor: string,
  summary: string,
  outcome: 'info' | 'blocked' = 'info'
) {
  const now = Date.now();
  const prev = groupDiagnosticNoticeAt.get(key) || 0;
  if (now - prev >= intervalMs) {
    groupDiagnosticNoticeAt.set(key, now);
    pushLog('autoreply', actor, summary, outcome);
  }
}

function recordMediaStoryFeedItem(entry: Omit<MediaStoryFeedItem, 'id' | 'timestamp' | 'tokensUsedForRead'>) {
  const item: MediaStoryFeedItem = {
    id: `media_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
    timestamp: new Date().toISOString(),
    tokensUsedForRead: 0,
    ...entry,
  };
  recentMediaStories.unshift(item);
  if (recentMediaStories.length > 60) {
    recentMediaStories.length = 60;
  }
  saveJsonFileAsync(STORIES_FILE, recentMediaStories);
}

const chatReplyQueues = new Map<string, Promise<void>>();
const MAX_CONCURRENT_REPLIES = 12;
let activeReplyWorkers = 0;
const replySlotWaiters: Array<() => void> = [];

let dailyReplyDate = new Date().toISOString().slice(0, 10);
let dailyReplyCount = 0;
let isShuttingDown = false;
let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
let credsBackupTimer: ReturnType<typeof setTimeout> | null = null;

function sleep(ms: number) {
  return new Promise<void>((resolve) => setTimeout(resolve, ms));
}

function withTimeout<T>(promise: Promise<T>, timeoutMs: number, label: string): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeoutPromise = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(`${label} timed out after ${timeoutMs}ms`)), timeoutMs);
  });
  return Promise.race([promise, timeoutPromise]).finally(() => {
    if (timer) clearTimeout(timer);
  });
}

async function acquireReplySlot(): Promise<void> {
  if (activeReplyWorkers < MAX_CONCURRENT_REPLIES) {
    activeReplyWorkers += 1;
    return;
  }
  await new Promise<void>((resolve) => {
    replySlotWaiters.push(resolve);
  });
  activeReplyWorkers += 1;
}

function releaseReplySlot() {
  activeReplyWorkers = Math.max(0, activeReplyWorkers - 1);
  const next = replySlotWaiters.shift();
  if (next) next();
}

function getDailyReplyStats() {
  const today = new Date().toISOString().slice(0, 10);
  if (dailyReplyDate !== today) {
    dailyReplyDate = today;
    dailyReplyCount = 0;
  }
  return {
    date: dailyReplyDate,
    count: dailyReplyCount,
    limit: botConfig.dailyReplyLimit,
  };
}

function getActiveTakeovers() {
  const now = Date.now();
  const active: Array<{ jid: string; phone: string; remainingMs: number; resumeAt: string }> = [];
  for (const [jid, until] of ownerTakeoverUntil.entries()) {
    if (until > now) {
      active.push({
        jid,
        phone: extractDigits(jid) || jid,
        remainingMs: until - now,
        resumeAt: new Date(until).toISOString(),
      });
    } else {
      ownerTakeoverUntil.delete(jid);
    }
  }
  return active;
}

async function sendSafeReaction(
  sock: WASocket,
  targetJid: string,
  msgKey: WAMessage['key'],
  emoji: string,
  statusJidList?: string[]
): Promise<boolean> {
  if (!emoji || !targetJid || !msgKey?.id) return false;
  try {
    const cleanStatusJids =
      targetJid === 'status@broadcast' && Array.isArray(statusJidList)
        ? [...new Set(statusJidList.map((j) => (j || '').trim()).filter(Boolean))]
        : undefined;
    const options =
      cleanStatusJids && cleanStatusJids.length > 0 ? { statusJidList: cleanStatusJids } : undefined;
    await sock.sendMessage(targetJid, { react: { text: emoji, key: msgKey } }, options);
    return true;
  } catch (err) {
    pushLog(
      'autoreply',
      targetJid,
      `Reaction (${emoji}) failed: ${(err as Error).message || String(err)}`,
      'error'
    );
    return false;
  }
}

async function waitReplyDelayIfConfigured(
  sock: WASocket,
  chatJid: string,
  delayMs: number
): Promise<boolean> {
  const clamped = Math.max(0, Math.min(120_000, Math.round(delayMs || 0)));
  if (clamped <= 0) return true;
  if (botConfig.humanTypingEnabled) {
    void sock.sendPresenceUpdate('composing', chatJid).catch(() => {});
  }
  const deadline = Date.now() + clamped;
  while (Date.now() < deadline) {
    if (isShuttingDown || currentSocket !== sock) return false;
    if (Date.now() < (ownerTakeoverUntil.get(chatJid) || 0)) return false;
    await sleep(Math.min(2000, deadline - Date.now()));
  }
  return !isShuttingDown && currentSocket === sock && Date.now() >= (ownerTakeoverUntil.get(chatJid) || 0);
}

function resolveGroupMemberTarget(
  meta: { participants?: Array<{ id?: string; phoneNumber?: string; admin?: string | null }> },
  groupJid: string,
  targetPhoneOrName: string
): { targetJid: string; label: string; isAdmin: boolean } {
  const raw = (targetPhoneOrName || '').trim();
  const qDigits = normalizePhoneForWa(raw);
  const qSuffix = qDigits.length >= 7 ? qDigits.slice(-10) : '';
  const qLower = raw.toLowerCase();

  const cachedMembers = Object.values(knownGroupMembers[groupJid] || {});
  const cachedMatch = cachedMembers.find(
    (m) =>
      (qSuffix && normalizePhoneForWa(m.phone || m.jid).slice(-10) === qSuffix) ||
      (qLower.length >= 2 && m.name && m.name.toLowerCase().includes(qLower))
  );

  const participants = meta.participants || [];
  const matchedParticipant = participants.find((p) => {
    const pId = (p.id || '').toLowerCase();
    const pPn = normalizePhoneForWa(p.phoneNumber || p.id);
    const pSfx = pPn.length >= 7 ? pPn.slice(-10) : '';
    if (qSuffix && pSfx && pSfx === qSuffix) return true;
    if (
      cachedMatch &&
      (pId === (cachedMatch.jid || '').toLowerCase() ||
        (cachedMatch.lid && pId === cachedMatch.lid.toLowerCase()))
    ) {
      return true;
    }
    if (qSuffix && extractDigits(p.id).slice(-10) === qSuffix) return true;
    return false;
  });

  const targetJid =
    matchedParticipant?.id ||
    cachedMatch?.lid ||
    cachedMatch?.jid ||
    (qDigits ? `${qDigits}@s.whatsapp.net` : '');
  const isAdmin =
    matchedParticipant?.admin === 'admin' || matchedParticipant?.admin === 'superadmin';
  const label = cachedMatch?.name || (qDigits ? `+${qDigits}` : raw);
  return { targetJid, label, isAdmin };
}

async function executeGroupModerationAction(
  sock: WASocket | null,
  params: {
    action: GroupModActionType;
    groupJid: string;
    groupName: string;
    targetPhoneOrName?: string;
    extraText?: string;
  }
): Promise<{ ok: boolean; message: string }> {
  const { action, groupJid, groupName, targetPhoneOrName = '', extraText = '' } = params;
  const isAllGroups = groupJid === '__all__';
  const allGroups = isAllGroups ? collectAllKnownGroupSummaries() : [];

  if (action === 'group_summary') {
    return { ok: true, message: harnessSuite.getGroupSummary(groupJid).summaryText };
  }
  if (action === 'antilink_on') {
    if (isAllGroups) {
      botConfig.antilinkGroups['__all__'] = true;
      for (const g of allGroups) botConfig.antilinkGroups[g.jid] = true;
      persistConfig(true);
      return { ok: true, message: `🛡️ *সব গ্রুপে (${allGroups.length}টি পরিচিত + নতুন)* Anti-Link *ON* করা হয়েছে।` };
    }
    botConfig.antilinkGroups[groupJid] = true;
    persistConfig(true);
    return { ok: true, message: `🛡️ *${groupName}* গ্রুপে *Anti-Link ON* করা হয়েছে।` };
  }
  if (action === 'antilink_off') {
    if (isAllGroups) {
      botConfig.antilinkGroups['__all__'] = false;
      for (const g of allGroups) botConfig.antilinkGroups[g.jid] = false;
      persistConfig(true);
      return { ok: true, message: `🛑 *সব গ্রুপে* Anti-Link *OFF* করা হয়েছে।` };
    }
    botConfig.antilinkGroups[groupJid] = false;
    persistConfig(true);
    return { ok: true, message: `🛑 *${groupName}* গ্রুপে *Anti-Link OFF* করা হয়েছে।` };
  }
  if (action === 'antisticker_on') {
    if (isAllGroups) {
      realtimeHub.setAntiStickerAll(true, allGroups.map((g) => g.jid));
      return { ok: true, message: `🛡️ *সব গ্রুপে (${allGroups.length}টি পরিচিত + নতুন)* Anti-Sticker *ON* করা হয়েছে।` };
    }
    realtimeHub.setAntiSticker(groupJid, true);
    return { ok: true, message: `🛡️ *${groupName}* গ্রুপে *Anti-Sticker ON* করা হয়েছে।` };
  }
  if (action === 'antisticker_off') {
    if (isAllGroups) {
      realtimeHub.setAntiStickerAll(false, allGroups.map((g) => g.jid));
      return { ok: true, message: `🛑 *সব গ্রুপে* Anti-Sticker *OFF* করা হয়েছে।` };
    }
    realtimeHub.setAntiSticker(groupJid, false);
    return { ok: true, message: `🛑 *${groupName}* গ্রুপে *Anti-Sticker OFF* করা হয়েছে।` };
  }
  if (action === 'antibad_on') {
    if (isAllGroups) {
      realtimeHub.setAntiBadWordAll(true, allGroups.map((g) => g.jid));
      return { ok: true, message: `🛡️ *সব গ্রুপে (${allGroups.length}টি পরিচিত + নতুন)* Anti-BadWord *ON* করা হয়েছে (3 ওয়ার্নিংয়ে অটো-কিক)।` };
    }
    realtimeHub.setAntiBadWord(groupJid, true);
    return { ok: true, message: `🛡️ *${groupName}* গ্রুপে *Anti-BadWord ON* করা হয়েছে (3 ওয়ার্নিংয়ে অটো-কিক)।` };
  }
  if (action === 'antibad_off') {
    if (isAllGroups) {
      realtimeHub.setAntiBadWordAll(false, allGroups.map((g) => g.jid));
      return { ok: true, message: `🛑 *সব গ্রুপে* Anti-BadWord *OFF* করা হয়েছে।` };
    }
    realtimeHub.setAntiBadWord(groupJid, false);
    return { ok: true, message: `🛑 *${groupName}* গ্রুপে *Anti-BadWord OFF* করা হয়েছে।` };
  }
  if (action === 'groupai_on') {
    botConfig.groupAiEnabled = true;
    if (isAllGroups) {
      botConfig.groupAiGroups['__all__'] = true;
      for (const g of allGroups) botConfig.groupAiGroups[g.jid] = true;
      persistConfig(true);
      return { ok: true, message: `🤖 *সব গ্রুপে (${allGroups.length}টি পরিচিত + নতুন)* Group AI Clone *ON* করা হয়েছে।` };
    }
    botConfig.groupAiGroups[groupJid] = true;
    persistConfig(true);
    return { ok: true, message: `🤖 *${groupName}* গ্রুপে *Group AI Clone ON* করা হয়েছে।` };
  }
  if (action === 'groupai_off') {
    if (isAllGroups) {
      botConfig.groupAiGroups['__all__'] = false;
      for (const g of allGroups) botConfig.groupAiGroups[g.jid] = false;
      persistConfig(true);
      return { ok: true, message: `🛑 *সব গ্রুপে* Group AI Clone *OFF* করা হয়েছে।` };
    }
    botConfig.groupAiGroups[groupJid] = false;
    persistConfig(true);
    return { ok: true, message: `🛑 *${groupName}* গ্রুপে *Group AI Clone OFF* করা হয়েছে।` };
  }
  if (action === 'group_rule') {
    if (isAllGroups) {
      return { ok: false, message: '⚠️ কাস্টম রুল সেট করতে নির্দিষ্ট একটি গ্রুপের নাম বলুন।' };
    }
    realtimeHub.setGroupCustomRule(groupJid, extraText || targetPhoneOrName);
    return {
      ok: true,
      message: (extraText || targetPhoneOrName).trim()
        ? `📜 *${groupName}* গ্রুপের কাস্টম রুল সেভ করা হয়েছে।`
        : `🧹 *${groupName}* গ্রুপের কাস্টম রুল ক্লিয়ার করা হয়েছে।`,
    };
  }

  if (!sock || botStatus !== 'connected') {
    return { ok: false, message: '⚠️ WhatsApp কানেক্টেড নেই।' };
  }

  if (isAllGroups && (action === 'mute_lock' || action === 'unmute_unlock')) {
    let changedCount = 0;
    for (const g of allGroups.slice(0, 25)) {
      try {
        const meta = await getCachedGroupMetadata(sock, g.jid);
        const botIsAdm = isParticipantAdmin(meta, sock.user?.id, (sock.user as { lid?: string } | undefined)?.lid);
        if (!botIsAdm) continue;
        await sock.groupSettingUpdate(g.jid, action === 'mute_lock' ? 'announcement' : 'not_announcement');
        changedCount += 1;
      } catch {
        // skip groups where permission failed
      }
    }
    return {
      ok: changedCount > 0,
      message:
        changedCount > 0
          ? `${action === 'mute_lock' ? '🔒' : '🔓'} মোট *${changedCount}টি* অ্যাডমিন গ্রুপ ${action === 'mute_lock' ? 'লক' : 'আনলক'} করা হয়েছে।`
          : '⛔ কোনো গ্রুপেই বট অ্যাডমিন না থাকায় লক/আনলক করা যায়নি।',
    };
  }
  if (isAllGroups) {
    return { ok: false, message: '⚠️ এই অ্যাকশনের জন্য নির্দিষ্ট একটি গ্রুপের নাম বলুন।' };
  }

  try {
    const meta = await getCachedGroupMetadata(sock, groupJid);
    const subject = meta.subject || groupName;

    if (action === 'tagall' || action === 'hidetag') {
      const mentions = (meta.participants || []).map((p) => p.id).filter(Boolean);
      const body = extraText.trim() || 'সবাই একটু খেয়াল করুন!';
      const outText =
        action === 'tagall'
          ? `📢 *${body}*\n\n${mentions.slice(0, 60).map((j) => `@${j.split('@')[0]}`).join(' ')}`
          : body;
      const sent = await sendTrackedMessage(
        sock,
        groupJid,
        { text: outText, mentions },
        { bypassHarnessApproval: true }
      );
      if (!sent) {
        return { ok: false, message: `⚠️ *${subject}* গ্রুপে মেনশন পাঠানো যায়নি।` };
      }
      return { ok: true, message: `✅ *${subject}* গ্রুপে ${mentions.length} জনকে ${action === 'tagall' ? 'TagAll' : 'HideTag'} করা হয়েছে।` };
    }

    const botIsAdmin = isParticipantAdmin(
      meta,
      sock.user?.id,
      (sock.user as { lid?: string } | undefined)?.lid
    );

    if (action === 'mute_lock') {
      if (!botIsAdmin) return { ok: false, message: `⛔ বট "${subject}" গ্রুপে অ্যাডমিন নয়।` };
      await sock.groupSettingUpdate(groupJid, 'announcement');
      return { ok: true, message: `🔒 *${subject}* গ্রুপ লক (শুধু অ্যাডমিন) করা হয়েছে।` };
    }
    if (action === 'unmute_unlock') {
      if (!botIsAdmin) return { ok: false, message: `⛔ বট "${subject}" গ্রুপে অ্যাডমিন নয়।` };
      await sock.groupSettingUpdate(groupJid, 'not_announcement');
      return { ok: true, message: `🔓 *${subject}* গ্রুপ আনলক (সবার জন্য) করা হয়েছে।` };
    }

    const resolved = resolveGroupMemberTarget(meta, groupJid, targetPhoneOrName);
    if (!resolved.targetJid) {
      return { ok: false, message: `⚠️ "${targetPhoneOrName}"-কে *${subject}* গ্রুপে পাওয়া যায়নি।` };
    }

    if (action === 'warn') {
      const count = realtimeHub.incrementWarning(groupJid, resolved.targetJid);
      if (count >= 3 && botIsAdmin && !resolved.isAdmin) {
        await sock.groupParticipantsUpdate(groupJid, [resolved.targetJid], 'remove');
        realtimeHub.resetWarning(groupJid, resolved.targetJid);
        pushLog('antilink', subject, `Auto-kicked ${resolved.label} after 3/3 warnings`, 'blocked');
        return { ok: true, message: `🚫 *${resolved.label}* ৩/৩ ওয়ার্নিং পূর্ণ করায় *${subject}* থেকে অটো-কিক করা হয়েছে!` };
      }
      return { ok: true, message: `⚠️ *${resolved.label}*-কে ওয়ার্নিং দেওয়া হয়েছে (*${count}/3*)।` };
    }
    if (action === 'resetwarn') {
      realtimeHub.resetWarning(groupJid, resolved.targetJid);
      return { ok: true, message: `✅ *${resolved.label}*-এর সব ওয়ার্নিং রিসেট করা হয়েছে।` };
    }

    if (!botIsAdmin) {
      return { ok: false, message: `⛔ আপনার নাম্বার "${subject}" গ্রুপে অ্যাডমিন নয়।` };
    }

    if (action === 'add') {
      const addDigits = normalizePhoneForWa(targetPhoneOrName);
      if (!addDigits) return { ok: false, message: '⚠️ অ্যাড করতে সঠিক ফোন নাম্বার দিন।' };
      await sock.groupParticipantsUpdate(groupJid, [`${addDigits}@s.whatsapp.net`], 'add');
      pushLog('antilink', subject, `Added +${addDigits}`, 'success');
      return { ok: true, message: `✅ *+${addDigits}*-কে *${subject}* গ্রুপে অ্যাড রিকোয়েস্ট পাঠানো হয়েছে।` };
    }
    if (action === 'kick') {
      if (resolved.isAdmin) {
        return { ok: false, message: '⛔ টার্গেট মেম্বার অ্যাডমিন—সরাসরি কিক করা যাবে না।' };
      }
      await sock.groupParticipantsUpdate(groupJid, [resolved.targetJid], 'remove');
      pushLog('antilink', subject, `Kicked ${resolved.label}`, 'success');
      return { ok: true, message: `✅ *${subject}* থেকে *${resolved.label}*-কে কিক করা হয়েছে।` };
    }
    if (action === 'promote') {
      await sock.groupParticipantsUpdate(groupJid, [resolved.targetJid], 'promote');
      pushLog('antilink', subject, `Promoted ${resolved.label}`, 'success');
      return { ok: true, message: `👑 *${resolved.label}*-কে *${subject}* গ্রুপের অ্যাডমিন করা হয়েছে।` };
    }
    if (action === 'demote') {
      await sock.groupParticipantsUpdate(groupJid, [resolved.targetJid], 'demote');
      pushLog('antilink', subject, `Demoted ${resolved.label}`, 'success');
      return { ok: true, message: `⬇️ *${resolved.label}*-কে অ্যাডমিন থেকে সাধারণ সদস্য করা হয়েছে।` };
    }

    return { ok: false, message: `⚠️ অজানা গ্রুপ অ্যাকশন: ${action}` };
  } catch (err) {
    return { ok: false, message: `⚠️ গ্রুপ অ্যাকশন ব্যর্থ: ${(err as Error).message}` };
  }
}

function buildAntiBanGuardsSnapshot() {
  return {
    delayedBlueTickEnabled: true,
    gaussianJitterEnabled: true,
    pendingReadReceipts: pendingReadReceiptTimers.size,
    rateLimiter: outboundRateLimiter.getStats(),
    similarityGuard: outboundSimilarityGuard.getStats(),
    whisperVoice: {
      available: groqReader.hasKeys(),
      model: 'whisper-large-v3',
      transcriptionsCount: whisperTranscriptionsCount,
      lastLatencyMs: whisperLastLatencyMs,
    },
    deafSessionHealth: {
      socketConnectedAtMs,
      lastInboundEventAtMs,
      inboundEventsCount,
    },
  };
}

function buildAdaptiveLearningSummary() {
  const st = adaptiveEngine.getStatusSnapshot();
  return {
    styleLearningEnabled: botConfig.styleLearningEnabled !== false,
    smartEscalationEnabled: botConfig.smartEscalationEnabled !== false,
    observedOwnerMessages: st.globalVoice.observedMessages,
    learnedContactsCount: st.learnedContactsCount,
    correctionsCount: st.correctionsCount,
    avgConfidence: st.metrics.avgConfidence,
    overrideRatePct: st.metrics.overrideRatePct,
    duplicateActionsBlocked: st.metrics.duplicateActionsBlocked,
    escalationsTriggered: st.metrics.escalationsTriggered,
  };
}

function buildCognitiveMemorySummary() {
  return {
    cognitiveReflectionEnabled: botConfig.cognitiveReflectionEnabled !== false,
    ...cognitiveEngine.getStatusSnapshot(),
    conditionalVision: {
      enabled: botConfig.conditionalVisionEnabled !== false,
      maxBytes: CONDITIONAL_VISION_MAX_BYTES,
      analysesCount: visionAnalysesCount,
      lastLatencyMs: visionLastLatencyMs,
    },
  };
}

function buildLiquidBriefingText(slotLabel: 'morning' | 'night' | 'manual'): string {
  const dailyStats = getDailyReplyStats();
  const memoryRssMb = Math.round(process.memoryUsage().rss / (1024 * 1024));
  const unreadNotesCount = inboxNotes.filter((n) => !n.resolved).length;
  const pendingApprovalsCount = harnessSuite.getApprovals().filter((a) => a.status === 'pending').length;
  const liquidSnap = liquidControlEngine.getStatusSnapshot({
    gemini: geminiPool.hasKeys(),
    openrouter: openRouterReader.hasKeys(),
    groq: groqReader.hasKeys(),
    huggingface: huggingFaceReader.hasKeys(),
  });
  const baseBriefing = formatZeroTokenDailyBriefing({
    slotLabel,
    botStatus,
    dailyReplyCount: dailyStats.count,
    dailyReplyLimit: dailyStats.limit,
    unreadNotesCount,
    pendingApprovalsCount,
    memoryRssMb,
    selfPingOk: selfPingEngine?.getSnapshot()?.lastPingOk ?? null,
    snapshotsCount: liquidSnap.snapshotsCount,
    routerRanking: liquidSnap.routerRanking,
    dhakaTimeText: formatDhakaDateTime(Date.now()),
  });
  const openEpisodes = cognitiveEngine.listOpenEpisodesGlobal(3);
  if (openEpisodes.length === 0) return baseBriefing;
  const epLines = openEpisodes.map(
    (ep) => `  - [${ep.category}${ep.amountHint ? ` · ${ep.amountHint}` : ''}] ${ep.contactName}: ${ep.summary.slice(0, 70)}`
  );
  return `${baseBriefing}\n• ওপেন মেমোরি এপিসোড (${openEpisodes.length}):\n${epLines.join('\n')}`;
}

function buildDailyOwnerBriefingText(): string {
  const dailyStats = getDailyReplyStats();
  const memoryRssMb = Math.round(process.memoryUsage().rss / (1024 * 1024));
  const takeovers = getActiveTakeovers();
  const unread = inboxNotes.filter((n) => !n.resolved);
  const openEpisodes = cognitiveEngine.listOpenEpisodesGlobal(5);
  const schedules = realtimeHub.listScheduledMessages(false);
  const learnSnap = adaptiveEngine.getStatusSnapshot();
  const cogSnap = cognitiveEngine.getStatusSnapshot();

  const silentMins =
    lastInboundEventAtMs > 0 ? Math.round((Date.now() - lastInboundEventAtMs) / 60_000) : null;

  const lines: string[] = [
    '📋 *WaNexus Daily Owner Briefing (০ টোকেন)*',
    `• WhatsApp: *${botStatus}* | RAM: *${memoryRssMb} MB*${silentMins !== null ? ` | সর্বশেষ ইনবাউন্ড: *${silentMins}মি আগে*` : ''}`,
    `• আজকের রিপ্লাই: *${dailyStats.count}/${dailyStats.limit}* | টেকওভার পজ: *${takeovers.length}টি* | পেন্ডিং শিডিউল: *${schedules.length}টি*`,
    `• লার্নিং KPI: গড় কনফিডেন্স *${learnSnap.metrics.avgConfidence}%* · এসকেলেশন *${learnSnap.metrics.escalationsTriggered}টি* · ওভাররাইড *${learnSnap.metrics.overrideRatePct}%*`,
    `• ৪-লেয়ার মেমোরি: ট্র্যাকড *${cogSnap.trackedContactsCount}জন* · ওপেন এপিসোড *${cogSnap.openEpisodes}টি* · সক্রিয় ফ্যাক্ট *${cogSnap.activeFacts}টি*`,
  ];

  if (unread.length > 0) {
    lines.push('', `📝 *আনরিড ইনবক্স নোট (${unread.length}টি):*`);
    for (const n of unread.slice(0, 4)) {
      lines.push(`• *${n.contactName || n.contactJid}* (${n.urgency}): ${n.summary.slice(0, 85)}`);
    }
  } else {
    lines.push('', '📝 *আনরিড ইনবক্স নোট:* কোনো পেন্ডিং নোট নেই।');
  }

  if (openEpisodes.length > 0) {
    lines.push('', `📌 *গুরুত্বপূর্ণ ওপেন এপিসোড (টাকা/কথা/কল/অভিযোগ):*`);
    for (const ep of openEpisodes) {
      lines.push(
        `• [${ep.occurredAt.slice(0, 10)} · ${ep.category}${ep.amountHint ? ` · ${ep.amountHint}` : ''}] *${ep.contactName}*: ${ep.summary.slice(0, 85)} (ID: \`${ep.id}\`)`
      );
    }
    lines.push(`💡 ক্লোজ করতে লিখুন: *"হিসাব ক্লিয়ার: [নাম অথবা ID]"*`);
  }

  if (schedules.length > 0) {
    const nextSch = schedules[0];
    lines.push(
      '',
      `⏰ *পরবর্তী শিডিউল:* *${nextSch.targetName}* (${formatDhakaDateTime(nextSch.scheduledAtMs)})`
    );
  }

  return lines.join('\n');
}

async function executeZeroTokenSelfChatTurn(params: {
  incomingText: string;
  mediaInsight?: MediaInsight | null;
}) {
  const incomingText = params.incomingText.trim();
  const mediaInsight = params.mediaInsight || null;
  const memoryRssMb = Math.round(process.memoryUsage().rss / (1024 * 1024));

  const directoryContacts = collectDirectoryContacts();
  const knownGroups = collectAllKnownGroupSummaries().map((g) => ({
    jid: g.jid,
    name: g.name,
    members: Object.values(knownGroupMembers[g.jid] || {}).map((m) => ({
      jid: m.jid,
      phone: m.phone,
      name: m.name,
    })),
  }));
  const recentMemories = Object.values(chatMemories)
    .sort((a, b) => Date.parse(b.updatedAt || '') - Date.parse(a.updatedAt || ''))
    .slice(0, 12);
  const unreadNotes = inboxNotes.filter((n) => !n.resolved).slice(0, 12);

  recordSelfChatTurn({
    role: 'owner',
    text: incomingText || mediaInsight?.compactContextLine || '[Media]',
    mediaKind: mediaInsight?.isMedia ? mediaInsight.kind : undefined,
  });

  const fallbackOutreach: WebOutreachController = {
    getSummary: () => ({
      policy: {
        dailyEmailLimit: 30,
        dailyWhatsappLimit: 20,
        whatsappMinDelayMs: 45000,
        whatsappMaxDelayMs: 90000,
        emailDelayMs: 1800,
        preferredEmailProvider: 'gmail_oauth',
        zeroTokenDraftDefault: true,
        defaultLanguage: 'bn',
        defaultOfferPitch: '',
        crawlContactSubpages: true,
        maxSitesPerSearch: 5,
      },
      stats: { date: new Date().toISOString().slice(0, 10), emailsSentToday: 0, whatsappSentToday: 0 },
      totalLeads: 0,
      verifiedLeadsCount: 0,
      senders: [],
      leads: [],
      recentResearch: [],
      capabilities: {},
    }),
    runResearch: async () => ({
      research: {
        id: 'none',
        query: '',
        providerUsed: 'duckduckgo',
        tokensSpent: 0,
        summary: 'Outreach router not initialized.',
        urls: [],
        emailsFound: 0,
        phonesFound: 0,
        createdAt: new Date().toISOString(),
      },
      leads: [],
      fromCache: false,
    }),
    scrapeUrls: async () => ({
      research: {
        id: 'none',
        query: '',
        providerUsed: 'direct_url',
        tokensSpent: 0,
        summary: 'Outreach router not initialized.',
        urls: [],
        emailsFound: 0,
        phonesFound: 0,
        createdAt: new Date().toISOString(),
      },
      leads: [],
      errors: [],
    }),
    verifyWhatsappLeads: async () => ({ checkedCount: 0, activeFound: 0 }),
    draftMessage: async () => ({ subject: '', body: '', tokensSpent: 0, providerUsed: 'zero_token_template' }),
    addAndActivateEmailSender: ({ email }) => ({
      profile: {
        id: 'none',
        email,
        label: email,
        type: 'smtp_gmail',
        host: 'smtp.gmail.com',
        port: 465,
        active: false,
        hasSecret: false,
        maskedSecret: '****',
        createdAt: new Date().toISOString(),
      },
      deletedCount: 0,
      isLikelyAppPassword: false,
    }),
    switchEmailSender: () => null,
    deleteEmailSender: () => ({ removedCount: 0, remaining: [] }),
    listEmailSenders: () => [],
    sendEmailOutreach: async () => ({ sentCount: 0, failedCount: 0, providerUsed: 'none', results: [] }),
    sendWhatsappOutreach: async () => ({ queued: false, sentCount: 0, totalTargets: 0, skippedMuted: 0 }),
    updatePolicy: () => ({
      dailyEmailLimit: 30,
      dailyWhatsappLimit: 20,
      whatsappMinDelayMs: 45000,
      whatsappMaxDelayMs: 90000,
      emailDelayMs: 1800,
      preferredEmailProvider: 'gmail_oauth',
      zeroTokenDraftDefault: true,
      defaultLanguage: 'bn',
      defaultOfferPitch: '',
      crawlContactSubpages: true,
      maxSitesPerSearch: 5,
    }),
    ingestExternalLead: ({ name, sourceUrl, topic, emails, phones, snippet }) => ({
      id: 'none',
      name: name || 'Lead',
      sourceUrl,
      domain: '',
      topic: topic || '',
      emails: emails || [],
      phones: phones || [],
      whatsappVerifiedPhones: [],
      whatsappCheckedAt: null,
      snippet: snippet || '',
      emailSentCount: 0,
      lastEmailSentAt: null,
      whatsappSentCount: 0,
      lastWhatsappSentAt: null,
      createdAt: new Date().toISOString(),
    }),
    clearLeads: () => 0,
  };

  const copilotRes = await runZeroTokenSelfChatCopilot({
    incomingText,
    mediaInsight,
    botConfig,
    botStatus,
    connectedPhone: currentPairingPhone || extractDigits(currentSocket?.user?.id) || '',
    dailyStats: getDailyReplyStats(),
    memoryRssMb,
    directoryContacts,
    knownGroups,
    recentLogs: eventLogs.slice(0, 25),
    recentMemories,
    unreadNotes,
    activeTakeovers: getActiveTakeovers(),
    selfChatHistory,
    pendingDraft: pendingSelfChatDraft,
    outreach: outreachController || fallbackOutreach,
    realtimeHub,
    adaptiveEngine,
    cognitiveEngine,
    runReflectionSweepNow: () =>
      cognitiveEngine.runReflectionSweep(
        Object.values(chatMemories).map((m) => ({
          contactJid: m.contactJid,
          contactName: m.contactName,
          turns: m.turns || [],
        }))
      ),
    getDailyBriefing: () => buildLiquidBriefingText('manual'),
    groupModerationAction: async (modParams) => executeGroupModerationAction(currentSocket, modParams),
    getHarnessDigest: () => harnessSuite.buildExecutiveDigest(),
    getHarnessSafeMode: () => harnessSuite.isSafeModeEnabled(),
    setHarnessSafeMode: (enabled) => harnessSuite.setSafeMode(enabled),
    setHarnessQuietHours: (enabled) => harnessSuite.setQuietHours(enabled),
    getGroupSummary: (gJid) => harnessSuite.getGroupSummary(gJid).summaryText,
    clientBotsSummary: clientBotManager.listBots().map((b) => ({
      botId: b.botId,
      clientName: b.clientName,
      phoneNumber: b.phoneNumber,
      status: b.status,
      active: b.active,
      ownerLocked: b.ownerLocked,
      deviceMemoryOnly: b.deviceMemoryOnly,
    })),
    manageClientBot: async ({ action, phone, name }) => {
      const portalBase = normalizeKeepAliveBaseUrl(process.env.RENDER_EXTERNAL_URL || cloudLearnedPublicBaseUrl || '');
      const buildPortalUrl = (botId: string, accessKey: string, locked: boolean) => {
        if (locked) return '(Owner Locked — ক্লায়েন্টের কাছে নিজস্ব পোর্টাল লিংক ও PIN রয়েছে)';
        const rel = `/?portal=${encodeURIComponent(botId)}&access=${encodeURIComponent(accessKey)}`;
        return portalBase ? `${portalBase}${rel}` : rel;
      };

      if (action === 'list') {
        const bots = clientBotManager.listBots();
        if (bots.length === 0) {
          return { ok: true, message: 'ℹ️ এখনো কোনো ক্লায়েন্ট নাম্বার যুক্ত করা হয়নি। পেয়ার করতে শুধু নাম্বার দিয়ে বলুন (যেমন: *8801712345678 কানেক্ট করো*)।' };
        }
        return {
          ok: true,
          message:
            `📱 *কানেক্টেড ক্লায়েন্ট নাম্বারসমূহ (${bots.length}টি):*\n` +
            bots
              .map(
                (b, i) =>
                  `${i + 1}. *${b.clientName}* (+${b.phoneNumber || 'Unpaired'})\n   ◦ Status: *${b.status}* | ${b.ownerLocked ? '🔒 Owner Locked' : '🔓 Unlocked'} | ${b.deviceMemoryOnly ? '📱 Phone Memory' : '☁️ Synced'}`
              )
              .join('\n'),
        };
      }

      if (action === 'add_pair') {
        const digits = normalizeClientPhoneDigits(phone || '');
        if (digits.length < 8 || digits.length > 15) {
          return { ok: false, message: '⚠️ পেয়ার করতে সঠিক ফোন নাম্বার দিন (যেমন: 8801712345678 বা 01712345678)।' };
        }
        let target = clientBotManager.findBotByPhone(digits);
        if (!target) {
          target = clientBotManager.createBot({
            clientName: name || `Client +${digits}`,
            phoneNumber: digits,
            moderateAllGroups: true,
            savedReplyEnabled: false,
          });
        }
        if (!target.active) {
          clientBotManager.updateBot(target.botId, { active: true }, 'Master Self-Chat');
        }
        try {
          const paired = await clientBotManager.pairBot(target.botId, digits);
          const portalUrl = buildPortalUrl(paired.botId, paired.clientAccessKey, paired.ownerLocked);
          return {
            ok: true,
            message: [
              `🔗 *ক্লায়েন্ট পেয়ারিং কোড তৈরি হয়েছে!*`,
              `• নাম: *${paired.clientName}* (+${digits})`,
              `• Pairing Code: *${paired.pairingCode || 'কানেক্টিং...'}*`,
              `• ব্যবহারের নিয়ম: WhatsApp → Linked Devices → Link with phone number → উপরের কোড দিন।`,
              `• সুবিধা: শুধু *Group Controller + Personal DM Auto-Reply* (সম্পূর্ণ আলাদা, ফোন মেমোরি ও Owner Lock সমর্থিত)।`,
              `• Client Portal: ${portalUrl}`,
            ].join('\n'),
          };
        } catch (err) {
          return { ok: false, message: `⚠️ ক্লায়েন্ট পেয়ারিং ব্যর্থ: ${(err as Error).message}` };
        }
      }

      const found = clientBotManager.findBotByPhone(phone || name || '');
      if (!found) {
        return { ok: false, message: `⚠️ "${phone || name || 'অনির্দিষ্ট'}" নামে কোনো ক্লায়েন্ট স্লট পাওয়া যায়নি। লিস্ট দেখতে লিখুন *ক্লায়েন্ট লিস্ট*।` };
      }

      if (action === 'remove') {
        const deleted = await clientBotManager.deleteBot(found.botId);
        return {
          ok: deleted,
          message: deleted
            ? `🗑️ ক্লায়েন্ট স্লট *${found.clientName}* (+${found.phoneNumber || found.botId}) সফলভাবে রিমুভ করা হয়েছে।`
            : '⚠️ ক্লায়েন্ট স্লট রিমুভ করা যায়নি।',
        };
      }
      if (action === 'suspend') {
        clientBotManager.updateBot(found.botId, { active: false }, 'Master Self-Chat');
        return {
          ok: true,
          message: `⏸️ ক্লায়েন্ট *${found.clientName}* (+${found.phoneNumber || found.botId}) সাময়িকভাবে সাসপেন্ড করা হয়েছে।`,
        };
      }
      if (action === 'resume') {
        clientBotManager.updateBot(found.botId, { active: true }, 'Master Self-Chat');
        return {
          ok: true,
          message: `▶️ ক্লায়েন্ট *${found.clientName}* (+${found.phoneNumber || found.botId}) আবার চালু করা হয়েছে।`,
        };
      }
      return { ok: false, message: '⚠️ অজানা ক্লায়েন্ট অ্যাকশন।' };
    },
    searchPhoneRealtime: async ({ query, phoneOrName }) => {
      const qRaw = (phoneOrName || query || '').trim();
      const qLower = qRaw.toLowerCase();
      const qDigits = normalizePhoneForWa(qRaw);
      const qTail = qDigits.slice(-10);

      // 1. Resolve matching contacts / chats from live RAM & directory
      const matchedContacts = directoryContacts.filter((c) => {
        const cPhone = normalizePhoneForWa(c.phone || c.jid);
        return (
          (qTail.length >= 6 && (cPhone.endsWith(qTail) || c.jid.includes(qTail))) ||
          (qLower.length >= 2 && c.name.toLowerCase().includes(qLower))
        );
      });
      const matchedGroups = knownGroups.filter(
        (g) => qLower.length >= 2 && (g.name.toLowerCase().includes(qLower) || g.jid.toLowerCase().includes(qLower))
      );

      // Candidate chat JIDs from RAM, Archive & contacts
      const candidateJids = new Set<string>();
      for (const c of matchedContacts.slice(0, 4)) candidateJids.add(c.jid);
      for (const g of matchedGroups.slice(0, 3)) candidateJids.add(g.jid);
      for (const mem of Object.values(chatMemories)) {
        const mPhone = normalizePhoneForWa(mem.contactJid);
        if (
          (qTail.length >= 6 && mPhone.endsWith(qTail)) ||
          (qLower.length >= 2 && (mem.contactName || '').toLowerCase().includes(qLower))
        ) {
          candidateJids.add(mem.contactJid);
        }
      }
      for (const archJid of getAllArchivedChatIds()) {
        const aPhone = normalizePhoneForWa(archJid);
        if (qTail.length >= 6 && aPhone.endsWith(qTail)) candidateJids.add(archJid);
      }

      // 2. If connected and a target chat has an anchor with sparse local archive, pull deeper directly from connected phone
      let pulledFromPhone = 0;
      if (currentSocket && botStatus === 'connected') {
        for (const cid of Array.from(candidateJids).slice(0, 2)) {
          const anchor = chatScannerAnchors.getAnchor(cid);
          const beforeCount = getArchiveCount(cid);
          if (anchor && beforeCount < 8) {
            const cd = chatScannerAnchors.checkAndMarkPullCooldown(cid, 12_000);
            if (cd.allowed) {
              try {
                const sockAny = currentSocket as unknown as {
                  fetchMessageHistory?: (
                    count: number,
                    oldestMsgKey: { remoteJid: string; fromMe: boolean; id: string; participant?: string },
                    oldestMsgTimestamp: number
                  ) => Promise<unknown>;
                };
                if (typeof sockAny.fetchMessageHistory === 'function') {
                  await sockAny.fetchMessageHistory(
                    35,
                    {
                      remoteJid: anchor.remoteJid,
                      fromMe: anchor.fromMe,
                      id: anchor.id,
                      ...(anchor.participant ? { participant: anchor.participant } : {}),
                    },
                    anchor.timestampMs
                  );
                  await sleep(1600);
                  pulledFromPhone += Math.max(0, getArchiveCount(cid) - beforeCount);
                }
              } catch {
                // non-fatal
              }
            }
          }
        }
      }

      // 3. Collect turns from Local RAM + Local Disk Archive + Postgres + Firebase Firestore
      const snippets: string[] = [];
      const searchKeywords = qLower.split(/\s+/).filter((w) => w.length >= 2);
      const inspectTurns = (label: string, turns: ChatTurn[], sourceTag: string) => {
        const sorted = [...turns].slice(-40);
        for (const t of sorted.reverse()) {
          const txt = (t.text || '').trim();
          if (!txt) continue;
          const matchesKeyword =
            candidateJids.size > 0 ||
            searchKeywords.some((kw) => txt.toLowerCase().includes(kw) || label.toLowerCase().includes(kw));
          if (matchesKeyword) {
            snippets.push(`[${sourceTag}] *${label}* (${t.role === 'assistant' ? 'আপনি/বট' : 'প্রাপক'}): ${txt.slice(0, 140)}`);
            if (snippets.length >= 10) break;
          }
        }
      };

      for (const cid of Array.from(candidateJids).slice(0, 4)) {
        const memRec = chatMemories[sanitizeId(cid)];
        const label = memRec?.contactName || matchedContacts.find((c) => c.jid === cid)?.name || cid;
        if (memRec?.turns?.length) inspectTurns(label, memRec.turns, 'RAM');
        const archTurns = getArchiveTurns(cid);
        if (archTurns.length) inspectTurns(label, archTurns, 'LocalArchive');

        if (isPostgresConfigured()) {
          const pgRec = await withTimeout(pgLoadSingleContact(cid), 700, 'PG Realtime Search').catch(() => null);
          if (pgRec && Array.isArray((pgRec as { turns?: ChatTurn[] }).turns)) {
            inspectTurns(label, (pgRec as { turns: ChatTurn[] }).turns, 'Postgres');
          }
        }

        const fsTurns = await adminLoadSubCollection<ChatTurn>('chat_memories', sanitizeId(cid), 'messages', 25).catch(() => []);
        if (fsTurns.length > 0) {
          inspectTurns(label, fsTurns, 'Firebase');
        }
      }

      // Fallback text scan across all RAM memories + Local Archives + Realtime Hub if query wasn't a specific contact name
      if (snippets.length < 4 && searchKeywords.length > 0) {
        for (const mem of Object.values(chatMemories)) {
          if (snippets.length >= 10) break;
          for (const t of [...(mem.turns || [])].reverse()) {
            if (searchKeywords.some((kw) => t.text.toLowerCase().includes(kw))) {
              snippets.push(`[RAM] *${mem.contactName}*: ${t.text.slice(0, 140)}`);
              break;
            }
          }
        }
        if (snippets.length < 8) {
          for (const archJid of getAllArchivedChatIds().slice(0, 60)) {
            if (snippets.length >= 10) break;
            const arch = getArchiveTurns(archJid);
            for (const t of [...arch].reverse().slice(0, 30)) {
              if (searchKeywords.some((kw) => t.text.toLowerCase().includes(kw))) {
                snippets.push(`[LocalArchive] *${archJid.split('@')[0]}*: ${t.text.slice(0, 140)}`);
                break;
              }
            }
          }
        }
      }

      const uniqueSnippets = Array.from(new Set(snippets)).slice(0, 8);
      const lines: string[] = [
        `🔍 *রিয়েল-টাইম সার্চ ফলাফল: "${qRaw}"*`,
        `• উৎস: *Local RAM + Disk Archive + Firebase/Cloud*${pulledFromPhone > 0 ? ` (+${pulledFromPhone}টি মেসেজ ফোন থেকে লাইভ টানা হয়েছে)` : ''}`,
      ];
      if (matchedContacts.length > 0) {
        lines.push('', '*কন্টাক্ট ম্যাচ:*');
        for (const c of matchedContacts.slice(0, 4)) {
          lines.push(`• *${c.name}* (+${c.phone || extractDigits(c.jid)}) \`${c.jid}\``);
        }
      }
      if (matchedGroups.length > 0) {
        lines.push('', '*গ্রুপ ম্যাচ:*');
        for (const g of matchedGroups.slice(0, 4)) {
          lines.push(`• *${g.name}* (${g.members?.length || 0} সদস্য) \`${g.jid}\``);
        }
      }
      if (uniqueSnippets.length > 0) {
        lines.push('', '*মেসেজ ইতিহাস (Local + Firebase):*', ...uniqueSnippets.map((s) => `• ${s}`));
      } else if (matchedContacts.length === 0 && matchedGroups.length === 0) {
        lines.push('', 'ℹ️ এই নামে বা বিষয়ে কন্টাক্ট বা মেসেজ পাওয়া যায়নি। চাইলে *স্ক্যান করো* লিখে ফোনের কন্টাক্ট ও গ্রুপ রিফ্রেশ করতে পারেন।');
      }
      return { ok: true, summaryText: lines.join('\n') };
    },
    sendApprovalCard: async ({ targetLabel, draftText, reason, actionPayload }) => {
      const item = harnessSuite.enqueueApproval(
        'agent:manual_approval_card',
        targetLabel,
        draftText,
        reason,
        actionPayload
      );
      const dispatched = await dispatchWhatsAppApprovalCard(item);
      return {
        ok: dispatched.cardSent || dispatched.pollSent || Boolean(item.id),
        approvalId: item.id,
        cardSent: dispatched.cardSent,
        pollSent: dispatched.pollSent,
        message:
          dispatched.cardSent || dispatched.pollSent
            ? `WhatsApp Approval Card sent (${item.id}).`
            : `Approval ${item.id} queued.`,
      };
    },
    aiInvoke: async ({ systemInstruction, promptContent }) => {
      if (geminiPool.hasKeys()) {
        for (const modelSpec of [
          { model: 'gemini-4-hydrogen', channel: 'primary' as const, think: true },
          { model: 'gemini-3.1-flash-lite', channel: 'lite' as const, think: false },
        ]) {
          try {
            const { value: response, keySlot } = await geminiPool.executeWithRotation(
              (client) =>
                withTimeout(
                  client.models.generateContent({
                    model: modelSpec.model,
                    contents: promptContent,
                    config: {
                      ...(modelSpec.think ? { thinkingConfig: { thinkingLevel: ThinkingLevel.LOW } } : {}),
                      systemInstruction,
                      temperature: 0.4,
                    },
                  }),
                  9_000,
                  `Self-Chat AI (${modelSpec.model})`
                ),
              (rot) => {
                tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
              },
              { maxTotalMs: 11_000, channel: modelSpec.channel }
            );
            const rawText = response?.text?.trim() || '';
            const um = response?.usageMetadata;
            const totalTokens = Number(
              um?.totalTokenCount || (um?.promptTokenCount || 0) + (um?.candidatesTokenCount || 0)
            );
            if (totalTokens > 0) {
              tokenTelemetry.recordUsage({
                provider: 'gemini',
                model: modelSpec.model,
                keySlot,
                category: 'command',
                promptTokens: Number(um?.promptTokenCount || 0),
                completionTokens: Number(um?.candidatesTokenCount || 0),
                totalTokens,
              });
            }
            if (rawText) {
              return { rawText, providerUsed: `${modelSpec.model}#${keySlot}`, tokensUsed: totalTokens };
            }
          } catch (err) {
            pushLog(
              'gemini',
              'Self-Chat AI',
              `${modelSpec.model} failed: ${(err as Error).message.slice(0, 90)}`,
              'info'
            );
          }
        }
      }
      if (groqReader.hasKeys()) {
        try {
          const grRes = await groqReader.generateRawCompletion({
            systemPrompt: systemInstruction,
            userPrompt: promptContent,
            timeoutMs: 8_000,
            maxTokens: 600,
            temperature: 0.4,
          });
          const totalTokens = Number(grRes.usage?.totalTokens || 0);
          if (totalTokens > 0) {
            tokenTelemetry.recordUsage({
              provider: 'groq',
              model: grRes.modelUsed,
              keySlot: grRes.keySlotUsed,
              category: 'command',
              promptTokens: Number(grRes.usage?.promptTokens || 0),
              completionTokens: Number(grRes.usage?.completionTokens || 0),
              totalTokens,
            });
          }
          if (grRes.content?.trim()) {
            return {
              rawText: grRes.content.trim(),
              providerUsed: `groq:${grRes.modelUsed}`,
              tokensUsed: totalTokens,
            };
          }
        } catch (err) {
          pushLog('gemini', 'Self-Chat AI', `Groq failed: ${(err as Error).message.slice(0, 90)}`, 'info');
        }
      }
      if (openRouterReader.hasKeys()) {
        try {
          const orRes = await openRouterReader.generateAgentStepPlan({
            systemPrompt: systemInstruction,
            transcript: promptContent,
          });
          const totalTokens = Number(orRes.usage?.totalTokens || 0);
          if (totalTokens > 0) {
            tokenTelemetry.recordUsage({
              provider: 'openrouter',
              model: orRes.modelUsed || 'openrouter-free',
              keySlot: 1,
              category: 'command',
              promptTokens: Number(orRes.usage?.promptTokens || 0),
              completionTokens: Number(orRes.usage?.completionTokens || 0),
              totalTokens,
            });
          }
          if (orRes.content?.trim()) {
            return {
              rawText: orRes.content.trim(),
              providerUsed: `openrouter:${orRes.modelUsed || 'free'}`,
              tokensUsed: totalTokens,
            };
          }
        } catch (err) {
          pushLog('gemini', 'Self-Chat AI', `OpenRouter failed: ${(err as Error).message.slice(0, 90)}`, 'info');
        }
      }
      if (huggingFaceReader.hasKeys()) {
        try {
          const hfRes = await huggingFaceReader.generateRawCompletion({
            systemPrompt: systemInstruction,
            userPrompt: promptContent,
            timeoutMs: 18_000,
            maxTokens: 600,
            temperature: 0.4,
          });
          const totalTokens = Number(hfRes.usage?.totalTokens || 0);
          if (totalTokens > 0) {
            tokenTelemetry.recordUsage({
              provider: 'huggingface',
              model: hfRes.modelUsed,
              keySlot: hfRes.keySlotUsed,
              category: 'command',
              promptTokens: Number(hfRes.usage?.promptTokens || 0),
              completionTokens: Number(hfRes.usage?.completionTokens || 0),
              totalTokens,
            });
          }
          if (hfRes.content?.trim()) {
            return {
              rawText: hfRes.content.trim(),
              providerUsed: `hf:${hfRes.modelUsed}`,
              tokensUsed: totalTokens,
            };
          }
        } catch (err) {
          pushLog('gemini', 'Self-Chat AI', `HuggingFace failed: ${(err as Error).message.slice(0, 90)}`, 'info');
        }
      }
      if (!geminiPool.hasKeys() && !groqReader.hasKeys() && !openRouterReader.hasKeys() && !huggingFaceReader.hasKeys()) {
        return {
          rawText: '',
          providerUsed: 'none',
          tokensUsed: 0,
          errorReason: 'কোনো AI API key (Gemini / Groq / OpenRouter / HuggingFace) সেট করা নেই।',
        };
      }
      return {
        rawText: '',
        providerUsed: 'none',
        tokensUsed: 0,
        errorReason: 'সব AI প্রোভাইডার এই মুহূর্তে রেট-লিমিট বা টাইমআউটে আছে। একটু পরে আবার চেষ্টা করুন।',
      };
    },
    dispatchDirectDm: async ({ targets, messageText, originalInstruction, autoContextCraft, strictLiteral }) =>
      executeDirectDmDispatch({
        targets,
        messageText,
        originalInstruction,
        autoContextCraft,
        strictLiteral,
        sourceLabel: 'self_chat',
      }),
    dispatchGroupMention: async ({ groupJid, groupName, members, messageText, originalInstruction }) => {
      const mentionedJids = members.map((m) => m.jid || `${normalizePhoneForWa(m.phone)}@s.whatsapp.net`).filter(Boolean);
      let deliveredLive = false;
      if (currentSocket && botStatus === 'connected') {
        if (botConfig.humanTypingEnabled) {
          void currentSocket.sendPresenceUpdate('composing', groupJid).catch(() => {});
          await sleep(450);
        }
        try {
          const sent = await sendTrackedMessage(
            currentSocket,
            groupJid,
            {
              text: messageText,
              ...(mentionedJids.length > 0 ? { mentions: mentionedJids } : {}),
            },
            { bypassHarnessApproval: true }
          );
          if (sent) {
            deliveredLive = true;
            dailyReplyCount += 1;
          }
        } finally {
          if (botConfig.humanTypingEnabled) {
            void currentSocket.sendPresenceUpdate('paused', groupJid).catch(() => {});
          }
        }
      }
      await recordZeroTokenMediaExchange({
        chatJid: groupJid,
        displayName: groupName,
        isGroup: true,
        senderNameInGroup: botConfig.ownerName || 'Sir',
        incomingSummary: `[Self-Chat Group @Mention]: ${originalInstruction}`,
        replyText: messageText,
      });
      recentDirectCommands.unshift({
        id: `dcmd_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        timestamp: new Date().toISOString(),
        actionType: 'group_mention',
        targetLabel: groupName,
        targetJid: groupJid,
        mentionedJids,
        instruction: originalInstruction,
        messageSent: messageText,
        deliveredLive,
        usedAi: false,
        providerUsed: 'offline_emotion',
      });
      if (recentDirectCommands.length > 30) recentDirectCommands.length = 30;
      return { deliveredLive, groupName, mentionedCount: mentionedJids.length };
    },
    kickGroupMember: async ({ groupJid, groupName, targetPhoneOrName }) => {
      if (!currentSocket || botStatus !== 'connected') {
        return { ok: false, reason: 'WhatsApp কানেক্টেড নেই। আগে হোয়াটসঅ্যাপ কানেক্ট করুন।' };
      }
      try {
        const meta = await getCachedGroupMetadata(currentSocket, groupJid);
        const botIsAdmin = isParticipantAdmin(
          meta,
          currentSocket.user?.id,
          (currentSocket.user as { lid?: string } | undefined)?.lid
        );
        if (!botIsAdmin) {
          return {
            ok: false,
            reason: `আপনার নাম্বার "${meta.subject || groupName}" গ্রুপে অ্যাডমিন নয়, তাই মেম্বার কিক করা যাবে না।`,
          };
        }

        const qDigits = normalizePhoneForWa(targetPhoneOrName);
        const qSuffix = qDigits.length >= 7 ? qDigits.slice(-10) : '';
        const qLower = targetPhoneOrName.trim().toLowerCase();

        const cachedMembers = Object.values(knownGroupMembers[groupJid] || {});
        const cachedMatch = cachedMembers.find(
          (m) =>
            (qSuffix && normalizePhoneForWa(m.phone || m.jid).slice(-10) === qSuffix) ||
            (qLower.length >= 2 && m.name && m.name.toLowerCase().includes(qLower))
        );

        const participants = meta.participants || [];
        const matchedParticipant = participants.find((p) => {
          const pId = (p.id || '').toLowerCase();
          const pPn = normalizePhoneForWa((p as { phoneNumber?: string }).phoneNumber || p.id);
          const pSfx = pPn.length >= 7 ? pPn.slice(-10) : '';
          if (qSuffix && pSfx && pSfx === qSuffix) return true;
          if (cachedMatch) {
            if (pId === (cachedMatch.jid || '').toLowerCase() || (cachedMatch.lid && pId === cachedMatch.lid.toLowerCase())) {
              return true;
            }
          }
          if (qSuffix && extractDigits(p.id).slice(-10) === qSuffix) return true;
          return false;
        });

        const removeJid = matchedParticipant?.id || cachedMatch?.lid || cachedMatch?.jid || (qDigits ? `${qDigits}@s.whatsapp.net` : '');
        if (!removeJid) {
          return { ok: false, reason: `"${targetPhoneOrName}"-কে গ্রুপের অংশগ্রহণকারীদের মধ্যে খুঁজে পাওয়া যায়নি।` };
        }
        if (matchedParticipant?.admin === 'admin' || matchedParticipant?.admin === 'superadmin') {
          return { ok: false, reason: 'টার্গেট মেম্বার এই গ্রুপের অ্যাডমিন — WhatsApp গ্রুপ অ্যাডমিনকে সরাসরি কিক করা অনুমোদিত নয়।' };
        }

        await currentSocket.groupParticipantsUpdate(groupJid, [removeJid], 'remove');
        const label = cachedMatch?.name || targetPhoneOrName;
        pushLog('antilink', meta.subject || groupName, `Self-Chat Kicked ${label} (${removeJid})`, 'success');
        return { ok: true, kickedLabel: label, reason: 'Kicked cleanly' };
      } catch (err) {
        return { ok: false, reason: `গ্রুপ থেকে কিক করা যায়নি: ${(err as Error).message}` };
      }
    },
    upsertContactPolicies: async (entries) => {
      const current = [...(botConfig.contactPolicies || [])];
      const nowIso = new Date().toISOString();
      for (const item of entries) {
        const pn = normalizePhoneForWa(item.phone || item.jid);
        const idx = current.findIndex(
          (c) =>
            (item.jid && c.jid === item.jid) ||
            (pn && normalizePhoneForWa(c.phone || c.jid).slice(-10) === pn.slice(-10))
        );
        if (item.mode === 'normal') {
          if (idx !== -1) current.splice(idx, 1);
          continue;
        }
        const nextEntry: ContactPolicyEntry = {
          id: idx !== -1 ? current[idx].id : sanitizeId(`cpol_${Date.now()}_${current.length}`),
          name: item.name || (pn ? `+${pn}` : 'Contact'),
          phone: pn,
          jid: item.jid || (pn ? `${pn}@s.whatsapp.net` : undefined),
          mode: item.mode,
          note: item.note || (idx !== -1 ? current[idx].note : undefined),
          updatedAt: nowIso,
        };
        if (idx !== -1) {
          current[idx] = nextEntry;
        } else {
          current.unshift(nextEntry);
        }
      }
      botConfig = normalizeConfig({
        ...botConfig,
        contactPolicies: current.slice(0, 200),
        configUpdatedAt: nowIso,
      });
      persistConfig(true);
      return botConfig.contactPolicies;
    },
    updateSystemSettings: async (patch) => {
      botConfig = normalizeConfig({
        ...botConfig,
        ...(patch as Partial<BotConfig>),
        configUpdatedAt: new Date().toISOString(),
      });
      persistConfig(true);
    },
    clearTakeovers: (targetJid?: string) => {
      if (targetJid) {
        const existed = ownerTakeoverUntil.delete(targetJid);
        return existed ? 1 : 0;
      }
      const count = ownerTakeoverUntil.size;
      ownerTakeoverUntil.clear();
      return count;
    },
    resumeAndReplyChat: async (resumeParams) => resumeChatPauseAndReply(resumeParams),
    runSelfHealNow: async () => {
      if (!selfHealingWatchdog) {
        pruneRuntimeCaches();
        return {
          rssBeforeMb: memoryRssMb,
          rssAfterMb: Math.round(process.memoryUsage().rss / (1024 * 1024)),
          actionsTaken: ['Pruned caches cleanly.'],
          botStatus,
        };
      }
      return selfHealingWatchdog.runHealCycle('manual');
    },
    getSystemDiagnostics: () => ({
      selfPing: getRuntimeSelfPingSnapshot(),
      watchdog: selfHealingWatchdog
        ? (() => {
            const st = selfHealingWatchdog.getStatus();
            return {
              enabled: st.enabled,
              cycleCount: st.cycleCount,
              totalHealsApplied: st.totalHealsApplied,
              processErrorsIntercepted: st.processErrorsIntercepted,
            };
          })()
        : null,
      mobileWorkers: mobileOffloadQueue.getActiveWorkers().map((w) => ({
        deviceLabel: w.deviceLabel,
        deviceMemoryGb: w.deviceMemoryGb,
        networkType: w.networkType,
        jobsCompleted: w.jobsCompleted,
      })),
      firestore: getFirestoreAdminDiagnostics(),
      schedulesCount: autonomousAgentEngine ? autonomousAgentEngine.getSnapshot().schedules.length : 0,
    }),
    runAutonomousMission: async (goal: string, options?: { dryRun?: boolean }) => {
      if (!autonomousAgentEngine) {
        return {
          finalReport: '⚠️ অটোনোমাস এজেন্ট ইঞ্জিন এখনো প্রস্তুত নয়।',
          tokensUsed: 0,
          providerUsed: 'none',
          stepsCount: 0,
        };
      }
      const run = await autonomousAgentEngine.executeMission({
        goal,
        source: 'self_chat',
        dryRun: Boolean(options?.dryRun),
      });
      return {
        finalReport: run.finalReport,
        tokensUsed: run.tokensUsed,
        providerUsed: run.providerUsed,
        stepsCount: run.steps.length,
      };
    },
    scanDirectoryNow: async () => runRealtimeDirectoryScan(currentSocket, 'self_chat'),
    saveAndStartContact: async (saveParams) => saveUnsavedContactAndStartChat(saveParams),
    chatMissionsSummary: chatMissionEngine.listMissions().slice(0, 20).map((m) => ({
      id: m.id,
      scope: m.scope,
      archetype: m.archetype,
      targetName: m.targetName,
      targetPhone: m.targetPhone,
      status: m.status,
      goal: m.goal,
      targetRepliesCount: m.targetRepliesCount,
      botTurnsCount: m.botTurnsCount,
      warmLeadsCount: Object.values(m.warmResponders || {}).filter((w) => w.isWarmLead).length,
    })),
    startChatMission: async (mParams) => launchConversationalChatMission(mParams),
    manageChatMissions: async (mParams) => manageConversationalMissionsAction(mParams),
    getPendingApprovals: () => harnessSuite.getApprovals(),
    resolveApproval: async (id: string, approve: boolean) => {
      const outcome = await resolveApprovalDecision(id, approve, 'self_chat');
      return {
        ok: outcome.ok,
        message: outcome.message,
      };
    },
  });

  pendingSelfChatDraft = copilotRes.nextPendingDraft;
  recordSelfChatTurn({
    role: 'assistant',
    text: copilotRes.replyText,
    actionSummary: copilotRes.actionSummary,
  });

  return copilotRes;
}

function pruneRuntimeCaches() {
  const now = Date.now();
  for (const [jid, cached] of groupMetadataCache.entries()) {
    if (cached.expiresAt <= now) {
      groupMetadataCache.delete(jid);
    }
  }
  for (const [jid, until] of ownerTakeoverUntil.entries()) {
    if (until <= now) {
      ownerTakeoverUntil.delete(jid);
    }
  }
  for (const [jid, ts] of autoReplyCooldowns.entries()) {
    if (now - ts > 60 * 60 * 1000) {
      autoReplyCooldowns.delete(jid);
    }
  }
  for (const [jid, rec] of autoChatDynamicCooldownMs.entries()) {
    if (now - rec.updatedAt > 60 * 60 * 1000) {
      autoChatDynamicCooldownMs.delete(jid);
    }
  }
  for (const [jid, ts] of storyReplyCooldowns.entries()) {
    if (now - ts > 24 * 60 * 60 * 1000) {
      storyReplyCooldowns.delete(jid);
    }
  }
  for (const [chatId, ts] of lastSummaryRefreshAt.entries()) {
    if (now - ts > 60 * 60 * 1000) {
      lastSummaryRefreshAt.delete(chatId);
    }
  }
  for (const [mid, exp] of processedSelfMsgIds.entries()) {
    if (exp <= now) processedSelfMsgIds.delete(mid);
  }
  for (const [fp, exp] of recentSelfBotTextCache.entries()) {
    if (exp <= now) recentSelfBotTextCache.delete(fp);
  }
  pruneExpiredRateLimits();
  clientBotManager.pruneCaches();
  harnessSuite.pruneCaches();
  realtimeHub.pruneCaches();
  adaptiveEngine.pruneExpiredInternal();
  cognitiveEngine.prune();
  outboundRateLimiter.prune();
  outboundSimilarityGuard.prune();
}

function enqueuePrivateReply(chatJid: string, task: () => Promise<void>) {
  const prev = chatReplyQueues.get(chatJid) || Promise.resolve();
  const isSelfChat = chatJid === '__self_chat__';
  const next = prev
    .then(async () => {
      if (isShuttingDown) return;
      if (!isSelfChat) {
        await acquireReplySlot();
      }
      try {
        const spreadMs = Math.max(0, Number(botConfig.microBurstSpreadSec ?? 55)) * 1000;
        const queueTimeoutMs = isSelfChat ? 95_000 : Math.max(125_000, spreadMs + 60_000);
        await withTimeout(task(), queueTimeoutMs, `Reply queue (${chatJid})`);
      } finally {
        if (!isSelfChat) {
          releaseReplySlot();
        }
      }
    })
    .catch((err) => {
      pushLog('autoreply', 'Reply Queue', `Queue error: ${(err as Error).message}`, 'error');
    })
    .finally(() => {
      if (chatReplyQueues.get(chatJid) === next) {
        chatReplyQueues.delete(chatJid);
      }
    });

  chatReplyQueues.set(chatJid, next);
}

type ConnectionStatus = 'disconnected' | 'connecting' | 'awaiting_pairing' | 'connected';

let botStatus: ConnectionStatus = 'disconnected';
let currentSocket: WASocket | null = null;
let currentPairingCode: string | null = null;
let currentPairingPhone: string | null = null;
let lastBotError: string | null = null;
let reconnectAttempts = 0;
let manualDisconnect = false;
let connectingStartedAtMs = 0;
let connectionAttemptInFlight: Promise<{ pairingCode: string | null }> | null = null;

function pushLog(
  category: BotLogEntry['category'],
  actor: string,
  summary: string,
  outcome: BotLogEntry['outcome'] = 'info'
) {
  eventLogs.unshift({
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    timestamp: new Date().toISOString(),
    category,
    actor,
    summary,
    outcome,
  });
  if (eventLogs.length > 120) {
    eventLogs.length = 120;
  }
}

pushLog('system', 'Control Plane', 'WaNexus AI Executive Assistant runtime initialized.', 'info');

// ----------------------------------------------------------------------------
// Shared Bot Logic Helpers
// ----------------------------------------------------------------------------
const LINK_PATTERNS: RegExp[] = [
  /(?:https?:\/\/|www\.)[^\s]+/gi,
  /\b(?:t\.me|telegram\.me|wa\.me|chat\.whatsapp\.com|youtube\.com|youtu\.be|facebook\.com|fb\.watch|fb\.com|instagram\.com|instagr\.am|twitter\.com|x\.com|tiktok\.com|discord\.gg|discord\.com\/invite|bit\.ly|tinyurl\.com|goo\.gl|cutt\.ly|rb\.gy)\b[^\s]*/gi,
  /\b[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.(?:com|net|org|io|co|me|tv|gg|xyz|info|biz|app|dev|ai|ly|link|online|site|store|tech)(?:\/[^\s]*)?\b/gi,
];

function findMatchedLinks(text: string): string[] {
  if (!text) return [];
  const matches = new Set<string>();
  for (const pattern of LINK_PATTERNS) {
    const found = text.match(pattern);
    if (found) {
      for (const item of found) {
        matches.add(item);
      }
    }
  }
  return Array.from(matches);
}

function containsLink(text: string): boolean {
  return findMatchedLinks(text).length > 0;
}

function extractMessageText(message: proto.IMessage | null | undefined): string {
  if (!message) return '';
  const unwrapped =
    message.ephemeralMessage?.message ||
    message.viewOnceMessage?.message ||
    message.viewOnceMessageV2?.message ||
    message.documentWithCaptionMessage?.message ||
    message;

  return (
    unwrapped.conversation ||
    unwrapped.extendedTextMessage?.text ||
    unwrapped.imageMessage?.caption ||
    unwrapped.videoMessage?.caption ||
    unwrapped.documentMessage?.caption ||
    unwrapped.buttonsResponseMessage?.selectedDisplayText ||
    unwrapped.listResponseMessage?.title ||
    ''
  ).trim();
}

function extractDigits(jid: string | undefined | null): string {
  if (!jid) return '';
  const normalized = jidNormalizedUser(jid);
  return normalized.split('@')[0].split(':')[0].replace(/\D/g, '');
}

function isOwnerOrSelf(msg: WAMessage, sock: WASocket): boolean {
  if (msg.key.fromMe) return true;
  const ownerNumber = (process.env.OWNER_NUMBER || '').replace(/\D/g, '');
  const botDigits = extractDigits(sock.user?.id);
  const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
  const pairingDigits = extractDigits(currentPairingPhone);

  const candidates = [
    extractDigits(msg.key.participant || msg.key.remoteJid),
    extractDigits((msg.key as { participantAlt?: string }).participantAlt),
    extractDigits((msg.key as { remoteJidAlt?: string }).remoteJidAlt),
  ].filter(Boolean);

  for (const digits of [...candidates]) {
    const mappedPn = lidToPhoneCache.get(digits);
    if (mappedPn) candidates.push(mappedPn);
  }

  return candidates.some(
    (digits) =>
      (Boolean(ownerNumber) && digits === ownerNumber) ||
      (Boolean(botDigits) && digits === botDigits) ||
      (Boolean(botLidDigits) && digits === botLidDigits) ||
      (Boolean(pairingDigits) && digits === pairingDigits)
  );
}

async function getCachedGroupMetadata(sock: WASocket, groupJid: string): Promise<GroupMetadata> {
  const cached = groupMetadataCache.get(groupJid);
  if (cached && cached.expiresAt > Date.now()) {
    return cached.metadata;
  }
  try {
    const metadata = await withTimeout(
      sock.groupMetadata(groupJid),
      8_000,
      'Group metadata lookup'
    );
    groupMetadataCache.set(groupJid, {
      metadata,
      expiresAt: Date.now() + 30_000,
    });
    void recordParticipantsFromMetadataAsync(sock, groupJid, metadata);
    return metadata;
  } catch (err) {
    if (cached?.metadata) {
      return cached.metadata;
    }
    throw err;
  }
}

function isParticipantAdmin(
  metadata: GroupMetadata,
  targetJid: string | undefined | null,
  targetLid: string | undefined | null = null
): boolean {
  const rawTargets = [extractDigits(targetJid), extractDigits(targetLid)].filter(Boolean);
  if (rawTargets.length === 0) return false;

  const targetSet = new Set<string>(rawTargets);
  for (const d of rawTargets) {
    const pn = lidToPhoneCache.get(d);
    if (pn) targetSet.add(pn);
    const lid = phoneToLidCache.get(d);
    if (lid) targetSet.add(lid);
  }

  return metadata.participants.some((participant) => {
    if (participant.admin !== 'admin' && participant.admin !== 'superadmin') {
      return false;
    }
    const pExtra = participant as { lid?: string; phoneNumber?: string };
    const pDigits = [
      extractDigits(participant.id),
      extractDigits(pExtra.lid),
      extractDigits(pExtra.phoneNumber),
    ].filter(Boolean);

    return pDigits.some((d) => {
      if (targetSet.has(d)) return true;
      const mappedPn = lidToPhoneCache.get(d);
      if (mappedPn && targetSet.has(mappedPn)) return true;
      const mappedLid = phoneToLidCache.get(d);
      return Boolean(mappedLid && targetSet.has(mappedLid));
    });
  });
}

async function askGemini(query: string): Promise<string> {
  const sysPrompt =
    'You are a helpful, concise, and intelligent WhatsApp AI assistant. Format responses cleanly for mobile reading using plain text or simple WhatsApp formatting (*bold*, _italic_, bullet points). Keep answers accurate and easy to read.';

  if (geminiPool.hasKeys()) {
    try {
      const { value: response, keySlot } = await geminiPool.executeWithRotation(
        (client) =>
          withTimeout(
            client.models.generateContent({
              model: 'gemini-4-hydrogen',
              contents: query,
              config: {
                thinkingConfig: { thinkingLevel: ThinkingLevel.LOW },
                systemInstruction: sysPrompt,
              },
            }),
            8_000,
            'Gemini .ai command'
          ),
        (rot) => {
          tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
          pushLog(
            'gemini',
            `Key #${rot.fromSlot}->#${rot.toSlot}`,
            `Rotated Gemini key (${rot.fromSlot}/${rot.totalSlots} -> ${rot.toSlot}/${rot.totalSlots}): ${rot.reason.slice(0, 90)}`,
            'info'
          );
        },
        { maxTotalMs: 12_000 }
      );

      const um = response?.usageMetadata;
      if (um && (um.totalTokenCount || um.promptTokenCount || um.candidatesTokenCount)) {
        tokenTelemetry.recordUsage({
          provider: 'gemini',
          model: 'gemini-4-hydrogen',
          keySlot,
          category: 'command',
          promptTokens: Number(um.promptTokenCount || 0),
          completionTokens: Number(um.candidatesTokenCount || 0),
          totalTokens: Number(
            um.totalTokenCount || (um.promptTokenCount || 0) + (um.candidatesTokenCount || 0)
          ),
        });
      }

      const text = response?.text?.trim();
      if (text) return text;
    } catch {
      // fall through to open-source failover pools
    }
  }

  if (groqReader.hasKeys()) {
    try {
      const res = await groqReader.generateRawCompletion({ systemPrompt: sysPrompt, userPrompt: query, maxTokens: 600 });
      if (res.usage) {
        tokenTelemetry.recordUsage({ provider: 'groq', model: res.modelUsed, keySlot: res.keySlotUsed, category: 'command', ...res.usage });
      }
      if (res.content) return res.content;
    } catch {
      // continue
    }
  }
  if (openRouterReader.hasKeys()) {
    try {
      const res = await openRouterReader.generateAgentStepPlan({ systemPrompt: sysPrompt, transcript: query });
      if (res.usage) {
        tokenTelemetry.recordUsage({ provider: 'openrouter', model: res.modelUsed, keySlot: 1, category: 'command', ...res.usage });
      }
      if (res.content?.trim()) return res.content.trim();
    } catch {
      // continue
    }
  }
  if (huggingFaceReader.hasKeys()) {
    try {
      const res = await huggingFaceReader.generateRawCompletion({
        systemPrompt: sysPrompt,
        userPrompt: query,
        timeoutMs: 18_000,
        maxTokens: 600,
      });
      if (res.usage) {
        tokenTelemetry.recordUsage({ provider: 'huggingface', model: res.modelUsed, keySlot: res.keySlotUsed, category: 'command', ...res.usage });
      }
      if (res.content) return res.content;
    } catch {
      // fall through
    }
  }

  throw new Error('No AI provider (Gemini / Groq / OpenRouter / HuggingFace) responded.');
}

async function sendTrackedMessage(
  sock: WASocket,
  jid: string,
  content: { text: string; mentions?: string[] },
  options?: { quoted?: WAMessage; bypassHarnessApproval?: boolean }
) {
  const botDigits = extractDigits(sock.user?.id);
  const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
  const targetDigits = extractDigits(jid);
  const isSelfChat =
    !isJidGroup(jid) &&
    Boolean(targetDigits) &&
    ((Boolean(botDigits) && targetDigits === botDigits) ||
      (Boolean(botLidDigits) && targetDigits === botLidDigits) ||
      (Boolean(currentPairingPhone) && targetDigits === extractDigits(currentPairingPhone)));

  const daily = getDailyReplyStats();
  const audit = harnessSuite.polishAndAuditOutboundReply({
    jid,
    rawText: content.text,
    isSelfChat,
    dailyCount: daily.count,
    dailyLimit: daily.limit,
  });

  if (audit.requiresOwnerApproval && !options?.bypassHarnessApproval && !isSelfChat) {
    const apr = harnessSuite.enqueueApproval(
      jid,
      extractDigits(jid) || jid,
      audit.text,
      audit.approvalReason || 'High-stakes reply held for owner approval.'
    );
    pushLog(
      'system',
      'Harness #089/#101 Guard',
      `Held outbound reply (${apr.id}) for owner approval: ${apr.reason}`,
      'blocked'
    );
    return undefined;
  }

  // Priority A Anti-Ban Guard: Dual rolling outbound rate limiter + similarity hash guard
  // (Owner Self-Chat & explicit owner bypasses are never blocked.)
  let outboundText = audit.text;
  if (!isSelfChat && !options?.bypassHarnessApproval) {
    const rate = outboundRateLimiter.checkAndRecord(jid);
    if (!rate.allowed) {
      pushLog(
        'system',
        'Anti-Ban Rate Guard',
        `Throttled outbound (${rate.reason}, global60s=${rate.globalCount60s}, wait=${Math.round(rate.waitMs / 1000)}s).`,
        'blocked'
      );
      return undefined;
    }
    const sim = outboundSimilarityGuard.inspectAndHumanize(jid, outboundText);
    if (sim.duplicateAcrossRecipients) {
      outboundText = sim.text;
      pushLog(
        'system',
        'Anti-Ban Hash Guard',
        `Applied subtle variation to repeated reply across ${sim.repeatCount} recipients.`,
        'info'
      );
    }
  }

  const finalContent = { ...content, text: outboundText };
  try {
    const sent = await withTimeout(
      sock.sendMessage(jid, finalContent, options),
      20_000,
      'WhatsApp sendMessage'
    );
    const sentId = sent?.key?.id;
    if (sentId) {
      botSentMessageIds.add(sentId);
      if (botSentMessageIds.size > 500) {
        const first = botSentMessageIds.values().next().value;
        if (first) botSentMessageIds.delete(first);
      }
    }
    return sent;
  } catch (err) {
    if (!isSelfChat) {
      harnessSuite.enqueueDeadLetter(jid, audit.text, (err as Error).message || 'sendMessage failed');
    }
    throw err;
  }
}

function getOwnerSelfChatJid(sock: WASocket | null): string {
  const pn = normalizePhoneForWa(sock?.user?.id || currentPairingPhone);
  if (pn) return `${pn}@s.whatsapp.net`;
  const rawUser = sock?.user?.id ? jidNormalizedUser(sock.user.id) : '';
  return rawUser || '';
}

function trackBotSentMsgId(id: string | null | undefined) {
  if (!id) return;
  botSentMessageIds.add(id);
  if (botSentMessageIds.size > 500) {
    const first = botSentMessageIds.values().next().value;
    if (first) botSentMessageIds.delete(first);
  }
}

function parseOwnerApprovalReplyDecision(rawText: string): boolean | null {
  const clean = String(rawText || '').trim();
  if (!clean) return null;
  if (
    /^(?:✅|👍|✔|👌|💯|ok|okay|yes|y|yep|yeah|approve|approved|accept|confirm|do it|send|go|হ্যাঁ|হ্যা|হা|অ্যাপ্রুভ|অনুমোদন|করো|কর|পাঠাও|পাঠিয়ে\s*দাও|ঠিক\s*আছে)$/iu.test(
      clean
    )
  ) {
    return true;
  }
  if (
    /^(?:❌|👎|✖|🚫|🛑|no|n|nope|reject|rejected|cancel|decline|stop|abort|না|বাতিল|বাতিল\s*করো|বন্ধ|পাঠাবেন?\s*না|করবেন?\s*না)$/iu.test(
      clean
    )
  ) {
    return false;
  }
  return null;
}

function decodeWhatsAppPollApprovalDecision(params: {
  item: PendingApprovalItem;
  sock: WASocket;
  remoteJid: string;
  pollUpdateMsg: proto.Message.IPollUpdateMessage;
}): boolean | null {
  const { item, sock, remoteJid, pollUpdateMsg } = params;
  if (!item.pollEncKeyBase64 || !item.pollOptions || item.pollOptions.length < 2) return null;
  if (!pollUpdateMsg.vote?.encPayload || !pollUpdateMsg.vote?.encIv) return null;
  const pollMsgId = pollUpdateMsg.pollCreationMessageKey?.id || item.pollMessageId || '';
  if (!pollMsgId) return null;

  const encKey = Buffer.from(item.pollEncKeyBase64, 'base64');
  const candidateJids = Array.from(
    new Set(
      [
        sock.user?.id ? jidNormalizedUser(sock.user.id) : '',
        (sock.user as { lid?: string } | undefined)?.lid
          ? jidNormalizedUser((sock.user as { lid?: string }).lid!)
          : '',
        remoteJid ? jidNormalizedUser(remoteJid) : '',
        getOwnerSelfChatJid(sock),
      ].filter(Boolean)
    )
  );

  for (const creatorJid of candidateJids) {
    for (const voterJid of candidateJids) {
      try {
        const decrypted = decryptPollVote(
          {
            encPayload: pollUpdateMsg.vote.encPayload,
            encIv: pollUpdateMsg.vote.encIv,
          },
          {
            pollCreatorJid: creatorJid,
            pollMsgId,
            pollEncKey: encKey,
            voterJid,
          }
        );
        const selectedHex = new Set(
          (decrypted.selectedOptions || []).map((opt) => Buffer.from(opt).toString('hex'))
        );
        if (selectedHex.size === 0) continue;
        const approveHex = crypto
          .createHash('sha256')
          .update(Buffer.from(item.pollOptions[0]))
          .digest('hex');
        const rejectHex = crypto
          .createHash('sha256')
          .update(Buffer.from(item.pollOptions[1]))
          .digest('hex');
        if (selectedHex.has(approveHex)) return true;
        if (selectedHex.has(rejectHex)) return false;
      } catch {
        // Try next creator/voter JID permutation
      }
    }
  }
  return null;
}

async function dispatchWhatsAppApprovalCard(
  item: PendingApprovalItem
): Promise<{ cardSent: boolean; pollSent: boolean }> {
  if (!item || item.status !== 'pending') {
    return { cardSent: false, pollSent: false };
  }
  if (item.cardMessageId || item.pollMessageId) {
    return { cardSent: Boolean(item.cardMessageId), pollSent: Boolean(item.pollMessageId) };
  }
  const sock = currentSocket;
  if (!sock || botStatus !== 'connected') {
    return { cardSent: false, pollSent: false };
  }
  const selfJid = getOwnerSelfChatJid(sock);
  if (!selfJid) {
    return { cardSent: false, pollSent: false };
  }

  const toolLabel = item.actionPayload?.toolName || (item.jid.startsWith('agent:') ? item.jid.slice(6) : 'outbound_reply');
  const cardText = [
    '🛡️ *OWNER APPROVAL CARD*',
    '━━━━━━━━━━━━━━━━━━',
    `• কাজ: *${toolLabel}*`,
    `• টার্গেট: *${item.contactName}*`,
    `• কারণ: ${item.reason}`,
    `• প্রিভিউ: _${item.draftText.slice(0, 220)}_`,
    `• আইডি: \`${item.id}\``,
    '━━━━━━━━━━━━━━━━━━',
    '👆 অনুমোদন দিতে নিচের *Poll*-এ ট্যাপ করুন, অথবা এই কার্ডে *👍* রিঅ্যাকশন দিন / সোয়াইপ-রিপ্লাই করে *হ্যাঁ* লিখুন (বাতিল করতে *👎* বা *না*)।',
  ].join('\n');

  let cardMessageId: string | undefined;
  let pollMessageId: string | undefined;
  let pollEncKeyBase64: string | undefined;
  const pollOptions = [`✅ Approve (${item.id.slice(-6)})`, `❌ Reject (${item.id.slice(-6)})`];

  try {
    recentSelfBotTextCache.set(`${selfJid}|${cardText.slice(0, 80)}`, Date.now() + 25_000);
    const cardSent = await sock.sendMessage(selfJid, { text: cardText });
    cardMessageId = cardSent?.key?.id || undefined;
    trackBotSentMsgId(cardMessageId);
  } catch (err) {
    pushLog('system', 'Approval Card', `Text card failed: ${(err as Error).message.slice(0, 90)}`, 'info');
  }

  try {
    const pollSecret = crypto.randomBytes(32);
    pollEncKeyBase64 = pollSecret.toString('base64');
    const pollSent = await sock.sendMessage(selfJid, {
      poll: {
        name: `🛡️ অনুমোদন দিন: ${item.contactName.slice(0, 46)} (${toolLabel})`,
        values: pollOptions,
        selectableCount: 1,
        messageSecret: pollSecret,
      },
    });
    pollMessageId = pollSent?.key?.id || undefined;
    trackBotSentMsgId(pollMessageId);
  } catch (err) {
    pushLog('system', 'Approval Poll', `Poll card failed: ${(err as Error).message.slice(0, 90)}`, 'info');
  }

  if (cardMessageId || pollMessageId) {
    harnessSuite.attachApprovalCardMetadata(item.id, {
      cardMessageId,
      pollMessageId,
      pollOptions,
      pollEncKeyBase64,
    });
    pushLog(
      'system',
      'Approval Card',
      `Sent Self-Chat card (${item.id}) [text=${Boolean(cardMessageId)}, poll=${Boolean(pollMessageId)}]`,
      'success'
    );
  }

  return { cardSent: Boolean(cardMessageId), pollSent: Boolean(pollMessageId) };
}

async function resolveApprovalDecision(
  id: string,
  approve: boolean,
  auditSource: 'self_chat' | 'dashboard' | 'schedule' = 'dashboard'
): Promise<{
  ok: boolean;
  approval?: PendingApprovalItem;
  delivered: boolean;
  executionOk: boolean;
  executionSummary: string;
  message: string;
}> {
  const resolved = harnessSuite.resolveApproval(id, approve);
  if (resolved) {
    pendingSelfChatDraft = null;
  }
  if (!resolved) {
    return {
      ok: false,
      delivered: false,
      executionOk: false,
      executionSummary: 'Not found or already resolved',
      message: `⚠️ অ্যাপ্রুভাল আইডি "${id}" পাওয়া যায়নি বা আগেই প্রক্রিয়া সম্পন্ন হয়েছে।`,
    };
  }

  if (!approve) {
    liquidControlEngine.recordAudit({
      source: auditSource,
      goal: `Reject ${id}`,
      providerUsed: 'zero_token',
      modelUsed: 'approval_gate_101',
      latencyMs: 1,
      toolsUsed: ['approval_resolve'],
      snapshotId: null,
      status: 'completed',
      summary: `Rejected ${resolved.contactName}`,
    });
    return {
      ok: true,
      approval: resolved,
      delivered: false,
      executionOk: true,
      executionSummary: `Rejected ${resolved.contactName}`,
      message: `🛑 *বাতিল করা হয়েছে (${resolved.id}):* ${resolved.contactName}`,
    };
  }

  let delivered = false;
  let executionOk = false;
  let executionSummary = '';

  if (resolved.actionPayload && autonomousAgentEngine) {
    const execRes = await autonomousAgentEngine.executeApprovedToolAction(
      resolved.actionPayload.toolName,
      resolved.actionPayload.args
    );
    executionOk = execRes.ok;
    delivered = execRes.ok;
    executionSummary = execRes.summary;
  } else if (!resolved.jid.startsWith('agent:') && currentSocket && botStatus === 'connected') {
    try {
      const burst = await sendMicroBurstMessage(currentSocket, resolved.jid, resolved.draftText, {
        bypassHarnessApproval: true,
        microBurst: botConfig.microBurstReplyEnabled !== false,
        maxBubbles: 4,
      });
      delivered = burst.sentCount > 0;
      executionOk = burst.sentCount > 0;
      executionSummary = burst.sentCount > 0
        ? `Sent WhatsApp text to ${resolved.contactName}${burst.sentCount > 1 ? ` (${burst.sentCount} staggered bubbles)` : ''}`
        : `WhatsApp send did not complete for ${resolved.contactName}`;
    } catch (err) {
      delivered = false;
      executionOk = false;
      executionSummary = (err as Error).message || 'send failed';
    }
  } else {
    executionOk = true;
    executionSummary = resolved.jid.startsWith('agent:')
      ? `Approved ${resolved.contactName} (no executable payload attached)`
      : 'Approved (WhatsApp not connected)';
  }

  liquidControlEngine.recordAudit({
    source: auditSource,
    goal: `Approve & execute ${resolved.actionPayload?.toolName || 'reply'} (${id})`,
    providerUsed: 'zero_token',
    modelUsed: 'approval_gate_101',
    latencyMs: 1,
    toolsUsed: [resolved.actionPayload?.toolName || 'approval_resolve'],
    snapshotId: null,
    status: executionOk ? 'completed' : 'failed',
    summary: executionSummary || `Approved ${resolved.contactName}`,
  });

  const message = resolved.actionPayload
    ? executionOk
      ? `✅ *অনুমোদিত ও বাস্তবায়িত (${resolved.id}):* ${resolved.contactName}\n• ${executionSummary}`
      : `⚠️ *অনুমোদিত কিন্তু কার্যকর হয়নি (${resolved.id}):* ${executionSummary}`
    : delivered
      ? `✅ *অনুমোদিত ও পাঠানো হয়েছে (${resolved.id})* → ${resolved.contactName}`
      : `⚠️ *অনুমোদিত (${resolved.id}):* ${executionSummary}`;

  return {
    ok: executionOk,
    approval: resolved,
    delivered,
    executionOk,
    executionSummary,
    message,
  };
}

async function executeAndReportWhatsAppApprovalCardDecision(
  sock: WASocket,
  remoteJid: string,
  approvalId: string,
  approve: boolean,
  quotedMsg?: WAMessage
) {
  const outcome = await resolveApprovalDecision(approvalId, approve, 'self_chat');
  const replyText = outcome.message;
  recentSelfBotTextCache.set(`${remoteJid}|${replyText.slice(0, 80)}`, Date.now() + 25_000);
  const sent = await sendTrackedMessage(
    sock,
    remoteJid,
    { text: replyText },
    quotedMsg ? { quoted: quotedMsg, bypassHarnessApproval: true } : { bypassHarnessApproval: true }
  );
  trackBotSentMsgId(sent?.key?.id);
  recordSelfChatTurn({
    role: 'assistant',
    text: replyText,
    actionSummary: `${approve ? 'Approved' : 'Rejected'} ${approvalId} via WhatsApp Card`,
  });
  pushLog(
    'autoreply',
    'Approval Card',
    `${approve ? 'Approved' : 'Rejected'} ${approvalId} directly from WhatsApp Self-Chat`,
    outcome.ok ? 'success' : 'error'
  );
}

async function sendMicroBurstMessage(
  sock: WASocket,
  jid: string,
  fullText: string,
  options?: {
    quoted?: WAMessage;
    mentions?: string[];
    bypassHarnessApproval?: boolean;
    microBurst?: boolean;
    maxBubbles?: number;
    spreadSec?: number;
    randomizeDelays?: boolean;
    abortOnInboundSeq?: number;
    canonicalJid?: string;
  }
): Promise<{
  sentCount: number;
  sentMessages: Array<WAMessage | undefined>;
  bubblesUsed: string[];
  delaysUsedMs: number[];
}> {
  const bubbles = splitIntoHumanMicroBubbles(fullText, {
    enabled: options?.microBurst ?? botConfig.microBurstReplyEnabled !== false,
    maxBubbles: options?.maxBubbles ?? 4,
  });
  if (bubbles.length === 0) {
    return { sentCount: 0, sentMessages: [], bubblesUsed: [], delaysUsedMs: [] };
  }

  const delaysMs = computeStaggeredMicroBurstPlan(bubbles, {
    spreadSec: options?.spreadSec ?? botConfig.microBurstSpreadSec ?? 55,
    randomizeDelays: options?.randomizeDelays ?? botConfig.microBurstRandomizeDelays !== false,
  });

  const cleanJid = jid.split(':')[0];
  const cleanCanonical = (options?.canonicalJid || cleanJid).split(':')[0];
  const hasNewInbound = () => {
    if (options?.abortOnInboundSeq === undefined) return false;
    const cur = Math.max(
      latestInboundSeqByJid.get(cleanJid) || 0,
      latestInboundSeqByJid.get(cleanCanonical) || 0
    );
    return cur > options.abortOnInboundSeq;
  };
  const isTakeoverPaused = () =>
    Date.now() < Math.max(ownerTakeoverUntil.get(jid) || 0, ownerTakeoverUntil.get(cleanCanonical) || 0);

  const waitStaggeredPause = async (totalWaitMs: number): Promise<boolean> => {
    if (totalWaitMs <= 0) return true;
    const typingLeadMs = totalWaitMs > 3_200 ? Math.min(2_800, Math.round(totalWaitMs * 0.4)) : totalWaitMs;
    const silentWaitMs = Math.max(0, totalWaitMs - typingLeadMs);

    if (silentWaitMs > 0) {
      if (botConfig.humanTypingEnabled) {
        void sock.sendPresenceUpdate('paused', jid).catch(() => {});
      }
      let rem = silentWaitMs;
      while (rem > 0) {
        const chunk = Math.min(1000, rem);
        await sleep(chunk);
        rem -= chunk;
        if (isShuttingDown || currentSocket !== sock || isTakeoverPaused() || hasNewInbound()) {
          return false;
        }
      }
    }

    if (typingLeadMs > 0) {
      if (botConfig.humanTypingEnabled) {
        void sock.sendPresenceUpdate('composing', jid).catch(() => {});
      }
      let rem = typingLeadMs;
      while (rem > 0) {
        const chunk = Math.min(1000, rem);
        await sleep(chunk);
        rem -= chunk;
        if (isShuttingDown || currentSocket !== sock || isTakeoverPaused() || hasNewInbound()) {
          return false;
        }
      }
    }
    return true;
  };

  const sentMessages: Array<WAMessage | undefined> = [];
  try {
    for (let i = 0; i < bubbles.length; i++) {
      const bubble = bubbles[i];
      if (!bubble) continue;
      if (isShuttingDown || currentSocket !== sock || isTakeoverPaused()) break;
      if (i > 0 && hasNewInbound()) break;

      if (i > 0) {
        const okToContinue = await waitStaggeredPause(delaysMs[i] || 1200);
        if (!okToContinue) break;
      }

      const sent = await sendTrackedMessage(
        sock,
        jid,
        {
          text: bubble,
          ...(i === 0 && options?.mentions && options.mentions.length > 0 ? { mentions: options.mentions } : {}),
        },
        {
          ...(i === 0 && options?.quoted ? { quoted: options.quoted } : {}),
          ...(options?.bypassHarnessApproval ? { bypassHarnessApproval: true } : {}),
        }
      );
      if (!sent) {
        break;
      }
      sentMessages.push(sent);
    }
  } finally {
    if (botConfig.humanTypingEnabled) {
      void sock.sendPresenceUpdate('paused', jid).catch(() => {});
    }
  }
  return {
    sentCount: sentMessages.length,
    sentMessages,
    bubblesUsed: bubbles,
    delaysUsedMs: delaysMs,
  };
}

function normalizeFuzzyNameForMission(input: string): string {
  return String(input || '')
    .toLowerCase()
    .replace(/[\uFE00-\uFE0F\u200D]/g, '')
    .replace(/[^\p{L}\p{M}\p{N}\s]/gu, ' ')
    .replace(/ৎ/g, 'ত')
    .replace(/ড়/g, 'র')
    .replace(/ঢ়/g, 'র')
    .replace(/য়/g, 'য')
    .replace(/ঁ/g, '')
    .replace(/ং/g, 'ঙ')
    .replace(/\s+/g, ' ')
    .trim();
}

function findGroupByFuzzyQueryForMission(query: string): { jid: string; name: string } | null {
  const qLower = (query || '').trim().toLowerCase();
  const qFuzzy = normalizeFuzzyNameForMission(query);
  const groups = collectAllKnownGroupSummaries();
  if (!qLower || groups.length === 0) return null;

  const byJid = groups.find((g) => g.jid.toLowerCase() === qLower || qLower.includes(g.jid.toLowerCase()));
  if (byJid) return byJid;

  const sorted = [...groups].sort((a, b) => (b.name?.length || 0) - (a.name?.length || 0));
  const exact =
    sorted.find((g) => g.name && g.name.toLowerCase() === qLower) ||
    sorted.find((g) => g.name && g.name.length >= 2 && (qLower.includes(g.name.toLowerCase()) || g.name.toLowerCase().includes(qLower)));
  if (exact) return exact;

  for (const g of sorted) {
    const gf = normalizeFuzzyNameForMission(g.name);
    if (gf.length >= 2 && (qFuzzy.includes(gf) || gf.includes(qFuzzy))) return g;
  }

  const qTokens = qFuzzy.split(/\s+/).filter((w) => w.length >= 2);
  let best: { jid: string; name: string } | null = null;
  let bestScore = 0;
  for (const g of sorted) {
    const gTokens = normalizeFuzzyNameForMission(g.name).split(/\s+/).filter((w) => w.length >= 2);
    if (gTokens.length === 0 || qTokens.length === 0) continue;
    let hits = 0;
    for (const gt of gTokens) {
      if (qTokens.some((qt) => qt === gt || (qt.length >= 3 && gt.includes(qt)) || (gt.length >= 3 && qt.includes(gt)))) {
        hits += 1;
      }
    }
    const score = hits / Math.max(1, gTokens.length);
    if (hits >= 1 && score >= 0.5 && score > bestScore) {
      bestScore = score;
      best = g;
    }
  }
  return best;
}

async function deepScanChatHistoryForMission(
  targetJid: string,
  displayName: string
): Promise<{
  summary: MissionHistoryScanSummary;
  memory: ChatMemoryRecord | null;
  mergedTurns: ChatTurn[];
}> {
  const chatId = sanitizeId(targetJid);
  let memory = await ensureChatMemoryHydrated(chatId, targetJid, displayName);
  const sources = new Set<string>();

  if (currentSocket && botStatus === 'connected') {
    const anchor = chatScannerAnchors.getAnchor(targetJid);
    const beforeCount = getArchiveCount(targetJid);
    if (anchor && beforeCount < 8) {
      const cd = chatScannerAnchors.checkAndMarkPullCooldown(targetJid, 12_000);
      if (cd.allowed) {
        try {
          const sockAny = currentSocket as unknown as {
            fetchMessageHistory?: (
              count: number,
              oldestMsgKey: { remoteJid: string; fromMe: boolean; id: string; participant?: string },
              oldestMsgTimestamp: number
            ) => Promise<unknown>;
          };
          if (typeof sockAny.fetchMessageHistory === 'function') {
            await sockAny.fetchMessageHistory(
              35,
              {
                remoteJid: anchor.remoteJid,
                fromMe: anchor.fromMe,
                id: anchor.id,
                ...(anchor.participant ? { participant: anchor.participant } : {}),
              },
              anchor.timestampMs
            );
            await sleep(1400);
            if (getArchiveCount(targetJid) > beforeCount) {
              sources.add('WhatsAppLivePull');
            }
          }
        } catch {
          // non-fatal
        }
      }
    }
  }

  const collected: ChatTurn[] = [];
  if (memory?.turns?.length) {
    sources.add('RAM');
    collected.push(...memory.turns);
  }
  const arch = getArchiveTurns(targetJid);
  if (arch.length > 0) {
    sources.add('LocalArchive');
    collected.push(...arch);
  }
  if (isPostgresConfigured()) {
    const pgRec = await withTimeout(pgLoadSingleContact(chatId), 650, 'Mission PG Pre-Scan').catch(() => null);
    if (pgRec && Array.isArray((pgRec as { turns?: ChatTurn[] }).turns) && (pgRec as { turns: ChatTurn[] }).turns.length > 0) {
      sources.add('Postgres');
      collected.push(...(pgRec as { turns: ChatTurn[] }).turns);
    }
  }
  const fsTurns = await adminLoadSubCollection<ChatTurn>('chat_memories', chatId, 'messages', 40).catch(() => []);
  if (fsTurns.length > 0) {
    sources.add('Firebase');
    collected.push(...fsTurns);
  }

  const seen = new Set<string>();
  const mergedTurns: ChatTurn[] = [];
  for (const t of collected) {
    if (!t?.text) continue;
    const key = `${t.role}|${t.text.trim().slice(0, 80)}`;
    if (seen.has(key)) continue;
    seen.add(key);
    mergedTurns.push(t);
  }
  mergedTurns.sort((a, b) => Date.parse(a.timestamp || '') - Date.parse(b.timestamp || ''));

  const card = adaptiveEngine.getContactCard(targetJid);
  const mappedPronoun: 'tui' | 'tumi' | 'apni' | 'unknown' =
    card?.preferredPronoun === 'tui' || card?.preferredPronoun === 'tumi' || card?.preferredPronoun === 'apni'
      ? card.preferredPronoun
      : 'unknown';
  const summary = summarizeScannedHistory({
    turns: mergedTurns,
    sources: Array.from(sources),
    contactName: displayName,
    detectedPronoun: mappedPronoun,
  });

  if (mergedTurns.length > 0 && (!memory || mergedTurns.length > (memory.turns?.length || 0))) {
    memory = {
      chatId,
      contactJid: targetJid,
      contactName: displayName,
      detectedDistrict: memory?.detectedDistrict || 'Standard',
      lastSummary: memory?.lastSummary || summary.lastTopicSummary,
      turns: mergedTurns.slice(-20),
      updatedAt: mergedTurns[mergedTurns.length - 1]?.timestamp || new Date().toISOString(),
    };
    chatMemories[chatId] = memory;
  }

  return { summary, memory, mergedTurns };
}

async function launchConversationalChatMission(params: {
  targetPhoneOrNameOrGroup: string;
  goal: string;
  scope?: 'auto' | 'dm' | 'group_funnel';
  channelUrl?: string;
  archetype?: ChatMissionArchetype;
  languageStyle?: MissionLanguageStyle;
  microBurstEnabled?: boolean;
  autoDmWarmResponders?: boolean;
}): Promise<{
  ok: boolean;
  missionId?: string;
  mission?: ChatMissionRecord;
  knockBubbles?: string[];
  message: string;
  knockPreview?: string;
  scannedTurns?: number;
}> {
  const targetQuery = String(params.targetPhoneOrNameOrGroup || '').trim();
  const goal = String(params.goal || '').trim();
  if (!targetQuery || !goal) {
    return { ok: false, message: '⚠️ মিশন শুরু করতে প্রাপকের নাম/নাম্বার/গ্রুপ এবং স্পষ্ট উদ্দেশ্য (goal) দিন।' };
  }

  const directoryContacts = collectDirectoryContacts();
  let resolvedScope: ChatMissionScope = params.scope === 'group_funnel' ? 'group_funnel' : 'dm';
  let resolvedJid = '';
  let resolvedPhone = '';
  let resolvedName = '';

  const matchedGroup = params.scope !== 'dm' ? findGroupByFuzzyQueryForMission(targetQuery) : null;
  if (params.scope === 'group_funnel' || (params.scope !== 'dm' && matchedGroup)) {
    if (!matchedGroup) {
      return { ok: false, message: `⚠️ "${targetQuery}" নামে কোনো পরিচিত WhatsApp গ্রুপ পাওয়া যায়নি। আগে *স্ক্যান করো* দিয়ে গ্রুপ সিঙ্ক করুন।` };
    }
    resolvedScope = 'group_funnel';
    resolvedJid = matchedGroup.jid;
    resolvedName = matchedGroup.name;
  } else {
    resolvedScope = 'dm';
    const cleanDigits = normalizePhoneForWa(targetQuery);
    if (targetQuery.includes('@') && !targetQuery.endsWith('@g.us')) {
      resolvedJid = targetQuery.split(':')[0];
      resolvedPhone = extractPhoneDigitsOnly(resolvedJid);
    } else if (cleanDigits.length >= 8) {
      resolvedPhone = cleanDigits;
      resolvedJid = `${cleanDigits}@s.whatsapp.net`;
      const existingDir = directoryContacts.find(
        (c) => normalizePhoneForWa(c.phone || c.jid).slice(-10) === cleanDigits.slice(-10)
      );
      if (existingDir) {
        resolvedJid = existingDir.jid || resolvedJid;
        resolvedName = existingDir.name;
      } else {
        const saved = await saveUnsavedContactAndStartChat({
          phoneOrQuery: cleanDigits,
          startLongChat: true,
          note: `Mission: ${goal.slice(0, 120)}`,
        });
        if (saved.ok && saved.jid) {
          resolvedJid = saved.jid;
          resolvedPhone = saved.phone || cleanDigits;
          resolvedName = saved.name;
        }
      }
    } else {
      const qLower = targetQuery.toLowerCase();
      const hit =
        directoryContacts.find((c) => c.name.toLowerCase() === qLower) ||
        directoryContacts.find(
          (c) => c.name.length >= 2 && (c.name.toLowerCase().includes(qLower) || qLower.includes(c.name.toLowerCase()))
        );
      if (hit) {
        resolvedJid = hit.jid || (hit.phone ? `${normalizePhoneForWa(hit.phone)}@s.whatsapp.net` : '');
        resolvedPhone = normalizePhoneForWa(hit.phone || hit.jid);
        resolvedName = hit.name;
      }
    }
    if (!resolvedName) {
      resolvedName = resolvedPhone ? `+${resolvedPhone}` : targetQuery;
    }
  }

  if (!resolvedJid) {
    return {
      ok: false,
      message: `⚠️ "${targetQuery}" নামে কোনো কন্টাক্ট বা গ্রুপ পাওয়া যায়নি। পুরো ফোন নাম্বার বা সঠিক গ্রুপের নাম দিন।`,
    };
  }

  // 1. Pre-Knock Deep History Scan across RAM, Disk Archive, Postgres, Firebase & WhatsApp Phone
  const preScan = await deepScanChatHistoryForMission(resolvedJid, resolvedName);

  // 2. Resolve Channel URL if explicitly provided, embedded in goal, or stored in Realtime Hub
  const urlInGoal = goal.match(/https?:\/\/(?:www\.)?(?:whatsapp\.com\/channel\/|chat\.whatsapp\.com\/)[^\s]+/i)?.[0] || '';
  const channelFallback = realtimeHub.getChannels(5)[0]?.name || '';
  const resolvedChannelUrl = (params.channelUrl || urlInGoal || '').trim();

  // 3. Create Active Mission Record
  const mission = chatMissionEngine.createOrReplaceMission({
    scope: resolvedScope,
    targetJid: resolvedJid,
    targetPhone: resolvedPhone,
    targetName: resolvedName,
    goal,
    channelUrl: resolvedChannelUrl,
    languageStyle: params.languageStyle || 'english_banglish_mix',
    microBurstEnabled: params.microBurstEnabled ?? botConfig.microBurstReplyEnabled !== false,
    autoDmWarmResponders: params.autoDmWarmResponders !== false,
    historyScan: preScan.summary,
  });

  // Sync long_engage for DM missions so cooldowns/context stay lively
  if (resolvedScope === 'dm') {
    const nextPolicies = normalizeContactPolicies([
      ...(botConfig.contactPolicies || []).filter(
        (p) =>
          p.jid !== resolvedJid &&
          (!resolvedPhone || normalizePhoneForWa(p.phone || p.jid).slice(-10) !== resolvedPhone.slice(-10))
      ),
      {
        id: sanitizeId(`cpol_msn_${mission.id}`),
        name: resolvedName,
        phone: resolvedPhone,
        jid: resolvedJid,
        mode: 'long_engage' as ContactPolicyMode,
        note: `Mission (${mission.archetype}): ${goal.slice(0, 140)}`,
        updatedAt: new Date().toISOString(),
      },
    ]);
    botConfig = normalizeConfig({ ...botConfig, contactPolicies: nextPolicies, configUpdatedAt: new Date().toISOString() });
    persistConfig(true);
  }

  // 4. Craft Context-Aware 1st-Person Opening Knock in English + Banglish Mix
  const knockDirective = chatMissionEngine.buildMissionSystemDirective(mission, {
    isOpeningKnock: true,
    channelSummaryHint: channelFallback,
  });
  const craftedKnock = await generateDirectCommandText({
    keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
    groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
    openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
    huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
    onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
    settings: botConfig,
    actionType: resolvedScope === 'group_funnel' ? 'group_mention' : 'dm_knock',
    targetName: resolvedName,
    groupName: resolvedScope === 'group_funnel' ? resolvedName : undefined,
    instruction: goal,
    memory: preScan.memory,
    fullChronologicalTurns: preScan.mergedTurns.slice(-32),
    useAiCraft: true,
    missionDirective: knockDirective,
    isFirstKnockEnglishBanglish: true,
  });

  if (
    craftedKnock.tokenUsage &&
    (craftedKnock.providerUsed === 'gemini' ||
      craftedKnock.providerUsed === 'groq' ||
      craftedKnock.providerUsed === 'openrouter' ||
      craftedKnock.providerUsed === 'huggingface')
  ) {
    tokenTelemetry.recordUsage({
      provider: craftedKnock.providerUsed,
      model: craftedKnock.tokenUsage.model,
      keySlot: craftedKnock.keySlotUsed,
      category: resolvedScope === 'group_funnel' ? 'group' : 'dm',
      promptTokens: craftedKnock.tokenUsage.promptTokens,
      completionTokens: craftedKnock.tokenUsage.completionTokens,
      totalTokens: craftedKnock.tokenUsage.totalTokens,
    });
  }

  // 5. Deliver Opening Knock via Micro-Burst Short Broken Bubbles
  let deliveredCount = 0;
  let bubblesSent: string[] = [];
  if (currentSocket && botStatus === 'connected') {
    if (botConfig.humanTypingEnabled) {
      void currentSocket.sendPresenceUpdate('composing', resolvedJid).catch(() => {});
      await sleep(550);
    }
    try {
      const burst = await sendMicroBurstMessage(currentSocket, resolvedJid, craftedKnock.messageText, {
        bypassHarnessApproval: true,
        microBurst: mission.microBurstEnabled,
        maxBubbles: 4,
      });
      deliveredCount = burst.sentCount;
      bubblesSent = burst.bubblesUsed;
      if (deliveredCount > 0) {
        dailyReplyCount += deliveredCount;
      }
    } finally {
      if (botConfig.humanTypingEnabled) {
        void currentSocket.sendPresenceUpdate('paused', resolvedJid).catch(() => {});
      }
    }
  } else {
    bubblesSent = splitIntoHumanMicroBubbles(craftedKnock.messageText, {
      enabled: mission.microBurstEnabled,
      maxBubbles: 4,
    });
  }

  chatMissionEngine.recordKnockSent(mission.id, craftedKnock.messageText);
  await recordZeroTokenMediaExchange({
    chatJid: resolvedJid,
    displayName: resolvedName,
    isGroup: resolvedScope === 'group_funnel',
    senderNameInGroup: resolvedScope === 'group_funnel' ? botConfig.ownerName || 'Owner' : undefined,
    incomingSummary: `[Mission Knock · ${mission.archetype}]: ${goal.slice(0, 120)}`,
    replyText: craftedKnock.messageText,
  });

  pushLog(
    'autoreply',
    `Mission · ${resolvedName}`,
    `Started ${mission.archetype} (${mission.id}) · Scanned ${preScan.summary.scannedTurnsCount} turns · Knocked in ${bubblesSent.length} bubble(s) (${deliveredCount > 0 ? 'Live' : 'Queued'})`,
    deliveredCount > 0 ? 'success' : 'info'
  );

  const previewLines = bubblesSent.map((b, i) => `   ${i + 1}. "${b}"`).join('\n');
  return {
    ok: true,
    missionId: mission.id,
    mission,
    knockBubbles: bubblesSent,
    knockPreview: craftedKnock.messageText,
    scannedTurns: preScan.summary.scannedTurnsCount,
    message: [
      `🎯 *কনভার্সেশনাল মিশন চালু হয়েছে! (${mission.id})*`,
      `• টার্গেট: *${resolvedName}* (${resolvedScope === 'group_funnel' ? 'Group Funnel' : 'Private DM'} · \`${mission.archetype}\`)`,
      `• প্রি-নক ইতিহাস স্ক্যান: *${preScan.summary.scannedTurnsCount}টি মেসেজ* (সম্বোধন: *${preScan.summary.detectedPronoun}*${preScan.summary.scannedSources.length ? ` · ${preScan.summary.scannedSources.join('+')}` : ''})`,
      `• পাঠানো নক (${deliveredCount > 0 ? `${deliveredCount}টি লাইভ বাবল` : 'ড্রাফট — WhatsApp অফলাইন'}):\n${previewLines}`,
      `• চলমান মোড: ওপাশ থেকে রিপ্লাই আসা মাত্রই আমি হুবহু আপনার মতো (English+Banglish/Bangla মিক্সে) *প্রতিটা কথা ধরে ধরে* মিশনটি এগিয়ে নেব। থামাতে লিখুন: *"মিশন পজ: ${resolvedName}"*`,
    ].join('\n'),
  };
}

async function manageConversationalMissionsAction(params: {
  action: 'list' | 'pause' | 'resume' | 'complete' | 'delete';
  missionIdOrTarget?: string;
}): Promise<{ ok: boolean; message: string }> {
  const all = chatMissionEngine.listMissions();
  if (params.action === 'list') {
    if (all.length === 0) {
      return {
        ok: true,
        message: 'ℹ️ এখনো কোনো কনভার্সেশনাল নক মিশন চালু করা হয়নি। শুরু করতে বলুন: *"017... কে নক দিয়ে ডিল/গল্প মিশন শুরু করো"*।',
      };
    }
    return {
      ok: true,
      message:
        `🎯 *কনভার্সেশনাল মিশনসমূহ (${all.length}টি):*\n` +
        all
          .slice(0, 12)
          .map((m, i) => {
            const warmCount = Object.values(m.warmResponders || {}).filter((w) => w.isWarmLead).length;
            return `${i + 1}. *${m.targetName}* (\`${m.id}\`) — *${m.status.toUpperCase()}*\n   ◦ ধরন: ${m.archetype} | স্ক্যান: ${m.historyScan?.scannedTurnsCount || 0} msg | উত্তর: ${m.targetRepliesCount}/${m.botTurnsCount}${warmCount ? ` | ওয়ার্ম লিড: ${warmCount}` : ''}\n   ◦ লক্ষ্য: _${m.goal.slice(0, 80)}_`;
          })
          .join('\n'),
    };
  }

  const needle = (params.missionIdOrTarget || '').trim();
  if (!needle) {
    return { ok: false, message: '⚠️ কোন মিশনটি আপডেট করবেন তার নাম, নাম্বার বা ID লিখুন।' };
  }

  if (params.action === 'delete') {
    const match =
      chatMissionEngine.getMission(needle) ||
      all.find(
        (m) =>
          m.targetName.toLowerCase().includes(needle.toLowerCase()) ||
          (needle.replace(/\D/g, '').length >= 7 && m.targetPhone.endsWith(needle.replace(/\D/g, '').slice(-10)))
      );
    if (!match || !chatMissionEngine.deleteMission(match.id)) {
      return { ok: false, message: `⚠️ "${needle}" নামে কোনো মিশন পাওয়া যায়নি।` };
    }
    return { ok: true, message: `🗑️ মিশন *${match.targetName}* (\`${match.id}\`) ডিলিট করা হয়েছে।` };
  }

  const nextStatus: ChatMissionStatus =
    params.action === 'pause' ? 'paused' : params.action === 'resume' ? 'active' : 'completed';
  const updated = chatMissionEngine.updateMissionStatus(
    needle,
    nextStatus,
    `Updated by owner (${params.action})`
  );
  if (!updated) {
    return { ok: false, message: `⚠️ "${needle}" নামে কোনো মিশন পাওয়া যায়নি।` };
  }
  return {
    ok: true,
    message: `✅ মিশন *${updated.targetName}* (\`${updated.id}\`) → *${updated.status.toUpperCase()}* করা হয়েছে।`,
  };
}

async function ensureChatMemoryHydrated(
  chatId: string,
  contactJid: string,
  contactName: string
): Promise<ChatMemoryRecord | null> {
  const existing = chatMemories[chatId];
  if (existing && existing.turns.length > 0) {
    return existing;
  }

  // 1. Check local unlimited archive first (0ms)
  const localArchive = getArchiveTurns(chatId);
  if (localArchive.length > 0) {
    const hydrated: ChatMemoryRecord = {
      chatId,
      contactJid,
      contactName: existing?.contactName || contactName || 'Contact',
      detectedDistrict: existing?.detectedDistrict || 'Standard',
      lastSummary:
        existing?.lastSummary ||
        buildZeroTokenMemorySummary({
          contactName: existing?.contactName || contactName || 'Contact',
          contactJid,
          isGroup: Boolean(isJidGroup(contactJid)),
          turns: localArchive.slice(-20),
          archiveCount: localArchive.length,
          ownerName: botConfig.ownerName,
        }),
      turns: localArchive.slice(-20),
      updatedAt: localArchive[localArchive.length - 1]?.timestamp || new Date().toISOString(),
    };
    chatMemories[chatId] = hydrated;
    return hydrated;
  }

  // 2. Check Neon PostgreSQL on demand (bounded 450ms so replies never stall)
  if (isPostgresConfigured()) {
    const pgRecord = await withTimeout(pgLoadSingleContact(chatId), 450, 'Postgres contact load').catch(
      () => null
    );
    if (pgRecord && (pgRecord.turns.length > 0 || pgRecord.lastSummary)) {
      const hydrated: ChatMemoryRecord = {
        ...pgRecord,
        contactJid: pgRecord.contactJid || contactJid,
        contactName: pgRecord.contactName || contactName || 'Contact',
        lastSummary:
          pgRecord.lastSummary ||
          buildZeroTokenMemorySummary({
            contactName: pgRecord.contactName || contactName || 'Contact',
            contactJid,
            isGroup: Boolean(isJidGroup(contactJid)),
            turns: pgRecord.turns,
            ownerName: botConfig.ownerName,
          }),
      };
      chatMemories[chatId] = hydrated;
      return hydrated;
    }
  }

  // 3. Check Firestore chat_memories on demand (bounded 450ms)
  const fsDoc = await withTimeout(
    adminLoadDocument<ChatMemoryRecord>('chat_memories', chatId),
    450,
    'Firestore contact load'
  ).catch(() => null);
  if (fsDoc && (Array.isArray(fsDoc.turns) && fsDoc.turns.length > 0 || fsDoc.lastSummary)) {
    const hydrated: ChatMemoryRecord = {
      chatId,
      contactJid: fsDoc.contactJid || contactJid,
      contactName: fsDoc.contactName || contactName || 'Contact',
      detectedDistrict: fsDoc.detectedDistrict || 'Standard',
      lastSummary: fsDoc.lastSummary || '',
      turns: Array.isArray(fsDoc.turns) ? fsDoc.turns.slice(-20) : [],
      updatedAt: fsDoc.updatedAt || new Date().toISOString(),
    };
    chatMemories[chatId] = hydrated;
    return hydrated;
  }

  return existing || null;
}

async function loadFullChronologicalHistory(
  chatId: string,
  contactJid: string,
  contactName: string,
  maxTurns = 40
): Promise<{
  memory: ChatMemoryRecord | null;
  turns: ChatTurn[];
  lastIncomingTurn: ChatTurn | null;
  lastAssistantTurn: ChatTurn | null;
  sources: string[];
}> {
  const memory = await ensureChatMemoryHydrated(chatId, contactJid, contactName);
  const sources: string[] = [];
  const rawTurns: ChatTurn[] = [];

  if (memory?.turns?.length) {
    sources.push('RAM');
    rawTurns.push(...memory.turns);
  }
  const archById = getArchiveTurns(chatId);
  const archByJid = contactJid && contactJid !== chatId ? getArchiveTurns(contactJid) : [];
  if (archById.length > 0 || archByJid.length > 0) {
    sources.push('LocalArchive');
    rawTurns.push(...archById, ...archByJid);
  }

  const [pgTurns, fsTurns] = await Promise.all([
    isPostgresConfigured()
      ? withTimeout(pgGetChatArchive(chatId, Math.max(45, maxTurns)), 450, 'Full PG Archive').catch(() => [] as ChatTurn[])
      : Promise.resolve([] as ChatTurn[]),
    withTimeout(adminLoadSubCollection<ChatTurn>('chat_memories', chatId, 'messages', 50), 450, 'Full Firestore Messages').catch(
      () => [] as ChatTurn[]
    ),
  ]);

  if (pgTurns.length > 0) {
    sources.push('Postgres');
    rawTurns.push(...pgTurns);
  }
  if (fsTurns.length > 0) {
    sources.push('Firebase');
    rawTurns.push(...fsTurns);
  }

  const seen = new Set<string>();
  const deduped: ChatTurn[] = [];
  for (const t of rawTurns) {
    if (!t || !t.text || !t.text.trim()) continue;
    const normRole = t.role === 'assistant' ? 'assistant' : 'user';
    const normText = t.text.trim().slice(0, 160);
    const tsBucket = (t.timestamp || '').slice(0, 15);
    const key = `${normRole}|${normText}|${tsBucket}`;
    if (seen.has(key)) continue;
    seen.add(key);
    deduped.push({
      role: normRole,
      text: t.text.trim(),
      timestamp: t.timestamp || new Date().toISOString(),
    });
  }

  deduped.sort((a, b) => (Date.parse(a.timestamp || '') || 0) - (Date.parse(b.timestamp || '') || 0));
  const windowTurns = deduped.slice(-maxTurns);
  const lastIncomingTurn = [...windowTurns].reverse().find((t) => t.role === 'user') || null;
  const lastAssistantTurn = [...windowTurns].reverse().find((t) => t.role === 'assistant') || null;

  // Keep RAM memory object updated while preserving firestore.rules turns.size() <= 20 cap
  if (windowTurns.length > 0) {
    const cappedRecent20 = windowTurns.slice(-20);
    if (!chatMemories[chatId]) {
      chatMemories[chatId] = {
        chatId,
        contactJid,
        contactName: contactName || 'Contact',
        detectedDistrict: memory?.detectedDistrict || 'Standard',
        lastSummary: memory?.lastSummary || '',
        turns: cappedRecent20,
        updatedAt: cappedRecent20[cappedRecent20.length - 1]?.timestamp || new Date().toISOString(),
      };
    } else if (cappedRecent20.length > chatMemories[chatId].turns.length) {
      chatMemories[chatId] = {
        ...chatMemories[chatId],
        turns: cappedRecent20,
        updatedAt: cappedRecent20[cappedRecent20.length - 1]?.timestamp || chatMemories[chatId].updatedAt,
      };
    }
  }

  return {
    memory: chatMemories[chatId] || memory,
    turns: windowTurns,
    lastIncomingTurn,
    lastAssistantTurn,
    sources,
  };
}

/**
 * Zero-Token Automatic Memory Summarizer:
 * Summarizes and saves conversation history deterministically with 0 AI API tokens,
 * reserving 100% of Gemini & OpenRouter quota purely for smart replies.
 */
function scheduleBackgroundSummaryRefresh(chatId: string) {
  if (isShuttingDown) return;
  const mem = chatMemories[chatId];
  if (!mem || mem.turns.length === 0) return;

  const now = Date.now();
  const lastRun = lastSummaryRefreshAt.get(chatId) || 0;
  if (summaryRefreshInFlight.has(chatId) || now - lastRun < 4_000) return;

  summaryRefreshInFlight.add(chatId);
  lastSummaryRefreshAt.set(chatId, now);

  try {
    const newSummary = buildZeroTokenMemorySummary({
      contactName: mem.contactName,
      contactJid: mem.contactJid,
      isGroup: Boolean(isJidGroup(mem.contactJid)),
      existingSummary: mem.lastSummary || '',
      turns: mem.turns,
      archiveCount: getArchiveCount(chatId),
      ownerName: botConfig.ownerName,
    });

    if (newSummary && newSummary !== mem.lastSummary) {
      mem.lastSummary = newSummary;
      mem.updatedAt = new Date().toISOString();
      persistMemories();
      void adminSaveDocument('chat_memories', chatId, {
        ownerId: activeCloudOwnerId,
        ...mem,
      });
      void pgSaveChatMemory(activeCloudOwnerId, mem, []);
    }
  } finally {
    summaryRefreshInFlight.delete(chatId);
  }
}

function recordPassiveIncomingTurn(
  remoteJid: string,
  senderOrGroupName: string,
  incomingText: string,
  isGroup: boolean,
  senderNameInGroup?: string
) {
  if (!incomingText || !incomingText.trim()) return;
  const chatId = sanitizeId(remoteJid);
  const existing = chatMemories[chatId];
  const nowIso = new Date().toISOString();
  const turnText = isGroup && senderNameInGroup ? `[${senderNameInGroup}]: ${incomingText}` : incomingText;
  const lastTurn = existing?.turns?.[existing.turns.length - 1];
  if (lastTurn && lastTurn.text === turnText && Date.now() - Date.parse(lastTurn.timestamp) < 5_000) {
    return;
  }

  const incomingTurn: ChatTurn = { role: 'user', text: turnText, timestamp: nowIso };
  const nextTurns = [...(existing?.turns || []), incomingTurn].slice(-20);
  const resolvedName = existing?.contactName || senderOrGroupName || extractDigits(remoteJid) || 'Contact';

  const updatedMemory: ChatMemoryRecord = {
    chatId,
    contactJid: remoteJid,
    contactName: resolvedName,
    detectedDistrict: existing?.detectedDistrict || 'Standard',
    lastSummary:
      buildZeroTokenMemorySummary({
        contactName: resolvedName,
        contactJid: remoteJid,
        isGroup,
        existingSummary: existing?.lastSummary || '',
        turns: nextTurns,
        archiveCount: getArchiveCount(chatId) + 1,
        ownerName: botConfig.ownerName,
      }) ||
      existing?.lastSummary ||
      '',
    turns: nextTurns,
    updatedAt: nowIso,
  };

  chatMemories[chatId] = updatedMemory;
  persistMemories();
  void adminSaveDocument('chat_memories', chatId, {
    ownerId: activeCloudOwnerId,
    ...updatedMemory,
  });
  void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, [incomingTurn]);
  archiveTurnToCloud(chatId, incomingTurn);
}

function archiveTurnToCloud(chatId: string, turn: ChatTurn) {
  const added = appendArchiveTurn(chatId, turn);
  if (!added) return;
  const msgId = sanitizeId(`msg_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`);
  void adminSaveSubDocument('chat_memories', chatId, 'messages', msgId, {
    ownerId: activeCloudOwnerId,
    chatId,
    role: turn.role,
    text: turn.text.slice(0, 4000),
    timestamp: turn.timestamp,
  });
}

function recordOwnerManualTurn(remoteJid: string, text: string, pushName?: string | null) {
  const chatId = sanitizeId(remoteJid);
  const existing = chatMemories[chatId];
  const nowIso = new Date().toISOString();
  const taggedText = `[Sir (নিজে)]: ${text}`;
  const lastTurn = existing?.turns?.[existing.turns.length - 1];
  if (lastTurn && lastTurn.text === taggedText && Date.now() - Date.parse(lastTurn.timestamp) < 10_000) {
    return;
  }

  const ownerTurn: ChatTurn = { role: 'assistant', text: taggedText, timestamp: nowIso };
  const nextTurns = [...(existing?.turns || []), ownerTurn].slice(-20);

  const updatedMemory: ChatMemoryRecord = {
    chatId,
    contactJid: remoteJid,
    contactName: existing?.contactName || pushName || extractDigits(remoteJid) || 'Contact',
    detectedDistrict: existing?.detectedDistrict || 'Standard',
    lastSummary: existing?.lastSummary || '',
    turns: nextTurns,
    updatedAt: nowIso,
  };
  chatMemories[chatId] = updatedMemory;
  persistMemories();
  void adminSaveDocument('chat_memories', chatId, {
    ownerId: activeCloudOwnerId,
    ...updatedMemory,
  });
  void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, [ownerTurn]);
  archiveTurnToCloud(chatId, ownerTurn);
  scheduleBackgroundSummaryRefresh(chatId);
}

function toTimestampIso(rawTs: unknown): string {
  if (typeof rawTs === 'number' && rawTs > 0) {
    const ms = rawTs < 1_000_000_000_000 ? rawTs * 1000 : rawTs;
    return new Date(ms).toISOString();
  }
  if (rawTs && typeof (rawTs as { toNumber?: () => number }).toNumber === 'function') {
    const num = (rawTs as { toNumber: () => number }).toNumber();
    if (num > 0) return new Date(num < 1_000_000_000_000 ? num * 1000 : num).toISOString();
  }
  return new Date().toISOString();
}

function ingestHistoryMessages(messages: WAMessage[]) {
  if (!Array.isArray(messages) || messages.length === 0) return;

  const grouped = new Map<
    string,
    { contactJid: string; contactName: string; items: Array<{ role: 'user' | 'assistant'; text: string; timestamp: string }> }
  >();

  for (const msg of messages) {
    const remoteJid = msg.key?.remoteJid;
    if (!remoteJid || remoteJid === 'status@broadcast' || remoteJid.endsWith('@newsletter')) {
      continue;
    }
    const isGroup = isJidGroup(remoteJid) ?? false;
    const isPrivate = remoteJid.endsWith('@s.whatsapp.net') || remoteJid.endsWith('@lid');
    if (!isPrivate && !isGroup) continue;

    const chatId = sanitizeId(remoteJid);
    const msgTsIso = toTimestampIso(msg.messageTimestamp);
    const msgTsMs = Date.parse(msgTsIso) || 0;
    chatScannerAnchors.recordOldestAnchor({
      chatId,
      remoteJid,
      id: msg.key?.id,
      fromMe: msg.key?.fromMe,
      participant: msg.key?.participant,
      timestampMs: msgTsMs,
    });

    const rawText = extractMessageText(msg.message);
    if (rawText.startsWith(PREFIX)) continue;
    let text = rawText;
    if (!text) {
      const unwrapped = unwrapBaileysMessageContent(msg.message).unwrapped;
      if (unwrapped?.imageMessage) text = '[Photo]';
      else if (unwrapped?.videoMessage) text = '[Video]';
      else if (unwrapped?.audioMessage) text = unwrapped.audioMessage.ptt ? '[Voice Note]' : '[Audio]';
      else if (unwrapped?.stickerMessage) text = '[Sticker]';
      else if (unwrapped?.documentMessage) {
        const docName = unwrapped.documentMessage.fileName || 'File';
        text = `[Document: ${docName}]`;
      } else continue;
    }

    const bucket = grouped.get(chatId) || {
      contactJid: remoteJid,
      contactName: isGroup
        ? chatMemories[chatId]?.contactName || extractDigits(remoteJid) || 'WhatsApp Group'
        : msg.pushName || extractDigits(msg.key?.remoteJidAlt || remoteJid) || 'Contact',
      items: [],
    };
    if (!isGroup && msg.pushName && !msg.key.fromMe) {
      bucket.contactName = msg.pushName;
    }
    const senderLabel = msg.pushName || extractDigits(msg.key?.participant) || 'Member';
    bucket.items.push({
      role: msg.key.fromMe ? 'assistant' : 'user',
      text: msg.key.fromMe ? `[Sir (নিজে)]: ${text}` : isGroup ? `[${senderLabel}]: ${text}` : text,
      timestamp: msgTsIso,
    });
    grouped.set(chatId, bucket);
  }

  if (grouped.size === 0) return;

  let changedCount = 0;
  const touchedChatIds: string[] = [];

  for (const [chatId, bucket] of grouped.entries()) {
    const existing = chatMemories[chatId];
    const combined = [...(existing?.turns || []), ...bucket.items];
    const seen = new Set<string>();
    const deduped = combined
      .sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp))
      .filter((t) => {
        const key = `${t.role}|${t.text.trim()}|${t.timestamp.slice(0, 16)}`;
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      })
      .slice(-20);

    if (deduped.length === 0) continue;

    const latestTs = deduped[deduped.length - 1].timestamp;
    const newlyArchived = syncArchiveTurns(chatId, combined);
    chatMemories[chatId] = {
      chatId,
      contactJid: bucket.contactJid,
      contactName: existing?.contactName || bucket.contactName,
      detectedDistrict: existing?.detectedDistrict || 'Standard',
      lastSummary: existing?.lastSummary || '',
      turns: deduped,
      updatedAt: latestTs,
    };
    for (const item of newlyArchived.slice(-20)) {
      const msgId = sanitizeId(`hist_${Date.parse(item.timestamp) || Date.now()}_${Math.random().toString(36).slice(2, 6)}`);
      void adminSaveSubDocument('chat_memories', chatId, 'messages', msgId, {
        ownerId: activeCloudOwnerId,
        chatId,
        role: item.role,
        text: item.text.slice(0, 4000),
        timestamp: item.timestamp,
      });
    }
    if (newlyArchived.length > 0) {
      void pgSaveChatMemory(activeCloudOwnerId, chatMemories[chatId], newlyArchived);
    }
    changedCount += 1;
    touchedChatIds.push(chatId);
  }

  if (changedCount > 0) {
    persistMemories();
    pushLog('cloud', 'Inbox Sync', `Synced recent inbox history for ${changedCount} private chat(s).`, 'success');
    for (const chatId of touchedChatIds.slice(0, 5)) {
      scheduleBackgroundSummaryRefresh(chatId);
    }
  }
}

async function runExecutiveAssistantTurn(params: {
  contactJid: string;
  contactName: string;
  incomingText: string;
  contactPolicy?: { mode: ContactPolicyMode; note?: string };
  conversationDepthGuidance?: string;
  missionDirective?: string;
  isMissionFirstPerson?: boolean;
}): Promise<{
  replyText: string;
  detectedDistrict: string;
  noteCreated: InboxNoteRecord | null;
  usedFallback: boolean;
  providerUsed: 'gemini' | 'groq' | 'openrouter' | 'huggingface' | 'offline_emotion';
  keySlotUsed?: number;
  fallbackReason?: string;
}> {
  const chatId = sanitizeId(params.contactJid);
  const fullHistory = await loadFullChronologicalHistory(chatId, params.contactJid, params.contactName, 40);
  const memory = fullHistory.memory;
  const fullChronologicalTurns = fullHistory.turns;
  const nowIso = new Date().toISOString();

  const hasAnyAiKey =
    geminiPool.hasKeys() || groqReader.hasKeys() || openRouterReader.hasKeys() || huggingFaceReader.hasKeys();
  let replyText = botConfig.autoreplyMessage || BENGALI_AUTOREPLY_TEXT;
  let detectedDistrict = memory?.detectedDistrict || 'Standard';
  let noteSummary = '';
  let noteUrgency: 'normal' | 'important' = 'normal';
  let noteCreated: InboxNoteRecord | null = null;
  let usedFallback = !botConfig.aiAssistantEnabled || !hasAnyAiKey;
  let providerUsed: 'gemini' | 'groq' | 'openrouter' | 'huggingface' | 'offline_emotion' = 'gemini';
  let keySlotUsed: number | undefined;
  let fallbackReason: string | undefined = !botConfig.aiAssistantEnabled
    ? 'AI Brain OFF'
    : !hasAnyAiKey
      ? 'No API key'
      : undefined;

  const turnStartedAt = Date.now();
  const recallExcludeWindow = fullChronologicalTurns.length > 0 ? fullChronologicalTurns.slice(-36) : memory?.turns || [];
  let archivedMatches = recallRelevantOlderTurns(chatId, params.incomingText, recallExcludeWindow);
  if (archivedMatches.length === 0 && isPostgresConfigured()) {
    archivedMatches = await withTimeout(
      pgRecallOlderMessages(chatId, params.incomingText, recallExcludeWindow),
      500,
      'Postgres archive recall'
    ).catch(() => []);
  }

  const relevantDictionary = await resolveRelevantDictionaryForText(params.incomingText);
  const styleCtx = adaptiveEngine.buildStylePromptContext({
    contactJid: params.contactJid,
    contactName: params.contactName,
    isGroup: false,
  });
  const cognitiveRecallBlock =
    botConfig.cognitiveReflectionEnabled !== false
      ? cognitiveEngine.buildCognitiveRecallBlock(params.contactJid, params.incomingText)
      : '';

  try {
    const result = await generateExecutiveAssistantReply({
      keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
      groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
      openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
      huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
      onKeyRotate: (rot) => {
        tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
        pushLog(
          'gemini',
          `Key #${rot.fromSlot}->#${rot.toSlot}`,
          `Auto-rotated Gemini key (${rot.fromSlot}/${rot.totalSlots} -> ${rot.toSlot}/${rot.totalSlots}): ${rot.reason.slice(0, 90)}`,
          'info'
        );
      },
      settings: botConfig,
      memory,
      fullChronologicalTurns,
      archivedMatches,
      incomingText: params.incomingText,
      contactName: params.contactName,
      dictionaryEntries: relevantDictionary,
      contactPolicy: params.contactPolicy,
      learnedStyleBlock: styleCtx.promptBlock,
      cognitiveRecallBlock,
      conversationDepthGuidance: params.conversationDepthGuidance,
      missionDirective: params.missionDirective,
      isMissionFirstPerson: params.isMissionFirstPerson,
    });
    replyText = result.replyText;
    detectedDistrict = result.detectedDistrict;
    noteSummary = result.noteSummary;
    noteUrgency = result.noteUrgency;
    usedFallback = Boolean(result.usedFallback);
    providerUsed = result.providerUsed || (usedFallback ? 'offline_emotion' : 'gemini');
    keySlotUsed = result.keySlotUsed;
    if (
      result.tokenUsage &&
      (providerUsed === 'gemini' || providerUsed === 'groq' || providerUsed === 'openrouter' || providerUsed === 'huggingface')
    ) {
      tokenTelemetry.recordUsage({
        provider: providerUsed,
        model: result.tokenUsage.model,
        keySlot: keySlotUsed,
        category: 'dm',
        promptTokens: result.tokenUsage.promptTokens,
        completionTokens: result.tokenUsage.completionTokens,
        totalTokens: result.tokenUsage.totalTokens,
      });
    }
  } catch (err) {
    const errMsg = (err as Error).message;
    usedFallback = true;
    providerUsed = 'offline_emotion';
    fallbackReason = errMsg.slice(0, 120);
    pushLog(
      'autoreply',
      params.contactName || params.contactJid,
      `AI fallback triggered: ${errMsg}`,
      'error'
    );
    const fallbackResult = await generateExecutiveAssistantReply({
      keyPool: null,
      openRouterReader: null,
      settings: botConfig,
      memory,
      archivedMatches,
      incomingText: params.incomingText,
      contactName: params.contactName,
      dictionaryEntries: relevantDictionary,
      contactPolicy: params.contactPolicy,
      learnedStyleBlock: styleCtx.promptBlock,
      cognitiveRecallBlock,
      missionDirective: params.missionDirective,
      isMissionFirstPerson: params.isMissionFirstPerson,
    });
    replyText = fallbackResult.replyText;
    providerUsed = fallbackResult.providerUsed || 'offline_emotion';
  }

  const turnLatencyMs = Date.now() - turnStartedAt;
  const userTurn: ChatTurn = { role: 'user', text: params.incomingText, timestamp: nowIso };
  const assistantTurn: ChatTurn = { role: 'assistant', text: replyText, timestamp: nowIso };
  const nextTurns = [...(memory?.turns || []), userTurn, assistantTurn].slice(-20);

  const updatedMemory: ChatMemoryRecord = {
    chatId,
    contactJid: params.contactJid,
    contactName: params.contactName,
    detectedDistrict,
    lastSummary: memory?.lastSummary || noteSummary || params.incomingText.slice(0, 120),
    turns: nextTurns,
    updatedAt: nowIso,
  };
  chatMemories[chatId] = updatedMemory;
  persistMemories();
  void adminSaveDocument('chat_memories', chatId, {
    ownerId: activeCloudOwnerId,
    ...updatedMemory,
  });
  void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, [
    userTurn,
    { ...assistantTurn, providerUsed, latencyMs: turnLatencyMs },
  ]);
  void pgLogAiUsage({
    chatId,
    providerUsed,
    keySlot: keySlotUsed,
    latencyMs: turnLatencyMs,
  });

  // Archive unlimited turns locally + to Firestore sub-collection for long-term recall
  archiveTurnToCloud(chatId, userTurn);
  archiveTurnToCloud(chatId, assistantTurn);

  // Trigger OpenRouter silent background inbox reader without adding any latency to reply
  scheduleBackgroundSummaryRefresh(chatId);

  // Zero-latency background cognitive reflection (Layer 3 episodes + Layer 4 bi-temporal facts)
  if (botConfig.cognitiveReflectionEnabled !== false) {
    setImmediate(() => {
      try {
        cognitiveEngine.reflectFromTurnDeterministic({
          contactJid: params.contactJid,
          contactName: params.contactName,
          text: params.incomingText,
          isGroup: false,
        });
      } catch {
        // non-fatal
      }
    });
  }

  if (noteSummary) {
    const noteId = sanitizeId(`note_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`);
    noteCreated = {
      id: noteId,
      contactJid: params.contactJid,
      contactName: params.contactName,
      summary: noteSummary,
      urgency: noteUrgency,
      resolved: false,
      createdAt: nowIso,
    };
    inboxNotes.unshift(noteCreated);
    if (inboxNotes.length > 200) inboxNotes.length = 200;
    persistNotes();
    void adminSaveDocument('inbox_notes', noteId, {
      ownerId: activeCloudOwnerId,
      ...noteCreated,
    });
    void pgSaveNote(activeCloudOwnerId, noteCreated);
  }

  return {
    replyText,
    detectedDistrict,
    noteCreated,
    usedFallback,
    providerUsed,
    keySlotUsed,
    fallbackReason,
  };
}

function isDirectlyAddressedInGroup(
  msg: WAMessage,
  sock: WASocket,
  text: string,
  ownerName: string
): boolean {
  const botDigits = extractDigits(sock.user?.id);
  const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
  const unwrapped =
    msg.message?.ephemeralMessage?.message ||
    msg.message?.viewOnceMessage?.message ||
    msg.message?.viewOnceMessageV2?.message ||
    msg.message;
  const ctx = unwrapped?.extendedTextMessage?.contextInfo;

  if (ctx?.mentionedJid && Array.isArray(ctx.mentionedJid)) {
    for (const jid of ctx.mentionedJid) {
      const d = extractDigits(jid);
      if (d && (d === botDigits || d === botLidDigits)) {
        return true;
      }
    }
  }

  if (ctx?.quotedMessage && ctx?.participant) {
    const quotedParticipantDigits = extractDigits(ctx.participant);
    if (
      quotedParticipantDigits &&
      (quotedParticipantDigits === botDigits || quotedParticipantDigits === botLidDigits)
    ) {
      return true;
    }
  }

  const lower = text.toLowerCase();
  if (botDigits && lower.includes(`@${botDigits}`)) return true;

  const cleanOwner = ownerName.trim().toLowerCase();
  if (cleanOwner.length >= 3 && cleanOwner !== 'sir') {
    const escaped = cleanOwner.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    if (new RegExp(`(^|\\s|@)${escaped}(\\s|[?!.,]|$)`, 'i').test(text)) {
      return true;
    }
  }

  return false;
}

async function runGroupCloneTurn(params: {
  groupJid: string;
  groupName: string;
  senderName: string;
  senderJid?: string;
  senderAlt?: string;
  incomingText: string;
  isDirectlyAddressed: boolean;
  canTextReply: boolean;
  observeOnly?: boolean;
  conversationDepthGuidance?: string;
  missionDirective?: string;
}): Promise<GroupCloneResult> {
  const chatId = sanitizeId(params.groupJid);
  const memory = await ensureChatMemoryHydrated(chatId, params.groupJid, params.groupName);
  const nowIso = new Date().toISOString();
  const speakerText = `[${params.senderName}]: ${params.incomingText}`;
  const incomingTurn: ChatTurn = { role: 'user', text: speakerText, timestamp: nowIso };
  const baseGroupDirective = botConfig.groupDirectives?.[params.groupJid];
  const customRuleText = realtimeHub.getGroupCustomRule(params.groupJid);
  const groupDirective: GroupDirectiveConfig | undefined = customRuleText
    ? {
        groupPrompt: [baseGroupDirective?.groupPrompt || '', `Owner Group Rule: ${customRuleText}`]
          .filter(Boolean)
          .join('\n'),
        targets: baseGroupDirective?.targets || [],
      }
    : baseGroupDirective;

  if (params.observeOnly) {
    const nextTurns = [...(memory?.turns || []), incomingTurn].slice(-20);
    const updatedMemory: ChatMemoryRecord = {
      chatId,
      contactJid: params.groupJid,
      contactName: params.groupName || memory?.contactName || 'WhatsApp Group',
      detectedDistrict: memory?.detectedDistrict || 'Standard',
      lastSummary: memory?.lastSummary || '',
      turns: nextTurns,
      updatedAt: nowIso,
    };
    chatMemories[chatId] = updatedMemory;
    persistMemories();
    void adminSaveDocument('chat_memories', chatId, {
      ownerId: activeCloudOwnerId,
      ...updatedMemory,
    });
    void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, [incomingTurn]);
    archiveTurnToCloud(chatId, incomingTurn);
    scheduleBackgroundSummaryRefresh(chatId);
    return {
      action: 'silent',
      replyText: '',
      reactionEmoji: '',
      shouldQuote: false,
      detectedDistrict: updatedMemory.detectedDistrict,
      reason: 'Observed silently',
      providerUsed: 'offline_emotion',
    };
  }

  const turnStartedAt = Date.now();
  let archivedMatches = recallRelevantOlderTurns(chatId, params.incomingText, memory?.turns || []);
  if (archivedMatches.length === 0 && isPostgresConfigured()) {
    archivedMatches = await withTimeout(
      pgRecallOlderMessages(chatId, params.incomingText, memory?.turns || []),
      500,
      'Postgres group recall'
    ).catch(() => []);
  }

  const relevantDictionary = await resolveRelevantDictionaryForText(params.incomingText);
  const groupStyleCtx = adaptiveEngine.buildStylePromptContext({
    contactJid: params.groupJid,
    contactName: params.groupName,
    isGroup: true,
  });
  const groupMembersList = Object.values(knownGroupMembers[params.groupJid] || {})
    .filter((m) => m.name && !isDefaultNumericLabel(m.name))
    .slice(0, 18)
    .map((m) => `${m.name}${m.phone ? ` (+${m.phone})` : ''}${m.isAdmin ? ' [Admin]' : ''}`);
  const participantRosterHint =
    groupMembersList.length > 0
      ? `Active group friends here: ${groupMembersList.join(', ')}. Talk naturally and roast/debate with anyone who speaks!`
      : '';

  let result: GroupCloneResult;
  try {
    result = await generateGroupCloneAction({
      keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
      groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
      openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
      huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
      onKeyRotate: (rot) => {
        tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
        pushLog(
          'gemini',
          `Key #${rot.fromSlot}->#${rot.toSlot}`,
          `Auto-rotated Gemini key (${rot.fromSlot}/${rot.totalSlots} -> ${rot.toSlot}/${rot.totalSlots}): ${rot.reason.slice(0, 90)}`,
          'info'
        );
      },
      settings: botConfig,
      memory,
      archivedMatches,
      groupName: params.groupName,
      senderName: params.senderName,
      senderJid: params.senderJid,
      senderAlt: params.senderAlt,
      groupDirective,
      incomingText: params.incomingText,
      isDirectlyAddressed: params.isDirectlyAddressed,
      canTextReply: params.canTextReply,
      dictionaryEntries: relevantDictionary,
      learnedStyleBlock: groupStyleCtx.promptBlock,
      conversationDepthGuidance: params.conversationDepthGuidance,
      participantRosterHint,
      missionDirective: params.missionDirective,
    });
  } catch (err) {
    pushLog('autoreply', params.groupName, `Group clone fallback: ${(err as Error).message}`, 'error');
    result = await generateGroupCloneAction({
      keyPool: null,
      groqReader: null,
      openRouterReader: null,
      huggingFaceReader: null,
      settings: botConfig,
      memory,
      archivedMatches,
      groupName: params.groupName,
      senderName: params.senderName,
      senderJid: params.senderJid,
      senderAlt: params.senderAlt,
      groupDirective,
      incomingText: params.incomingText,
      isDirectlyAddressed: params.isDirectlyAddressed,
      canTextReply: params.canTextReply,
      dictionaryEntries: relevantDictionary,
      missionDirective: params.missionDirective,
    });
  }

  if (
    result.tokenUsage &&
    (result.providerUsed === 'gemini' ||
      result.providerUsed === 'groq' ||
      result.providerUsed === 'openrouter' ||
      result.providerUsed === 'huggingface')
  ) {
    tokenTelemetry.recordUsage({
      provider: result.providerUsed,
      model: result.tokenUsage.model,
      keySlot: result.keySlotUsed,
      category: 'group',
      promptTokens: result.tokenUsage.promptTokens,
      completionTokens: result.tokenUsage.completionTokens,
      totalTokens: result.tokenUsage.totalTokens,
    });
  }

  const turnLatencyMs = Date.now() - turnStartedAt;
  const didSendText =
    (result.action === 'reply' || result.action === 'reply_and_react') && Boolean(result.replyText);

  const turnsToPersist: Array<ChatTurn & { providerUsed?: string; latencyMs?: number }> = [incomingTurn];
  const nextTurnsList = [...(memory?.turns || []), incomingTurn];

  if (didSendText) {
    const replyTurn: ChatTurn = {
      role: 'assistant',
      text: result.replyText,
      timestamp: new Date().toISOString(),
    };
    nextTurnsList.push(replyTurn);
    turnsToPersist.push({
      ...replyTurn,
      providerUsed: result.providerUsed || 'gemini',
      latencyMs: turnLatencyMs,
    });
    archiveTurnToCloud(chatId, replyTurn);
    void pgLogAiUsage({
      chatId,
      providerUsed: result.providerUsed || 'gemini',
      keySlot: result.keySlotUsed,
      latencyMs: turnLatencyMs,
    });
  }

  const updatedMemory: ChatMemoryRecord = {
    chatId,
    contactJid: params.groupJid,
    contactName: params.groupName || memory?.contactName || 'WhatsApp Group',
    detectedDistrict: result.detectedDistrict || memory?.detectedDistrict || 'Standard',
    lastSummary: memory?.lastSummary || `${params.senderName}: ${params.incomingText.slice(0, 100)}`,
    turns: nextTurnsList.slice(-20),
    updatedAt: nowIso,
  };
  chatMemories[chatId] = updatedMemory;
  persistMemories();
  void adminSaveDocument('chat_memories', chatId, {
    ownerId: activeCloudOwnerId,
    ...updatedMemory,
  });
  void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, turnsToPersist);
  archiveTurnToCloud(chatId, incomingTurn);
  scheduleBackgroundSummaryRefresh(chatId);

  const grpEval = adaptiveEngine.evaluatePreSendDecision({
    contactJid: params.groupJid,
    contactName: params.groupName,
    incomingText: params.incomingText,
    draftReplyText: result.replyText || '',
    providerUsed: result.providerUsed || 'gemini',
    usedFallback: result.providerUsed === 'offline_emotion',
    hasPriorMemory: Boolean(memory?.turns?.length),
    isGroup: true,
    ownerName: botConfig.ownerName,
  });
  adaptiveEngine.recordDecisionAudit({
    channel: 'group',
    chatJid: params.groupJid,
    label: params.groupName || params.senderName,
    providerUsed: result.providerUsed || 'gemini',
    latencyMs: turnLatencyMs,
    stateBefore: grpEval.stateBefore,
    stateAfter: grpEval.stateAfter,
    priorityTier: grpEval.priorityTier,
    slaScore: grpEval.slaScore,
    confidenceScore: grpEval.confidenceScore,
    escalationAction: 'send_normally',
    pronounApplied: 'unknown',
    styleHintsCount: groupStyleCtx.styleHintsCount,
    correctionsAppliedCount: groupStyleCtx.correctionsAppliedCount,
    decisionReason: result.reason || grpEval.reasons.join(', ') || result.action,
    outcome: didSendText ? 'sent' : 'silent',
  });

  return result;
}

async function recordZeroTokenMediaExchange(params: {
  chatJid: string;
  displayName: string;
  isGroup: boolean;
  senderNameInGroup?: string;
  incomingSummary: string;
  replyText?: string;
}) {
  const chatId = sanitizeId(params.chatJid);
  const existing = await ensureChatMemoryHydrated(chatId, params.chatJid, params.displayName);
  const nowIso = new Date().toISOString();
  const userText =
    params.isGroup && params.senderNameInGroup
      ? `[${params.senderNameInGroup}]: ${params.incomingSummary}`
      : params.incomingSummary;

  const userTurn: ChatTurn = { role: 'user', text: userText, timestamp: nowIso };
  const turnsToPersist: Array<ChatTurn & { providerUsed?: string; latencyMs?: number }> = [userTurn];
  const nextTurnsList = [...(existing?.turns || []), userTurn];

  if (params.replyText) {
    const assistantTurn: ChatTurn = { role: 'assistant', text: params.replyText, timestamp: nowIso };
    nextTurnsList.push(assistantTurn);
    turnsToPersist.push({ ...assistantTurn, providerUsed: 'zero_token_media', latencyMs: 1 });
    archiveTurnToCloud(chatId, assistantTurn);
  }

  const updatedMemory: ChatMemoryRecord = {
    chatId,
    contactJid: params.chatJid,
    contactName: existing?.contactName || params.displayName || extractDigits(params.chatJid) || 'Contact',
    detectedDistrict: existing?.detectedDistrict || 'Standard',
    lastSummary: existing?.lastSummary || params.incomingSummary.slice(0, 120),
    turns: nextTurnsList.slice(-20),
    updatedAt: nowIso,
  };
  chatMemories[chatId] = updatedMemory;
  persistMemories();
  void adminSaveDocument('chat_memories', chatId, {
    ownerId: activeCloudOwnerId,
    ...updatedMemory,
  });
  void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, turnsToPersist);
  archiveTurnToCloud(chatId, userTurn);
  scheduleBackgroundSummaryRefresh(chatId);
}

async function executeDirectDmDispatch(params: {
  targets: Array<{ jid: string; phone: string; name: string }>;
  messageText: string;
  originalInstruction: string;
  autoContextCraft?: boolean;
  strictLiteral?: boolean;
  sourceLabel?: 'self_chat' | 'agent';
}): Promise<{ deliveredCount: number; draftCount: number; targetLabels: string[] }> {
  let deliveredCount = 0;
  let draftCount = 0;
  const targetLabels: string[] = [];

  for (const target of params.targets.slice(0, 15)) {
    const targetJid =
      target.jid || (target.phone ? `${normalizePhoneForWa(target.phone)}@s.whatsapp.net` : '');
    if (!targetJid) continue;
    const label = target.name || (target.phone ? `+${target.phone}` : targetJid);
    targetLabels.push(label);

    let finalMessageText = params.messageText;
    let usedAi = false;
    let providerUsed = 'offline_emotion';

    const shouldContextCraft =
      !params.strictLiteral && (Boolean(params.autoContextCraft) || isLowSignalPing(finalMessageText));
    if (shouldContextCraft && botConfig.aiAssistantEnabled) {
      const chatId = sanitizeId(targetJid);
      const hist = await loadFullChronologicalHistory(chatId, targetJid, label, 32);
      if (hist.turns.length > 0) {
        try {
          const crafted = await generateDirectCommandText({
            keyPool: geminiPool,
            groqReader,
            openRouterReader,
            huggingFaceReader,
            onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
            settings: botConfig,
            actionType: targetJid.endsWith('@g.us') ? 'group_mention' : 'dm_knock',
            targetName: label,
            instruction:
              params.originalInstruction ||
              finalMessageText ||
              'Continue previous conversation naturally with a warm human knock',
            memory: hist.memory,
            fullChronologicalTurns: hist.turns,
            useAiCraft: true,
          });
          if (crafted.messageText?.trim()) {
            finalMessageText = crafted.messageText.trim();
            usedAi = true;
            providerUsed = crafted.providerUsed || 'gemini';
          }
          if (
            crafted.tokenUsage &&
            (crafted.providerUsed === 'gemini' ||
              crafted.providerUsed === 'groq' ||
              crafted.providerUsed === 'openrouter' ||
              crafted.providerUsed === 'huggingface')
          ) {
            tokenTelemetry.recordUsage({
              provider: crafted.providerUsed,
              model: crafted.tokenUsage.model,
              keySlot: crafted.keySlotUsed,
              category: 'command',
              promptTokens: crafted.tokenUsage.promptTokens,
              completionTokens: crafted.tokenUsage.completionTokens,
              totalTokens: crafted.tokenUsage.totalTokens,
            });
          }
        } catch {
          // Keep original finalMessageText if crafting fails
        }
      }
    }

    let sentLive = false;
    if (currentSocket && botStatus === 'connected' && !isShuttingDown) {
      try {
        const burst = await sendMicroBurstMessage(currentSocket, targetJid, finalMessageText, {
          bypassHarnessApproval: true,
          microBurst: botConfig.microBurstReplyEnabled !== false,
          maxBubbles: 4,
        });
        if (burst.sentCount > 0) {
          sentLive = true;
          deliveredCount += 1;
          dailyReplyCount += burst.sentCount;
        }
      } catch (err) {
        pushLog(
          'autoreply',
          label,
          `Direct DM staggered send failed: ${(err as Error).message.slice(0, 90)}`,
          'error'
        );
      }
    } else {
      draftCount += 1;
    }

    await recordZeroTokenMediaExchange({
      chatJid: targetJid,
      displayName: label,
      isGroup: targetJid.endsWith('@g.us'),
      incomingSummary: `[${params.sourceLabel === 'agent' ? 'Autonomous Agent' : 'Self-Chat Direct Command'}]: ${params.originalInstruction || finalMessageText}`,
      replyText: finalMessageText,
    });

    recentDirectCommands.unshift({
      id: `dcmd_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      timestamp: new Date().toISOString(),
      actionType: 'dm_knock',
      targetLabel: label,
      targetJid,
      mentionedJids: [],
      instruction: params.originalInstruction || finalMessageText,
      messageSent: finalMessageText,
      deliveredLive: sentLive,
      usedAi,
      providerUsed,
    });
  }
  if (recentDirectCommands.length > 30) recentDirectCommands.length = 30;
  return { deliveredCount, draftCount, targetLabels };
}

async function resumeChatPauseAndReply(params: {
  targetPhoneOrName?: string;
  instruction?: string;
  replyToLastSms?: boolean;
  dryRun?: boolean;
  bypassApproval?: boolean;
}): Promise<{
  ok: boolean;
  resumedCount: number;
  targetLabel: string;
  targetJid?: string;
  lastIncomingSms?: string;
  replyPreview?: string;
  sentCount?: number;
  message: string;
}> {
  const activeTakeovers = getActiveTakeovers();
  const rawQuery = (params.targetPhoneOrName || '').trim();
  const directory = collectDirectoryContacts();
  let resolvedJid = '';
  let resolvedLabel = '';

  if (rawQuery) {
    const qDigits = normalizePhoneForWa(rawQuery);
    const qSfx = qDigits.length >= 7 ? qDigits.slice(-10) : '';
    const qLower = rawQuery.toLowerCase();

    const takeoverHit = activeTakeovers.find((t) => {
      const tDigits = normalizePhoneForWa(t.phone || t.jid);
      const memName = (chatMemories[sanitizeId(t.jid)]?.contactName || '').toLowerCase();
      return (
        t.jid.toLowerCase() === qLower ||
        (qSfx && tDigits.length >= 7 && tDigits.slice(-10) === qSfx) ||
        (qLower.length >= 2 && memName.includes(qLower))
      );
    });
    if (takeoverHit) {
      resolvedJid = takeoverHit.jid;
      resolvedLabel = chatMemories[sanitizeId(resolvedJid)]?.contactName || `+${takeoverHit.phone}`;
    } else if (rawQuery.includes('@')) {
      resolvedJid = rawQuery;
    } else {
      const dirHit = directory.find((c) => {
        const cDigits = normalizePhoneForWa(c.phone || c.jid);
        return (
          (qSfx && cDigits.length >= 7 && cDigits.slice(-10) === qSfx) ||
          (qLower.length >= 2 && c.name.toLowerCase().includes(qLower))
        );
      });
      if (dirHit) {
        resolvedJid = dirHit.jid;
        resolvedLabel = dirHit.name || `+${dirHit.phone}`;
      } else {
        const memHit = Object.values(chatMemories).find((m) => {
          const mDigits = normalizePhoneForWa(m.contactJid);
          return (
            (qSfx && mDigits.length >= 7 && mDigits.slice(-10) === qSfx) ||
            (qLower.length >= 2 && (m.contactName || '').toLowerCase().includes(qLower))
          );
        });
        if (memHit) {
          resolvedJid = memHit.contactJid;
          resolvedLabel = memHit.contactName || memHit.contactJid;
        } else if (qDigits.length >= 7) {
          resolvedJid = `${qDigits}@s.whatsapp.net`;
          resolvedLabel = `+${qDigits}`;
        }
      }
    }
  } else if (activeTakeovers.length > 0) {
    resolvedJid = activeTakeovers[0].jid;
    resolvedLabel = chatMemories[sanitizeId(resolvedJid)]?.contactName || `+${activeTakeovers[0].phone}`;
  } else {
    return {
      ok: false,
      resumedCount: 0,
      targetLabel: 'None',
      message: 'ℹ️ এই মুহূর্তে কোনো চ্যাট ম্যানুয়াল টেকওভার পজে নেই এবং কোনো টার্গেট নাম/নাম্বারও দেওয়া হয়নি।',
    };
  }

  if (!resolvedJid) {
    return {
      ok: false,
      resumedCount: 0,
      targetLabel: rawQuery || 'Unknown',
      message: `⚠️ "${rawQuery}" নামে কোনো চ্যাট বা নাম্বার খুঁজে পাওয়া যায়নি।`,
    };
  }

  const resolvedDigits = normalizePhoneForWa(resolvedJid);
  const resolvedSfx = resolvedDigits.length >= 7 ? resolvedDigits.slice(-10) : '';
  const resolvedChatId = sanitizeId(resolvedJid);
  if (!resolvedLabel || resolvedLabel === resolvedJid) {
    const dirName = directory.find(
      (c) =>
        c.jid === resolvedJid ||
        (resolvedSfx && normalizePhoneForWa(c.phone || c.jid).slice(-10) === resolvedSfx)
    )?.name;
    resolvedLabel =
      dirName ||
      chatMemories[resolvedChatId]?.contactName ||
      (resolvedDigits ? `+${resolvedDigits}` : resolvedJid);
  }

  const matchingTakeoverKeys: string[] = [];
  for (const key of ownerTakeoverUntil.keys()) {
    const kDigits = normalizePhoneForWa(key);
    const kSfx = kDigits.length >= 7 ? kDigits.slice(-10) : '';
    if (
      key === resolvedJid ||
      sanitizeId(key) === resolvedChatId ||
      (resolvedSfx && kSfx && kSfx === resolvedSfx)
    ) {
      matchingTakeoverKeys.push(key);
    }
  }

  let resumedCount = 0;
  if (!params.dryRun) {
    for (const key of matchingTakeoverKeys) {
      if (ownerTakeoverUntil.delete(key)) {
        resumedCount += 1;
      }
    }
  }

  const hist = await loadFullChronologicalHistory(resolvedChatId, resolvedJid, resolvedLabel, 40);
  const lastIncomingTurn = hist.lastIncomingTurn;

  if (params.replyToLastSms === false) {
    if (!params.dryRun) {
      pushLog(
        'autoreply',
        resolvedLabel,
        `Owner resumed AI auto-reply (${resumedCount} pause lock cleared, no reply requested).`,
        'info'
      );
    }
    return {
      ok: true,
      resumedCount,
      targetLabel: resolvedLabel,
      targetJid: resolvedJid,
      lastIncomingSms: lastIncomingTurn?.text,
      message: `✅ *${resolvedLabel}*-এর টেকওভার পজ খোলা হয়েছে (${resumedCount}টি লক রিমুভ)। এখন অটো-রিপ্লাই আবার সচল আছে।`,
    };
  }

  // Detect whether owner supplied a specific message instruction beyond generic resume wording
  let strippedInstr = (params.instruction || '')
    .replace(
      /^(?:রিজিউম\s*(?:করে|ও)?|আনপজ\s*(?:করে|ও)?|পজ\s*খুলে|unpause|resume\s*(?:&|and)?\s*reply|resume\s*chat|takeover\s*resume)\s*[:\-–]?\s*/iu,
      ''
    )
    .replace(
      /(?:শেষ\s*(?:মেসেজ|এসএমএস)(?:ের)?\s*(?:উত্তর|রিপ্লাই)\s*(?:দাও|করো)?|(?:রিপ্লাই|উত্তর)\s*(?:দাও|করো))/giu,
      ''
    )
    .trim();
  if (rawQuery) {
    const escapedQ = rawQuery.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    strippedInstr = strippedInstr
      .replace(new RegExp(escapedQ, 'giu'), '')
      .replace(/^(?:কে|এর|র|তে|সাথে|with|to)\s+/iu, '')
      .trim();
  }
  const hasCustomDirective = strippedInstr.length >= 6 && !/^[\d\s+\-():.,]+$/.test(strippedInstr);

  if (!lastIncomingTurn && !hasCustomDirective) {
    return {
      ok: !params.dryRun,
      resumedCount,
      targetLabel: resolvedLabel,
      targetJid: resolvedJid,
      message: params.dryRun
        ? `ℹ️ *${resolvedLabel}*-এর হিস্ট্রিতে রিপ্লাই দেওয়ার মতো কোনো আগের ইনকামিং SMS পাওয়া যায়নি।`
        : `✅ *${resolvedLabel}*-এর টেকওভার পজ খোলা হয়েছে, তবে আগের কোনো ইনকামিং SMS না থাকায় নতুন মেসেজ পাঠানো হয়নি।`,
    };
  }

  const incomingAnchorText = lastIncomingTurn?.text || strippedInstr;
  const contactPolicy = findMatchingContactPolicy({
    jids: [resolvedJid],
    phone: resolvedDigits,
    names: [resolvedLabel],
  });
  let replyText = '';
  let detectedDistrict = hist.memory?.detectedDistrict || 'Standard';
  let providerUsed: string = 'offline_emotion';

  if (hasCustomDirective) {
    const crafted = await generateDirectCommandText({
      keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
      groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
      openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
      huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
      onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
      settings: botConfig,
      actionType: resolvedJid.endsWith('@g.us') ? 'group_mention' : 'dm_knock',
      targetName: resolvedLabel,
      instruction: `${strippedInstr}${lastIncomingTurn ? `\n\n[LAST INCOMING SMS TO REPLY TO (${lastIncomingTurn.timestamp.slice(0, 16)})]: "${lastIncomingTurn.text}"` : ''}`,
      memory: hist.memory,
      fullChronologicalTurns: hist.turns,
      useAiCraft: true,
    });
    replyText = crafted.messageText;
    providerUsed = crafted.providerUsed || 'gemini';
  } else {
    const recallExcludeWindow = hist.turns.length > 0 ? hist.turns.slice(-36) : hist.memory?.turns || [];
    let archivedMatches = recallRelevantOlderTurns(resolvedChatId, incomingAnchorText, recallExcludeWindow);
    if (archivedMatches.length === 0 && isPostgresConfigured()) {
      archivedMatches = await withTimeout(
        pgRecallOlderMessages(resolvedChatId, incomingAnchorText, recallExcludeWindow),
        450,
        'Resume PG recall'
      ).catch(() => []);
    }
    const relevantDictionary = await resolveRelevantDictionaryForText(incomingAnchorText);
    const styleCtx = adaptiveEngine.buildStylePromptContext({
      contactJid: resolvedJid,
      contactName: resolvedLabel,
      isGroup: false,
    });
    const cognitiveRecallBlock =
      botConfig.cognitiveReflectionEnabled !== false
        ? cognitiveEngine.buildCognitiveRecallBlock(resolvedJid, incomingAnchorText)
        : '';

    const genRes = await generateExecutiveAssistantReply({
      keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
      groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
      openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
      huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
      onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
      settings: botConfig,
      memory: hist.memory,
      fullChronologicalTurns: hist.turns,
      archivedMatches,
      incomingText: incomingAnchorText,
      contactName: resolvedLabel,
      dictionaryEntries: relevantDictionary,
      contactPolicy: contactPolicy || undefined,
      learnedStyleBlock: styleCtx.promptBlock,
      cognitiveRecallBlock,
    });
    replyText = genRes.replyText;
    detectedDistrict = genRes.detectedDistrict || detectedDistrict;
    providerUsed = genRes.providerUsed || (genRes.usedFallback ? 'offline_emotion' : 'gemini');
    if (
      genRes.tokenUsage &&
      (providerUsed === 'gemini' ||
        providerUsed === 'groq' ||
        providerUsed === 'openrouter' ||
        providerUsed === 'huggingface')
    ) {
      tokenTelemetry.recordUsage({
        provider: providerUsed,
        model: genRes.tokenUsage.model,
        keySlot: genRes.keySlotUsed,
        category: 'dm',
        promptTokens: genRes.tokenUsage.promptTokens,
        completionTokens: genRes.tokenUsage.completionTokens,
        totalTokens: genRes.tokenUsage.totalTokens,
      });
    }
  }

  if (params.dryRun) {
    return {
      ok: true,
      resumedCount: matchingTakeoverKeys.length,
      targetLabel: resolvedLabel,
      targetJid: resolvedJid,
      lastIncomingSms: lastIncomingTurn?.text,
      replyPreview: replyText,
      message: `📝 প্রিভিউ প্রস্তুত (${resolvedLabel}):\n• শেষ SMS: _"${(lastIncomingTurn?.text || '').slice(0, 120)}"_\n• উত্তর: _"${replyText.slice(0, 180)}"_`,
    };
  }

  let sentCount = 0;
  if (replyText && currentSocket && botStatus === 'connected' && !isShuttingDown) {
    const burst = await sendMicroBurstMessage(currentSocket, resolvedJid, replyText, {
      bypassHarnessApproval: true,
      microBurst: botConfig.microBurstReplyEnabled !== false,
      maxBubbles: 4,
    });
    sentCount = burst.sentCount;
    if (sentCount > 0) {
      dailyReplyCount += sentCount;
      const nowIso = new Date().toISOString();
      const assistantTurn: ChatTurn = { role: 'assistant', text: replyText, timestamp: nowIso };
      const existingMem = hist.memory;
      const updatedMemory: ChatMemoryRecord = {
        chatId: resolvedChatId,
        contactJid: resolvedJid,
        contactName: resolvedLabel,
        detectedDistrict,
        lastSummary: existingMem?.lastSummary || incomingAnchorText.slice(0, 120),
        turns: [...(existingMem?.turns || []), assistantTurn].slice(-20),
        updatedAt: nowIso,
      };
      chatMemories[resolvedChatId] = updatedMemory;
      persistMemories();
      void adminSaveDocument('chat_memories', resolvedChatId, {
        ownerId: activeCloudOwnerId,
        ...updatedMemory,
      });
      void pgSaveChatMemory(activeCloudOwnerId, updatedMemory, [
        { ...assistantTurn, providerUsed, latencyMs: 1 },
      ]);
      archiveTurnToCloud(resolvedChatId, assistantTurn);
      scheduleBackgroundSummaryRefresh(resolvedChatId);
    }
  }

  pushLog(
    'autoreply',
    resolvedLabel,
    `Resumed pause (${resumedCount}) & replied to last SMS (${sentCount} staggered bubble(s))`,
    sentCount > 0 ? 'success' : 'info'
  );

  return {
    ok: true,
    resumedCount,
    targetLabel: resolvedLabel,
    targetJid: resolvedJid,
    lastIncomingSms: lastIncomingTurn?.text,
    replyPreview: replyText,
    sentCount,
    message:
      sentCount > 0
        ? `✅ *${resolvedLabel}*-এর পজ খুলে শেষ মেসেজের উত্তর পাঠানো হয়েছে! (${sentCount}টি বাবল)\n${lastIncomingTurn ? `• শেষ SMS: _"${lastIncomingTurn.text.slice(0, 100)}"_\n` : ''}• পাঠানো উত্তর: "${replyText.slice(0, 220)}"`
        : `✅ *${resolvedLabel}*-এর পজ খোলা হয়েছে, কিন্তু WhatsApp কানেক্টেড না থাকায় রিপ্লাই পাঠানো যায়নি।\n• ড্রাফট: "${replyText.slice(0, 200)}"`,
  };
}

function getPreviousAssistantRepliesForChat(chatJid: string): string[] {
  const chatId = sanitizeId(chatJid);
  const turns = chatMemories[chatId]?.turns || [];
  return turns
    .filter((t) => t.role === 'assistant')
    .slice(-8)
    .map((t) => t.text);
}

function shouldUsePureZeroTokenMediaReply(insight: MediaInsight, isDirectlyAddressed: boolean): boolean {
  if (!insight.isMedia) return false;
  if (
    !botConfig.aiAssistantEnabled ||
    (!geminiPool.hasKeys() &&
      !groqReader.hasKeys() &&
      !openRouterReader.hasKeys() &&
      !huggingFaceReader.hasKeys())
  ) {
    return true;
  }
  if (!botConfig.mediaZeroTokenReplyMode) {
    // Hybrid mode: Text AI runs when possible, but reading media itself ALWAYS uses 0 tokens
    return insight.kind === 'reaction' && !insight.caption;
  }
  const captionLen = (insight.caption || '').trim().length;
  // Pure Zero-Token mode: stickers, photos, videos, stories & reactions use 0 API tokens unless someone typed a rich multi-word question/argument (>18 chars)
  if (insight.kind === 'sticker' || insight.kind === 'reaction') return true;
  if (captionLen <= 18 && !isDirectlyAddressed) return true;
  if (captionLen <= 10) return true;
  return false;
}

async function processStoryBroadcast(sock: WASocket, msg: WAMessage) {
  if (!msg.message || msg.key.fromMe) return;
  if (!botConfig.mediaIntelligenceEnabled || !botConfig.storyAutoReadEnabled) return;

  const msgId = msg.key.id || '';
  if (msgId) {
    if (processedStoryIds.has(msgId)) return;
    processedStoryIds.add(msgId);
    if (processedStoryIds.size > 500) {
      const oldest = processedStoryIds.values().next().value;
      if (oldest) processedStoryIds.delete(oldest);
    }
  }

  const rawPosterJid = msg.key.participant || (msg.key as { participantAlt?: string }).participantAlt || '';
  if (!rawPosterJid || rawPosterJid === 'status@broadcast') return;

  const posterAlt = (msg.key as { participantAlt?: string }).participantAlt;
  const posterLid = isLidJid(rawPosterJid)
    ? rawPosterJid
    : isLidJid(posterAlt)
      ? posterAlt
      : undefined;
  let posterPnJid = isPhoneJid(rawPosterJid)
    ? rawPosterJid
    : isPhoneJid(posterAlt)
      ? posterAlt
      : undefined;

  if (!posterPnJid && posterLid) {
    const mappedPn = await resolveLidToPnDigits(sock, posterLid);
    if (mappedPn) {
      posterPnJid = `${mappedPn}@s.whatsapp.net`;
    }
  }

  const posterTargetJid = posterPnJid || rawPosterJid;
  const posterPhone = extractPhoneDigitsOnly(posterPnJid);
  const contactInfo = findContactForIdentity({
    jid: posterTargetJid,
    lid: posterLid,
    phone: posterPhone,
  });
  const posterName =
    (msg.pushName && !isDefaultNumericLabel(msg.pushName) ? msg.pushName.trim() : '') ||
    (contactInfo?.name && !isDefaultNumericLabel(contactInfo.name) ? contactInfo.name : '') ||
    (posterPhone ? `+${posterPhone}` : 'Friend');

  const botDigits = extractDigits(sock.user?.id);
  const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
  const posterDigits = extractDigits(posterTargetJid);
  if ((botDigits && posterDigits === botDigits) || (botLidDigits && posterDigits === botLidDigits)) {
    return;
  }

  // Enforce Custom Story Whitelist when selected_only mode is active
  const matchedWhitelist = findMatchingStoryWhitelistContact({
    jids: [posterTargetJid, posterPnJid, posterLid, rawPosterJid],
    phone: posterPhone,
    names: [msg.pushName, contactInfo?.name, posterName],
  });
  if (botConfig.storyWhitelistMode === 'selected_only' && !matchedWhitelist) {
    return;
  }

  const insight = await readMediaMessageZeroToken(msg, sock);

  if (botConfig.humanTypingEnabled) {
    scheduleHumanReadReceipt(sock, msg.key, (insight.caption || '').length);
  }

  const cooldownKey = `story:${posterTargetJid}`;
  const lastStoryAction = storyReplyCooldowns.get(cooldownKey) || 0;
  const storyCooldownWindow = botConfig.storyCooldownMs ?? 15 * 60 * 1000;
  const isTakeoverPaused = Date.now() < (ownerTakeoverUntil.get(posterTargetJid) || 0);
  const daily = getDailyReplyStats();
  const canEngagePoster =
    !isTakeoverPaused &&
    daily.count < daily.limit &&
    Date.now() - lastStoryAction >= storyCooldownWindow;

  let reactionSent = '';
  let replySent = '';
  let replyMode: MediaStoryFeedItem['replyMode'] = 'read_only';

  if (canEngagePoster && (botConfig.storyAutoReactEnabled || botConfig.storyAutoReplyEnabled)) {
    storyReplyCooldowns.set(cooldownKey, Date.now());

    if (botConfig.storyAutoReactEnabled && insight.recommendedReaction) {
      const ok = await sendSafeReaction(
        sock,
        'status@broadcast',
        msg.key,
        insight.recommendedReaction,
        [posterTargetJid, rawPosterJid]
      );
      reactionSent = ok ? insight.recommendedReaction : '';
    }

    if (botConfig.storyAutoReplyEnabled) {
      const customNote = matchedWhitelist?.customPrompt?.trim() || '';
      const hasAnyAiProvider =
        geminiPool.hasKeys() ||
        groqReader.hasKeys() ||
        openRouterReader.hasKeys() ||
        huggingFaceReader.hasKeys();
      const useHybridTextAi =
        !botConfig.mediaZeroTokenReplyMode &&
        (insight.caption.trim().length > 14 || customNote.length > 0) &&
        botConfig.aiAssistantEnabled &&
        hasAnyAiProvider;

      if (useHybridTextAi) {
        const res = await runExecutiveAssistantTurn({
          contactJid: posterTargetJid,
          contactName: posterName,
          incomingText: customNote
            ? `${insight.compactContextLine}\n[Owner Custom Story Instruction for ${posterName}: ${customNote}]`
            : insight.compactContextLine,
        });
        if (!res.usedFallback || botConfig.botStaticFallbackEnabled !== false) {
          replySent = res.replyText;
          replyMode = res.usedFallback ? 'zero_token' : 'hybrid_text_ai';
        }
      } else if (botConfig.botStaticFallbackEnabled !== false) {
        const adjustedInsight = applyCustomPromptHintToInsight(insight, customNote);
        const generated = generateZeroTokenMediaReply({
          insight: adjustedInsight,
          context: 'story',
          senderName: posterName,
          tone: botConfig.assistantTone,
          ownerName: botConfig.ownerName,
          previousReplies: getPreviousAssistantRepliesForChat(posterTargetJid),
        });
        replySent = generated.replyText;
        replyMode = 'zero_token';
        await recordZeroTokenMediaExchange({
          chatJid: posterTargetJid,
          displayName: posterName,
          isGroup: false,
          incomingSummary: insight.compactContextLine,
          replyText: replySent,
        });
      }

      if (replySent) {
        if (botConfig.humanTypingEnabled) {
          void sock.sendPresenceUpdate('composing', posterTargetJid).catch(() => {});
        }
        try {
          await sendTrackedMessage(
            sock,
            posterTargetJid,
            { text: replySent },
            { quoted: msg }
          );
          dailyReplyCount += 1;
        } finally {
          if (botConfig.humanTypingEnabled) {
            void sock.sendPresenceUpdate('paused', posterTargetJid).catch(() => {});
          }
        }
      }
    }
  }

  tokenTelemetry.recordZeroTokenMediaRead({
    kind: insight.kind,
    isStory: true,
    repliedWithZeroTokens: replyMode === 'zero_token',
  });

  recordMediaStoryFeedItem({
    source: 'story',
    senderName: posterName,
    senderJid: posterTargetJid,
    kind: insight.kind,
    sentiment: insight.sentiment,
    banglaSceneLabel: insight.banglaSceneLabel,
    compactContextLine: insight.compactContextLine,
    reactionSent,
    replySent,
    replyMode,
  });

  realtimeHub.recordRealtimeEvent({
    dedupeKey: `story|${posterTargetJid}|${msgId || Date.now()}`,
    sourceType: 'story',
    chatJid: posterTargetJid,
    sourceTitle: `${posterName} (Story)`,
    senderName: posterName,
    mediaKind: insight.kind,
    contentText: insight.caption || insight.compactContextLine,
    aiSummary: replySent || insight.banglaSceneLabel,
    eventAtMs: Date.now(),
  });
  realtimeHub.recordMediaVaultItem({
    sourceType: 'story',
    chatJid: posterTargetJid,
    senderName: posterName,
    mediaKind: insight.kind,
    summary: insight.banglaSceneLabel,
    captionOrTranscript: insight.caption || insight.compactContextLine,
    mimeType: '',
    durationSec: 0,
  });

  pushLog(
    'autoreply',
    `Story · ${posterName}`,
    `Read Story (${insight.banglaSceneLabel}) [0 Read Tokens]${reactionSent ? ` · React ${reactionSent}` : ''}${replySent ? ` · SMS Replied` : ''}`,
    replySent || reactionSent ? 'success' : 'info'
  );
}

// ----------------------------------------------------------------------------
// Live Baileys Message Handler
// ----------------------------------------------------------------------------
async function handleLiveMessage(sock: WASocket, msg: WAMessage) {
  if (!msg.message) return;
  const remoteJid = msg.key.remoteJid;
  if (!remoteJid) {
    return;
  }

  // Upgrade 2: Read-Only WhatsApp Channels (@newsletter) capture — NEVER reply or react!
  if (remoteJid.endsWith('@newsletter')) {
    const chUnwrapped = unwrapBaileysMessageContent(msg.message).unwrapped;
    const chText = extractMessageText(msg.message);
    const chKind = chUnwrapped?.imageMessage
      ? 'image'
      : chUnwrapped?.videoMessage
        ? 'video'
        : chUnwrapped?.audioMessage
          ? 'audio'
          : chUnwrapped?.documentMessage
            ? 'document'
            : chUnwrapped?.stickerMessage
              ? 'sticker'
              : 'text';
    if (chText || chKind !== 'text') {
      const chName = (msg.pushName && msg.pushName.trim()) || remoteJid.split('@')[0];
      const rec = realtimeHub.recordChannelPost({
        channelJid: remoteJid,
        channelName: chName,
        text: chText,
        mediaKind: chKind,
        msgId: msg.key.id || undefined,
      });
      pushLog('autoreply', `Channel · ${rec.name}`, `Read-only post (${chKind}): ${(chText || `[${chKind}]`).slice(0, 70)}`, 'info');
    }
    return;
  }

  // Handle WhatsApp Stories (status@broadcast) with 0-Token Media Reader
  if (remoteJid === 'status@broadcast') {
    await processStoryBroadcast(sock, msg);
    return;
  }

  if (remoteJid.endsWith('@broadcast')) {
    return;
  }

  const isGroup = isJidGroup(remoteJid) ?? false;
  chatScannerAnchors.recordOldestAnchor({
    chatId: sanitizeId(remoteJid),
    remoteJid,
    id: msg.key?.id,
    fromMe: msg.key?.fromMe,
    participant: msg.key?.participant,
    timestampMs: Date.parse(toTimestampIso(msg.messageTimestamp)) || Date.now(),
  });
  const text = extractMessageText(msg.message);
  const unwrappedMsg = unwrapBaileysMessageContent(msg.message).unwrapped;
  const isIncomingReaction = Boolean(unwrappedMsg?.reactionMessage);
  const senderJid = isGroup ? msg.key.participant || remoteJid : remoteJid;
  const senderAlt = (msg.key as { participantAlt?: string }).participantAlt;

  const selfBotDigits = extractDigits(sock.user?.id);
  const selfBotLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
  const selfPairingDigits = extractDigits(currentPairingPhone);
  const selfRemoteDigits = extractDigits(remoteJid);
  const selfRemoteAltDigits = extractDigits((msg.key as { remoteJidAlt?: string }).remoteJidAlt);
  const matchesSelfDigits = (candidate: string) =>
    Boolean(candidate) &&
    ((Boolean(selfBotDigits) && candidate === selfBotDigits) ||
      (Boolean(selfBotLidDigits) && candidate === selfBotLidDigits) ||
      (Boolean(selfPairingDigits) && candidate === selfPairingDigits));
  const isSelfChatTarget =
    !isGroup && (matchesSelfDigits(selfRemoteDigits) || matchesSelfDigits(selfRemoteAltDigits));

  // Self-Chat ("Message Yourself") direct Owner Copilot + Approval Card Handler (Poll / Reaction / Swipe-Reply)
  if (isSelfChatTarget && msg.key.fromMe) {
    const msgId = msg.key.id || '';
    if (msgId && botSentMessageIds.has(msgId)) {
      return;
    }

    // Card Handler A: Native 1-Tap Poll Vote on Approval Card Poll
    const pollUpdateMsg = unwrappedMsg?.pollUpdateMessage || msg.message?.pollUpdateMessage;
    if (pollUpdateMsg?.pollCreationMessageKey?.id && pollUpdateMsg?.vote) {
      if (msgId) {
        if (processedSelfMsgIds.get(msgId)) return;
        processedSelfMsgIds.set(msgId, Date.now() + 10 * 60_000);
      }
      const matchedPollCard = harnessSuite.findPendingApprovalByMessageId(
        pollUpdateMsg.pollCreationMessageKey.id
      );
      if (matchedPollCard) {
        const decision = decodeWhatsAppPollApprovalDecision({
          item: matchedPollCard,
          sock,
          remoteJid,
          pollUpdateMsg,
        });
        if (decision !== null) {
          await executeAndReportWhatsAppApprovalCardDecision(
            sock,
            remoteJid,
            matchedPollCard.id,
            decision
          );
        }
      }
      return;
    }

    // Card Handler B: Emoji Reaction (👍/✅ = Approve, 👎/❌ = Reject) on Approval Card or Poll
    if (isIncomingReaction) {
      const reactMsg = unwrappedMsg?.reactionMessage;
      const targetReactMsgId = reactMsg?.key?.id || '';
      const emoji = (reactMsg?.text || '').trim();
      if (targetReactMsgId && emoji) {
        const matchedReactCard = harnessSuite.findPendingApprovalByMessageId(targetReactMsgId);
        if (matchedReactCard) {
          const decision = parseOwnerApprovalReplyDecision(emoji);
          if (decision !== null) {
            await executeAndReportWhatsAppApprovalCardDecision(
              sock,
              remoteJid,
              matchedReactCard.id,
              decision
            );
          }
        }
      }
      return;
    }

    const fpKey = `${remoteJid}|${text.slice(0, 80)}`;
    const fpExp = recentSelfBotTextCache.get(fpKey);
    if (fpExp && fpExp > Date.now()) {
      return;
    }
    if (msgId) {
      const prevExp = processedSelfMsgIds.get(msgId);
      if (prevExp && prevExp > Date.now()) {
        return;
      }
      processedSelfMsgIds.set(msgId, Date.now() + 10 * 60_000);
      if (processedSelfMsgIds.size > 200) {
        const firstKey = processedSelfMsgIds.keys().next().value;
        if (firstKey) processedSelfMsgIds.delete(firstKey);
      }
    }

    // Card Handler C: Swipe-Reply (Quoted Reply) on Approval Card or Poll ("হ্যাঁ"/"yes"/"ok" vs "না"/"no")
    const quotedStanzaId = (
      unwrappedMsg?.extendedTextMessage?.contextInfo as { stanzaId?: string } | undefined
    )?.stanzaId;
    if (quotedStanzaId && text) {
      const matchedQuotedCard = harnessSuite.findPendingApprovalByMessageId(quotedStanzaId);
      if (matchedQuotedCard) {
        const decision = parseOwnerApprovalReplyDecision(text);
        if (decision !== null) {
          await executeAndReportWhatsAppApprovalCardDecision(
            sock,
            remoteJid,
            matchedQuotedCard.id,
            decision,
            msg
          );
          return;
        }
      }
    }

    const hasSelfMedia = Boolean(
      unwrappedMsg?.imageMessage ||
        unwrappedMsg?.videoMessage ||
        unwrappedMsg?.stickerMessage ||
        unwrappedMsg?.audioMessage
    );

    const isExplicitGeminiPrefix =
      text.toLowerCase().startsWith(`${PREFIX}ai `) || text.toLowerCase().startsWith(`${PREFIX}gemini `);

    if (botConfig.selfChatCopilotEnabled !== false && !isExplicitGeminiPrefix && (text || hasSelfMedia)) {
      enqueuePrivateReply('__self_chat__', async () => {
        if (currentSocket !== sock || botConfig.selfChatCopilotEnabled === false) return;
        let mediaInsight: MediaInsight | null = null;
        let voiceTranscript: string | null = null;
        let visionSummary: string | null = null;
        if (hasSelfMedia) {
          mediaInsight = await readMediaMessageZeroToken(msg, sock);
          if (unwrappedMsg?.audioMessage) {
            voiceTranscript = await tryTranscribeVoiceNoteWithGroq(msg, sock);
            if (voiceTranscript && mediaInsight?.isMedia) {
              mediaInsight = {
                ...mediaInsight,
                caption: voiceTranscript,
                compactContextLine: `[ভয়েস কমান্ড ট্রান্সক্রিপ্ট]: "${voiceTranscript}"`,
              };
            }
          } else if (
            unwrappedMsg?.imageMessage &&
            shouldTriggerConditionalVision({
              isSelfChat: true,
              caption: text || mediaInsight?.caption,
              mediaKind: mediaInsight?.kind || 'photo',
              enabled: botConfig.conditionalVisionEnabled !== false,
            })
          ) {
            visionSummary = await tryAnalyzeImageWithConditionalVision(
              msg,
              sock,
              true,
              text || mediaInsight?.caption || ''
            );
            if (visionSummary && mediaInsight?.isMedia) {
              mediaInsight = {
                ...mediaInsight,
                compactContextLine: `[ইমেজ ভিশন অ্যানালাইসিস]: ${visionSummary}`,
              };
            }
          }
          if (mediaInsight?.isMedia) {
            realtimeHub.recordMediaVaultItem({
              sourceType: 'dm',
              chatJid: remoteJid,
              senderName: 'Owner (Self-Chat)',
              mediaKind: mediaInsight.kind,
              summary: visionSummary ? visionSummary.slice(0, 120) : mediaInsight.banglaSceneLabel,
              captionOrTranscript: voiceTranscript || visionSummary || text || mediaInsight.caption || mediaInsight.compactContextLine,
              mimeType: '',
              durationSec: Number(unwrappedMsg?.audioMessage?.seconds || 0),
            });
          }
        }
        const effectiveText =
          voiceTranscript ||
          (visionSummary ? `${text ? `${text}\n` : ''}[ইমেজ ভিশন অ্যানালাইসিস]: ${visionSummary}` : '') ||
          text ||
          mediaInsight?.caption ||
          '';
        if (unwrappedMsg?.audioMessage && !voiceTranscript && !text) {
          const fallbackVoiceText =
            '🎤 ভয়েস নোটটি এই মুহূর্তে টেক্সটে রূপান্তর করা যায়নি। `GROQ_API_KEY` সচল আছে কি না চেক করুন অথবা কমান্ডটি লিখে পাঠান।';
          const replyFp = `${remoteJid}|${fallbackVoiceText.slice(0, 80)}`;
          recentSelfBotTextCache.set(replyFp, Date.now() + 25_000);
          await sendTrackedMessage(sock, remoteJid, { text: fallbackVoiceText }, { quoted: msg });
          pushLog('autoreply', 'Self-Chat Voice', 'Voice note transcription unavailable (no Whisper transcript)', 'info');
          return;
        }
        if (voiceTranscript) {
          pushLog('autoreply', 'Self-Chat Voice', `🎤 Transcribed voice command: "${voiceTranscript.slice(0, 80)}"`, 'info');
        }
        if (!effectiveText && !mediaInsight?.isMedia) return;

        if (botConfig.humanTypingEnabled) {
          scheduleHumanReadReceipt(sock, msg.key, effectiveText.length);
          void sock.sendPresenceUpdate('composing', remoteJid).catch(() => {});
        }
        try {
          if (msg.key?.id && remoteJid) {
            void sock.sendMessage(remoteJid, { react: { text: '👀', key: msg.key } }).catch(() => {});
          }
          const copilotRes = await executeZeroTokenSelfChatTurn({
            incomingText: effectiveText,
            mediaInsight,
          });
          // Register text fingerprint BEFORE sending so Baileys echo never loops
          const replyFp = `${remoteJid}|${copilotRes.replyText.slice(0, 80)}`;
          recentSelfBotTextCache.set(replyFp, Date.now() + 25_000);
          if (recentSelfBotTextCache.size > 80) {
            const firstFp = recentSelfBotTextCache.keys().next().value;
            if (firstFp) recentSelfBotTextCache.delete(firstFp);
          }

          await sendTrackedMessage(sock, remoteJid, { text: copilotRes.replyText }, { quoted: msg });
          if (msg.key?.id && remoteJid) {
            void sock.sendMessage(remoteJid, { react: { text: '✅', key: msg.key } }).catch(() => {});
          }
          pushLog(
            'autoreply',
            'Self-Chat Copilot',
            copilotRes.actionSummary,
            'success'
          );
        } finally {
          if (botConfig.humanTypingEnabled) {
            void sock.sendPresenceUpdate('paused', remoteJid).catch(() => {});
          }
        }
      });
      return;
    }
  }

  // Detect manual human owner reply (in external DM OR Group — never in Self-Chat) -> save to memory & pause AI temporarily
  if (msg.key.fromMe && !isSelfChatTarget) {
    const msgId = msg.key.id;
    const isCommand = text.startsWith(PREFIX);
    if (msgId && !botSentMessageIds.has(msgId) && !isCommand && !isIncomingReaction && text) {
      let chatDisplayName = msg.pushName;
      if (isGroup) {
        const meta = await getCachedGroupMetadata(sock, remoteJid).catch(() => null);
        if (meta?.subject) chatDisplayName = meta.subject;
      }
      recordOwnerManualTurn(remoteJid, text, chatDisplayName);
      const learnedRes = adaptiveEngine.observeOwnerHumanMessage({
        contactJid: remoteJid,
        contactName: chatDisplayName || undefined,
        text,
        isGroup,
        learningEnabled: botConfig.styleLearningEnabled !== false,
      });
      if (learnedRes.capturedTakeoverCorrection) {
        pushLog(
          'autoreply',
          chatDisplayName || extractDigits(remoteJid) || remoteJid,
          'Learned takeover style correction (Do/Don\'t diff) for future replies.',
          'success'
        );
      }
      if (botConfig.takeoverPauseMs > 0) {
        // In private DMs, respect the full takeoverPauseMs (e.g. 30m).
        // In Groups, pause briefly (max 45s) so casual owner chatter does not freeze Group AI Clone for 30 minutes!
        const effectivePauseMs = isGroup
          ? Math.min(botConfig.takeoverPauseMs, 45_000)
          : botConfig.takeoverPauseMs;
        ownerTakeoverUntil.set(remoteJid, Date.now() + effectivePauseMs);
        const pauseLabel =
          effectivePauseMs >= 60_000
            ? `${Math.round(effectivePauseMs / 60_000)}m`
            : `${Math.round(effectivePauseMs / 1000)}s`;
        pushLog(
          'autoreply',
          chatDisplayName || extractDigits(remoteJid) || remoteJid,
          `Owner typed manually${isGroup ? ' in group' : ''}; AI paused for ${pauseLabel}${isGroup ? ' (.pause for full, .resume to clear)' : ''}.`,
          'info'
        );
      }
    }
  }

  // 0. 104-Harness Inbound Guard & NLP Pre-Inspection (skips self-chat, own echoes, & prefix commands)
  const isOwnerPrefixCommand = text.startsWith(PREFIX);
  let inboundAudit: ReturnType<HarnessSuite104['inspectInboundMessage']> | null = null;
  if (!isSelfChatTarget && !msg.key.fromMe && !isOwnerPrefixCommand) {
    const mediaKind = unwrappedMsg?.stickerMessage
      ? 'sticker'
      : unwrappedMsg?.audioMessage
        ? 'audio'
        : unwrappedMsg?.videoMessage
          ? 'video'
          : unwrappedMsg?.imageMessage
            ? 'image'
            : unwrappedMsg?.documentMessage
              ? 'document'
              : unwrappedMsg?.contactMessage
                ? 'vcard'
                : unwrappedMsg?.locationMessage
                  ? 'location'
                  : 'text';
    const contextInfo = (unwrappedMsg?.extendedTextMessage?.contextInfo ||
      unwrappedMsg?.imageMessage?.contextInfo ||
      unwrappedMsg?.videoMessage?.contextInfo) as { forwardingScore?: number; quotedMessage?: Record<string, unknown> } | undefined;
    inboundAudit = harnessSuite.inspectInboundMessage({
      msgId: msg.key.id || '',
      chatJid: remoteJid,
      senderJid,
      senderName: msg.pushName || extractDigits(senderJid) || 'Contact',
      text,
      isGroup,
      isSelfChat: false,
      isFromMe: false,
      mediaKind,
      mediaDurationSec: Number(unwrappedMsg?.audioMessage?.seconds || unwrappedMsg?.videoMessage?.seconds || 0),
      mediaBytes: Number(unwrappedMsg?.audioMessage?.fileLength || 0),
      forwardingScore: Number(contextInfo?.forwardingScore || 0),
      timestampSec: Number(msg.messageTimestamp || 0),
      vcard: unwrappedMsg?.contactMessage?.vcard || undefined,
      location: unwrappedMsg?.locationMessage
        ? {
            lat: Number(unwrappedMsg.locationMessage.degreesLatitude || 0),
            lng: Number(unwrappedMsg.locationMessage.degreesLongitude || 0),
            name: unwrappedMsg.locationMessage.name || undefined,
          }
        : null,
    });

    if (!inboundAudit.allowed) {
      return;
    }

    if (inboundAudit.phishingRisk.isSuspicious) {
      pushLog(
        'antilink',
        extractDigits(senderJid) || remoteJid,
        `Phishing Guard (#081) score=${inboundAudit.phishingRisk.score} (${inboundAudit.phishingRisk.reasons.join(', ')})`,
        'blocked'
      );
    }
    if (inboundAudit.promptInjectionDetected) {
      pushLog(
        'system',
        extractDigits(senderJid) || remoteJid,
        'Prompt Injection Guard (#066) flagged adversarial attempt.',
        'blocked'
      );
    }
    if (inboundAudit.stickerFloodTriggered && isGroup && botConfig.botGuardEnabled !== false) {
      try {
        const metadata = await getCachedGroupMetadata(sock, remoteJid);
        const botIsAdmin = isParticipantAdmin(metadata, sock.user?.id, (sock.user as { lid?: string } | undefined)?.lid);
        const senderIsAdmin = isParticipantAdmin(metadata, senderJid, senderAlt);
        if (botIsAdmin && !senderIsAdmin) {
          await withTimeout(sock.sendMessage(remoteJid, { delete: msg.key }), 15_000, 'Sticker flood delete');
          const strikes = harnessSuite.addGroupStrike(remoteJid, senderJid);
          pushLog(
            'antilink',
            extractDigits(senderJid) || senderJid,
            `Sticker Flood (#024) deleted in ${metadata.subject || remoteJid} (strike ${strikes})`,
            'blocked'
          );
          return;
        }
      } catch (err) {
        pushLog('antilink', remoteJid, `Sticker flood check failed: ${(err as Error).message}`, 'error');
      }
    }
    if (inboundAudit.isOptedOut && !isGroup) {
      pushLog('autoreply', extractDigits(senderJid) || remoteJid, 'Contact Opt-Out (#069): auto-reply suppressed.', 'info');
      return;
    }
  }

  // 1. Group Anti-Link Protection (Runs independently under Bot Guard Machine)
  const linkScanText = [
    text,
    unwrappedMsg?.extendedTextMessage?.matchedText,
    (unwrappedMsg?.extendedTextMessage as { canonicalUrl?: string | null } | undefined)?.canonicalUrl,
  ]
    .filter((v): v is string => Boolean(v && v.trim()))
    .join('\n');
  if (isGroup && botConfig.botGuardEnabled !== false && isGroupAntilinkEnabled(remoteJid) && linkScanText) {
    const isAntiLinkCommand = text.toLowerCase().startsWith(`${PREFIX}antilink`);
    if (!isAntiLinkCommand && !msg.key.fromMe && containsLink(linkScanText)) {
      try {
        const metadata = await getCachedGroupMetadata(sock, remoteJid);
        const botIsAdmin = isParticipantAdmin(metadata, sock.user?.id, (sock.user as { lid?: string } | undefined)?.lid);
        const senderIsAdmin = isParticipantAdmin(metadata, senderJid, senderAlt);

        if (botIsAdmin && !senderIsAdmin) {
          await withTimeout(sock.sendMessage(remoteJid, { delete: msg.key }), 15_000, 'Anti-Link delete');
          const senderTag = senderJid.split('@')[0];
          const strikes = harnessSuite.addGroupStrike(remoteJid, senderJid);
          if (botConfig.botModerationReplyEnabled !== false) {
            await sendTrackedMessage(sock, remoteJid, {
              text: `🚫 *Anti-Link Protection*\n@${senderTag}, links are not allowed in this group. Your message has been deleted. (Strike: ${strikes})`,
              mentions: [senderJid],
            });
          }
          pushLog(
            'antilink',
            senderTag,
            `Deleted link in ${metadata.subject || remoteJid}${botConfig.botModerationReplyEnabled === false ? ' [Silent Delete]' : ''}`,
            'blocked'
          );
          return;
        }
        if (!botIsAdmin) {
          pushThrottledGroupDiag(
            `antilink_not_admin_${remoteJid}`,
            120_000,
            'Anti-Link',
            `Skipped link deletion in "${metadata.subject || remoteJid}": bot account is not admin in group metadata.`,
            'info'
          );
        }
      } catch (err) {
        pushLog('antilink', remoteJid, `Failed anti-link deletion: ${(err as Error).message}`, 'error');
      }
    }
  }

  // 1B. Group Anti-BadWord & Anti-Sticker Protection (3/3 Warning -> Auto-Kick)
  if (isGroup && botConfig.botGuardEnabled !== false && !msg.key.fromMe && !isOwnerPrefixCommand) {
    const isStickerMsg = Boolean(unwrappedMsg?.stickerMessage);
    const badWordHit = Boolean(text && realtimeHub.isAntiBadWordEnabled(remoteJid) && containsBadWord(text));
    const stickerBlocked = Boolean(isStickerMsg && realtimeHub.isAntiStickerEnabled(remoteJid));
    if (badWordHit || stickerBlocked) {
      try {
        const metadata = await getCachedGroupMetadata(sock, remoteJid);
        const botIsAdmin = isParticipantAdmin(metadata, sock.user?.id, (sock.user as { lid?: string } | undefined)?.lid);
        const senderIsAdmin = isParticipantAdmin(metadata, senderJid, senderAlt);
        if (botIsAdmin && !senderIsAdmin) {
          await withTimeout(sock.sendMessage(remoteJid, { delete: msg.key }), 15_000, 'Group guard delete');
          const senderTag = senderJid.split('@')[0];
          const warns = realtimeHub.incrementWarning(remoteJid, senderJid);
          if (warns >= 3) {
            await sock.groupParticipantsUpdate(remoteJid, [senderJid], 'remove');
            realtimeHub.resetWarning(remoteJid, senderJid);
            if (botConfig.botModerationReplyEnabled !== false) {
              await sendTrackedMessage(sock, remoteJid, {
                text: `🚫 @${senderTag}-কে ৩/৩ ওয়ার্নিংয়ের কারণে (${badWordHit ? 'অশালীন ভাষা' : 'নিষিদ্ধ স্টিকার'}) গ্রুপ থেকে কিক করা হয়েছে।`,
                mentions: [senderJid],
              });
            }
            pushLog('antilink', senderTag, `Auto-kicked after 3/3 (${badWordHit ? 'badword' : 'sticker'})`, 'blocked');
          } else {
            if (botConfig.botModerationReplyEnabled !== false) {
              await sendTrackedMessage(sock, remoteJid, {
                text: `⚠️ @${senderTag}, এই গ্রুপে ${badWordHit ? 'অশালীন ভাষা' : 'স্টিকার'} নিষিদ্ধ! মেসেজ ডিলিট করা হয়েছে। (Warning: ${warns}/3)`,
                mentions: [senderJid],
              });
            }
            pushLog(
              'antilink',
              senderTag,
              `Deleted ${badWordHit ? 'badword' : 'sticker'} (warn ${warns}/3)${botConfig.botModerationReplyEnabled === false ? ' [Silent Delete]' : ''}`,
              'blocked'
            );
          }
          return;
        }
      } catch (err) {
        pushLog('antilink', remoteJid, `Moderation check failed: ${(err as Error).message}`, 'error');
      }
    }
  }

  // 2. Prefix Commands
  if (text.startsWith(PREFIX)) {
    const withoutPrefix = text.slice(PREFIX.length).trim();
    const firstSpace = withoutPrefix.search(/\s+/);
    const command = (firstSpace === -1 ? withoutPrefix : withoutPrefix.slice(0, firstSpace)).toLowerCase();
    const argsText = firstSpace === -1 ? '' : withoutPrefix.slice(firstSpace).trim();

    if (command === 'ai' || command === 'gemini') {
      if (!argsText) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: `Please provide a prompt.\nExample: *${PREFIX}ai Explain quantum computing*` },
          { quoted: msg }
        );
        return;
      }
      try {
        await sock.sendPresenceUpdate('composing', remoteJid);
        const reply = await askGemini(argsText);
        await sendTrackedMessage(sock, remoteJid, { text: reply }, { quoted: msg });
        pushLog('gemini', extractDigits(senderJid) || remoteJid, `Answered .${command} query`, 'success');
      } catch (err) {
        pushLog('gemini', extractDigits(senderJid) || remoteJid, `Gemini error: ${(err as Error).message}`, 'error');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '❌ Failed to get a response from Gemini AI. Please try again shortly.' },
          { quoted: msg }
        );
      } finally {
        await sock.sendPresenceUpdate('paused', remoteJid).catch(() => {});
      }
      return;
    }

    if (command === 'antilink') {
      if (!isGroup) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '⚠️ The *.antilink* command can only be used inside WhatsApp groups.' },
          { quoted: msg }
        );
        return;
      }

      const metadata = await getCachedGroupMetadata(sock, remoteJid);
      const senderIsAdmin = isParticipantAdmin(metadata, senderJid, senderAlt) || isOwnerOrSelf(msg, sock);
      if (!senderIsAdmin) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '⛔ Only group admins can configure Anti-Link settings.' },
          { quoted: msg }
        );
        return;
      }

      const subArgs = argsText.toLowerCase().split(/\s+/);
      if (subArgs[0] === 'delete' && subArgs[1] === 'on') {
        botConfig.antilinkGroups[remoteJid] = true;
        persistConfig();
        pushLog('antilink', metadata.subject || remoteJid, 'Enabled .antilink delete on', 'success');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '✅ *Anti-Link Delete Mode is now ON* for this group.' },
          { quoted: msg }
        );
        return;
      }

      if (subArgs[0] === 'delete' && subArgs[1] === 'off') {
        botConfig.antilinkGroups[remoteJid] = false;
        persistConfig();
        pushLog('antilink', metadata.subject || remoteJid, 'Disabled .antilink delete off', 'info');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '🛑 *Anti-Link Delete Mode is now OFF* for this group.' },
          { quoted: msg }
        );
        return;
      }

      await sendTrackedMessage(
        sock,
        remoteJid,
        {
          text: `🛡️ *Anti-Link Status:* ${isGroupAntilinkEnabled(remoteJid) ? 'ON' : 'OFF'}\nUsage: *${PREFIX}antilink delete on* | *${PREFIX}antilink delete off*`,
        },
        { quoted: msg }
      );
      return;
    }

    if (command === 'autoreply') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '⛔ Only the bot owner can toggle private auto-reply mode.' },
          { quoted: msg }
        );
        return;
      }
      const mode = argsText.toLowerCase();
      if (mode === 'on') {
        botConfig.autoreply = true;
        persistConfig();
        pushLog('autoreply', 'Owner', 'Enabled .autoreply on', 'success');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '✅ *Private Auto-Reply Assistant is now ON.*' },
          { quoted: msg }
        );
        return;
      }
      if (mode === 'off') {
        botConfig.autoreply = false;
        persistConfig();
        pushLog('autoreply', 'Owner', 'Disabled .autoreply off', 'info');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '🛑 *Private Auto-Reply Assistant is now OFF.*' },
          { quoted: msg }
        );
        return;
      }
      await sendTrackedMessage(
        sock,
        remoteJid,
        {
          text: `🤖 *Private Auto-Reply Status:* ${botConfig.autoreply ? 'ON' : 'OFF'}\nUsage: *${PREFIX}autoreply on* | *${PREFIX}autoreply off*`,
        },
        { quoted: msg }
      );
      return;
    }

    if (command === 'groupai') {
      if (!isGroup) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '⚠️ The *.groupai* command can only be used inside WhatsApp groups.' },
          { quoted: msg }
        );
        return;
      }

      const metadata = await getCachedGroupMetadata(sock, remoteJid);
      const senderIsAdmin = isParticipantAdmin(metadata, senderJid, senderAlt) || isOwnerOrSelf(msg, sock);
      if (!senderIsAdmin) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '⛔ Only the bot owner or group admins can configure Group AI Clone.' },
          { quoted: msg }
        );
        return;
      }

      const sub = argsText.toLowerCase().trim();
      if (sub === 'on') {
        botConfig.groupAiEnabled = true;
        botConfig.groupAiGroups[remoteJid] = true;
        ownerTakeoverUntil.delete(remoteJid);
        autoReplyCooldowns.delete(remoteJid);
        persistConfig();
        pushLog('autoreply', metadata.subject || remoteJid, 'Enabled .groupai on (takeover/cooldown cleared)', 'success');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: `✅ *Group AI Clone is now ON* for *${metadata.subject || 'this group'}* (${botConfig.groupAiMode}).` },
          { quoted: msg }
        );
        return;
      }
      if (sub === 'off') {
        botConfig.groupAiGroups[remoteJid] = false;
        persistConfig();
        pushLog('autoreply', metadata.subject || remoteJid, 'Disabled .groupai off', 'info');
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: '🛑 *Group AI Clone is now OFF* for this group.' },
          { quoted: msg }
        );
        return;
      }
      if (sub === 'mode smart' || sub === 'smart') {
        botConfig.groupAiMode = 'smart_blend';
        persistConfig();
        await sendTrackedMessage(sock, remoteJid, { text: '🎭 Group AI mode set to *smart_blend* (observe, react, banter, debate & flirt naturally).' }, { quoted: msg });
        return;
      }
      if (sub === 'mode mention' || sub === 'mention') {
        botConfig.groupAiMode = 'mention_only';
        persistConfig();
        await sendTrackedMessage(sock, remoteJid, { text: '🏷️ Group AI mode set to *mention_only* (observes all messages, replies when tagged/replied).' }, { quoted: msg });
        return;
      }
      if (sub === 'mode active' || sub === 'active') {
        botConfig.groupAiMode = 'active_chat';
        persistConfig();
        await sendTrackedMessage(sock, remoteJid, { text: '⚡ Group AI mode set to *active_chat* (lively participation).' }, { quoted: msg });
        return;
      }

      const isEnabledHere = isGroupAiEnabledForGroup(remoteJid);
      await sendTrackedMessage(
        sock,
        remoteJid,
        {
          text: `🎭 *Group AI Clone Status:* ${isEnabledHere ? 'ON' : 'OFF'} (Mode: *${botConfig.groupAiMode}*)\nUsage: *${PREFIX}groupai on* | *${PREFIX}groupai off* | *${PREFIX}groupai mode smart|mention|active*`,
        },
        { quoted: msg }
      );
      return;
    }

    if (command === 'resume' || command === 'pause') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the owner can pause or resume AI.' }, { quoted: msg });
        return;
      }
      if (command === 'resume') {
        ownerTakeoverUntil.delete(remoteJid);
        autoReplyCooldowns.delete(remoteJid);
        pushLog('autoreply', extractDigits(remoteJid) || remoteJid, 'Owner resumed AI via .resume command.', 'success');
        await sendTrackedMessage(sock, remoteJid, { text: '▶️ *AI Clone resumed* immediately for this chat!' }, { quoted: msg });
      } else {
        const pauseMs = Math.max(60_000, botConfig.takeoverPauseMs || 30 * 60 * 1000);
        ownerTakeoverUntil.set(remoteJid, Date.now() + pauseMs);
        pushLog('autoreply', extractDigits(remoteJid) || remoteJid, `Owner manually paused AI via .pause (${Math.round(pauseMs / 60000)}m).`, 'info');
        await sendTrackedMessage(sock, remoteJid, { text: `⏸️ *AI Clone paused* for ${Math.round(pauseMs / 60000)} minutes here. Send *${PREFIX}resume* anytime.` }, { quoted: msg });
      }
      return;
    }

    if (command === 'delay') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the owner can configure reply delay.' }, { quoted: msg });
        return;
      }
      const parsed = argsText.toLowerCase() === 'off' ? 0 : parseBanglaDurationMs(argsText);
      if (parsed === null || parsed > 120_000) {
        await sendTrackedMessage(
          sock,
          remoteJid,
          { text: `⏱️ বর্তমান রিপ্লাই ডিলে: *${Math.round((botConfig.replyDelayMs || 0) / 1000)}s*\nব্যবহার: *.delay 3s* | *.delay 20s* | *.delay off*` },
          { quoted: msg }
        );
        return;
      }
      botConfig = normalizeConfig({ ...botConfig, replyDelayMs: parsed, configUpdatedAt: new Date().toISOString() });
      persistConfig(true);
      await sendTrackedMessage(sock, remoteJid, { text: `⏱️ রিপ্লাই ডিলে টাইমার সেট: *${Math.round(parsed / 1000)} সেকেন্ড*।` }, { quoted: msg });
      return;
    }

    if (command === 'dmreact') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the owner can toggle DM reactions.' }, { quoted: msg });
        return;
      }
      const m = argsText.toLowerCase();
      if (m === 'on' || m === 'off') {
        botConfig = normalizeConfig({ ...botConfig, dmReactionEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
        persistConfig(true);
        await sendTrackedMessage(sock, remoteJid, { text: `${m === 'on' ? '❤️' : '🔕'} DM Auto-Reaction *${m.toUpperCase()}*!` }, { quoted: msg });
      } else {
        await sendTrackedMessage(sock, remoteJid, { text: `DM React: *${botConfig.dmReactionEnabled !== false ? 'ON' : 'OFF'}* (usage: .dmreact on|off)` }, { quoted: msg });
      }
      return;
    }

    if (command === 'pacing') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the owner can toggle auto human pacing.' }, { quoted: msg });
        return;
      }
      const m = argsText.toLowerCase();
      if (m === 'on' || m === 'off') {
        botConfig = normalizeConfig({ ...botConfig, humanAutoPacingEnabled: m === 'on', ...(m === 'on' ? { replyDelayMs: 0 } : {}), configUpdatedAt: new Date().toISOString() });
        persistConfig(true);
        await sendTrackedMessage(sock, remoteJid, { text: `🧠 Auto Human Pacing *${m.toUpperCase()}*!` }, { quoted: msg });
      } else {
        await sendTrackedMessage(sock, remoteJid, { text: `Auto Human Pacing: *${botConfig.humanAutoPacingEnabled !== false ? 'ON' : 'OFF'}* (usage: .pacing on|off)` }, { quoted: msg });
      }
      return;
    }

    if (command === 'botguard' || command === 'modreply' || command === 'staticreply' || command === 'callreply') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the bot owner can change machine controls.' }, { quoted: msg });
        return;
      }
      const m = argsText.toLowerCase();
      if (command === 'botguard') {
        if (m === 'on' || m === 'off') {
          botConfig = normalizeConfig({ ...botConfig, botGuardEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
          persistConfig(true);
          await sendTrackedMessage(sock, remoteJid, { text: `🛡️ Bot Guard Machine (Anti-Link / Anti-Sticker / Anti-BadWord) *${m.toUpperCase()}*!` }, { quoted: msg });
        } else {
          await sendTrackedMessage(sock, remoteJid, { text: `🛡️ Bot Guard Machine: *${botConfig.botGuardEnabled !== false ? 'ON' : 'OFF'}* (usage: .botguard on|off)` }, { quoted: msg });
        }
        return;
      }
      if (command === 'modreply') {
        if (m === 'on' || m === 'off') {
          botConfig = normalizeConfig({ ...botConfig, botModerationReplyEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
          persistConfig(true);
          await sendTrackedMessage(sock, remoteJid, { text: m === 'on' ? '📢 Group Guard Warning Replies *ON*!' : '🤫 Silent Delete Mode *ON* (Moderation Replies *OFF* — deletes violations silently)!' }, { quoted: msg });
        } else {
          await sendTrackedMessage(sock, remoteJid, { text: `📢 Guard Warning Replies: *${botConfig.botModerationReplyEnabled !== false ? 'ON' : 'OFF (Silent Delete)'}* (usage: .modreply on|off)` }, { quoted: msg });
        }
        return;
      }
      if (command === 'staticreply') {
        if (m === 'on' || m === 'off') {
          botConfig = normalizeConfig({ ...botConfig, botStaticFallbackEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
          persistConfig(true);
          await sendTrackedMessage(sock, remoteJid, { text: `💬 Static/Offline Bot Fallback Replies *${m.toUpperCase()}*!` }, { quoted: msg });
        } else {
          await sendTrackedMessage(sock, remoteJid, { text: `💬 Static/Offline Bot Replies: *${botConfig.botStaticFallbackEnabled !== false ? 'ON' : 'OFF'}* (usage: .staticreply on|off)` }, { quoted: msg });
        }
        return;
      }
      if (command === 'callreply') {
        if (m === 'on' || m === 'off') {
          botConfig = normalizeConfig({ ...botConfig, callAutoReplyEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
          persistConfig(true);
          await sendTrackedMessage(sock, remoteJid, { text: `📞 Incoming Call Auto-Reply *${m.toUpperCase()}*!` }, { quoted: msg });
        } else {
          await sendTrackedMessage(sock, remoteJid, { text: `📞 Call Auto-Reply: *${botConfig.callAutoReplyEnabled !== false ? 'ON' : 'OFF'}* (usage: .callreply on|off)` }, { quoted: msg });
        }
        return;
      }
    }

    if (command === 'batch') {
      if (!isOwnerOrSelf(msg, sock)) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ Only the owner can toggle burst message batching.' }, { quoted: msg });
        return;
      }
      const m = argsText.toLowerCase();
      if (m === 'on' || m === 'off') {
        botConfig = normalizeConfig({ ...botConfig, burstDebounceEnabled: m === 'on', configUpdatedAt: new Date().toISOString() });
        persistConfig(true);
        await sendTrackedMessage(sock, remoteJid, { text: `📦 Burst Message Batching *${m.toUpperCase()}*!` }, { quoted: msg });
      } else {
        await sendTrackedMessage(sock, remoteJid, { text: `Burst Batching: *${botConfig.burstDebounceEnabled !== false ? 'ON' : 'OFF'}* (usage: .batch on|off)` }, { quoted: msg });
      }
      return;
    }

    const groupModCmdMap: Record<string, GroupModActionType> = {
      kick: 'kick',
      add: 'add',
      promote: 'promote',
      demote: 'demote',
      warn: 'warn',
      resetwarn: 'resetwarn',
      mute: 'mute_lock',
      lock: 'mute_lock',
      unmute: 'unmute_unlock',
      unlock: 'unmute_unlock',
      tagall: 'tagall',
      hidetag: 'hidetag',
      summary: 'group_summary',
    };
    if (command in groupModCmdMap || command === 'antisticker' || command === 'antibad') {
      if (!isGroup) {
        await sendTrackedMessage(sock, remoteJid, { text: `⚠️ *.${command}* শুধুমাত্র গ্রুপে কাজ করে।` }, { quoted: msg });
        return;
      }
      const metadata = await getCachedGroupMetadata(sock, remoteJid);
      const canModerate = isParticipantAdmin(metadata, senderJid, senderAlt) || isOwnerOrSelf(msg, sock);
      if (!canModerate) {
        await sendTrackedMessage(sock, remoteJid, { text: '⛔ শুধুমাত্র গ্রুপ অ্যাডমিন বা বট ওনার এই কমান্ড ব্যবহার করতে পারবেন।' }, { quoted: msg });
        return;
      }
      let modAction: GroupModActionType;
      if (command === 'antisticker') {
        const sub = argsText.toLowerCase();
        modAction = sub === 'off' ? 'antisticker_off' : 'antisticker_on';
      } else if (command === 'antibad') {
        const sub = argsText.toLowerCase();
        modAction = sub === 'off' ? 'antibad_off' : 'antibad_on';
      } else {
        modAction = groupModCmdMap[command];
      }
      const quotedParticipant = (unwrappedMsg?.extendedTextMessage?.contextInfo as { participant?: string } | undefined)?.participant || '';
      const targetArg = argsText || quotedParticipant;
      const modRes = await executeGroupModerationAction(sock, {
        action: modAction,
        groupJid: remoteJid,
        groupName: metadata.subject || remoteJid,
        targetPhoneOrName: targetArg,
        extraText: argsText,
      });
      await sendTrackedMessage(sock, remoteJid, { text: modRes.message }, { quoted: msg });
      return;
    }

    if (command === 'ping') {
      await sendTrackedMessage(sock, remoteJid, { text: '🏓 Pong! Bot is online and active.' }, { quoted: msg });
    }
    return;
  }

  // 3A. Smart Group AI Clone ("আমার কপি" — Observe, React, Debate, Roast, Flirt in Enabled Groups)
  const resolvedSenderLid = isLidJid(senderJid)
    ? senderJid
    : isLidJid(senderAlt)
      ? senderAlt
      : undefined;
  let resolvedSenderPnJid = isPhoneJid(senderJid)
    ? senderJid
    : isPhoneJid(senderAlt)
      ? senderAlt
      : undefined;
  if (!resolvedSenderPnJid && resolvedSenderLid) {
    const mappedPnDigits = await resolveLidToPnDigits(sock, resolvedSenderLid);
    if (mappedPnDigits) {
      resolvedSenderPnJid = `${mappedPnDigits}@s.whatsapp.net`;
    }
  }
  const resolvedSenderPhone = extractPhoneDigitsOnly(resolvedSenderPnJid);

  if (isGroup && !msg.key.fromMe) {
    if (resolvedSenderPnJid || resolvedSenderLid || msg.pushName) {
      upsertContactRecord({
        id: resolvedSenderPnJid || resolvedSenderLid,
        lid: resolvedSenderLid,
        phoneNumber: resolvedSenderPnJid,
        notify: msg.pushName || undefined,
      });
    }
    upsertGroupMemberRecord(remoteJid, {
      jid: resolvedSenderPnJid || senderJid,
      lid: resolvedSenderLid,
      phone: resolvedSenderPhone,
      name: msg.pushName || '',
    });
  }

  const hasNonTextMedia = Boolean(
    unwrappedMsg?.imageMessage ||
      unwrappedMsg?.videoMessage ||
      unwrappedMsg?.stickerMessage ||
      unwrappedMsg?.audioMessage ||
      unwrappedMsg?.reactionMessage
  );

  const activeGroupMission =
    isGroup && !msg.key.fromMe
      ? chatMissionEngine.findActiveMissionForChat({ jids: [remoteJid], scope: 'group_funnel' })
      : null;

  if (
    isGroup &&
    !msg.key.fromMe &&
    botConfig.groupAiEnabled &&
    !isGroupAiEnabledForGroup(remoteJid) &&
    !activeGroupMission
  ) {
    if (text || (hasNonTextMedia && botConfig.mediaIntelligenceEnabled)) {
      pushThrottledGroupDiag(
        `grp_not_enabled:${remoteJid}`,
        180_000,
        extractDigits(remoteJid) || remoteJid,
        'Group AI Master is ON, but this group is not turned ON yet. Click "Turn ON" in Dashboard -> Rules or send .groupai on in this group.',
        'info'
      );
    }
  }

  if (isGroup && (isGroupAiEnabledForGroup(remoteJid) || Boolean(activeGroupMission))) {
    if (msg.key.fromMe) return;
    if (!text && (!hasNonTextMedia || !botConfig.mediaIntelligenceEnabled)) return;

    const botDigits = extractDigits(sock.user?.id);
    const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
    const senderDigits = extractDigits(senderJid);
    if ((botDigits && senderDigits === botDigits) || (botLidDigits && senderDigits === botLidDigits)) {
      return;
    }

    const contactInfo = findContactForIdentity({
      jid: resolvedSenderPnJid || senderJid,
      lid: resolvedSenderLid,
      phone: resolvedSenderPhone,
    });
    const senderName =
      (msg.pushName && !isDefaultNumericLabel(msg.pushName) ? msg.pushName.trim() : '') ||
      (contactInfo?.name && !isDefaultNumericLabel(contactInfo.name) ? contactInfo.name : '') ||
      (resolvedSenderPhone ? `+${resolvedSenderPhone}` : 'Member');

    // Enforce global contactPolicies mute_ai (and exclusion commands) inside Group AI Clone too
    const groupSenderPolicy = findMatchingContactPolicy({
      jids: [resolvedSenderPnJid, senderJid, senderAlt, resolvedSenderLid],
      phone: resolvedSenderPhone,
      names: [senderName],
    });
    if (groupSenderPolicy?.mode === 'mute_ai') {
      pushLog(
        'autoreply',
        `${extractDigits(remoteJid)} · ${senderName}`,
        'Contact Policy (Off/Mute): skipped Group AI reaction & reply [0 Tokens].',
        'blocked'
      );
      return;
    }

    if (harnessSuite.isSafeModeEnabled()) {
      pushLog('system', `${extractDigits(remoteJid)} · ${senderName}`, 'Safe-Mode (#096) ON: skipped Group AI reply.', 'info');
      return;
    }

    const isDirectlyAddressed = isDirectlyAddressedInGroup(msg, sock, text, botConfig.ownerName);

    enqueuePrivateReply(remoteJid, async () => {
      const liveGroupMission = chatMissionEngine.findActiveMissionForChat({
        jids: [remoteJid],
        scope: 'group_funnel',
      });
      if ((!isGroupAiEnabledForGroup(remoteJid) && !liveGroupMission) || currentSocket !== sock) {
        return;
      }

      let mediaInsight: MediaInsight | null = null;
      let groupVoiceTranscript: string | null = null;
      if (hasNonTextMedia && botConfig.mediaIntelligenceEnabled) {
        mediaInsight = await readMediaMessageZeroToken(msg, sock);
        // Ignore reactions in groups unless the user specifically reacted to our own/owner message
        if (mediaInsight.kind === 'reaction' && !mediaInsight.reactionTargetFromMe) {
          return;
        }
        // Ignore empty/removed reactions (text === '')
        if (mediaInsight.kind === 'reaction' && !mediaInsight.reactionEmojiReceived) {
          return;
        }
        if (unwrappedMsg?.audioMessage) {
          groupVoiceTranscript = await tryTranscribeVoiceNoteWithGroq(msg, sock);
          if (groupVoiceTranscript && mediaInsight.isMedia) {
            mediaInsight = {
              ...mediaInsight,
              caption: groupVoiceTranscript,
              compactContextLine: `[গ্রুপ ভয়েস নোট]: "${groupVoiceTranscript}"`,
            };
          }
        }
      }

      const effectiveIncomingText = groupVoiceTranscript
        ? `[গ্রুপ ভয়েস নোট]: "${groupVoiceTranscript}"`
        : mediaInsight?.isMedia
          ? mediaInsight.compactContextLine
          : text;
      if (!effectiveIncomingText) return;

      const metadata = await getCachedGroupMetadata(sock, remoteJid).catch(() => null);
      const groupName = metadata?.subject || extractDigits(remoteJid) || 'Group Chat';

      const pausedUntil = ownerTakeoverUntil.get(remoteJid) || 0;
      if (Date.now() < pausedUntil) {
        const remainingSec = Math.max(1, Math.ceil((pausedUntil - Date.now()) / 1000));
        pushThrottledGroupDiag(
          `grp_takeover:${remoteJid}`,
          45_000,
          groupName,
          `Group AI paused for ${remainingSec}s after owner typed manually (send .resume or click Resume in Dashboard).`,
          'info'
        );
        if (mediaInsight?.isMedia) {
          tokenTelemetry.recordZeroTokenMediaRead({
            kind: mediaInsight.kind,
            isStory: false,
            repliedWithZeroTokens: false,
          });
        }
        await runGroupCloneTurn({
          groupJid: remoteJid,
          groupName,
          senderName,
          senderJid: resolvedSenderPnJid || senderJid,
          senderAlt: resolvedSenderPnJid || senderAlt,
          incomingText: effectiveIncomingText,
          isDirectlyAddressed,
          canTextReply: false,
          observeOnly: true,
        });
        return;
      }

      if (!botConfig.aiAssistantEnabled && botConfig.botStaticFallbackEnabled === false) {
        pushThrottledGroupDiag(
          `grp_ai_off:${remoteJid}`,
          120_000,
          groupName,
          'Group AI skipped sending: AI Assistant Engine is OFF and Offline Bot Reply is OFF.',
          'blocked'
        );
      }

      const daily = getDailyReplyStats();
      if (daily.count >= daily.limit) {
        if (mediaInsight?.isMedia) {
          tokenTelemetry.recordZeroTokenMediaRead({
            kind: mediaInsight.kind,
            isStory: false,
            repliedWithZeroTokens: false,
          });
        }
        await runGroupCloneTurn({
          groupJid: remoteJid,
          groupName,
          senderName,
          senderJid: resolvedSenderPnJid || senderJid,
          senderAlt: resolvedSenderPnJid || senderAlt,
          incomingText: effectiveIncomingText,
          isDirectlyAddressed,
          canTextReply: false,
          observeOnly: true,
        });
        return;
      }

      // Separate cooldown buckets so targeted member missions & active group missions NEVER starve
      const { matchedTarget } = findMatchingGroupTarget(
        botConfig.groupDirectives?.[remoteJid],
        resolvedSenderPnJid || senderJid,
        resolvedSenderPnJid || senderAlt,
        senderName
      );
      const grpMissionEval = liveGroupMission
        ? chatMissionEngine.recordTargetTurnAndEvaluate(liveGroupMission.id, {
            senderJid: resolvedSenderPnJid || senderJid,
            senderPhone: resolvedSenderPhone,
            senderName,
            messageText: effectiveIncomingText,
          })
        : null;
      const groupMissionDirective = liveGroupMission
        ? chatMissionEngine.buildMissionSystemDirective(liveGroupMission, {
            isOpeningKnock: false,
            isWarmGroupMember: grpMissionEval?.responderState,
            channelSummaryHint: realtimeHub.getChannels(5)[0]?.name || '',
          })
        : undefined;
      const cooldownBucketKey = matchedTarget
        ? `grp_tgt:${remoteJid}:${matchedTarget.id}`
        : liveGroupMission
          ? `grp_msn:${remoteJid}:${extractDigits(resolvedSenderPhone || senderJid) || 'any'}`
          : remoteJid;
      const grpPacing = computeSmartConversationPacing({
        isGroup: true,
        incomingText: effectiveIncomingText,
        isDirectlyAddressed: isDirectlyAddressed || Boolean(liveGroupMission),
        isLongEngage: Boolean(matchedTarget || liveGroupMission),
        recentBotRepliesInWindow: adaptiveEngine.getRecentRepliesInWindowCount(remoteJid),
      });
      const storedDynamicGrpCooldown = autoChatDynamicCooldownMs.get(cooldownBucketKey)?.ms;
      const baseAutoGrpCooldown = storedDynamicGrpCooldown ?? grpPacing.recommendedCooldownMs;
      const cooldownWindowMs =
        matchedTarget || liveGroupMission
          ? Math.min(botConfig.groupCooldownMs ?? 6000, 2200)
          : botConfig.groupCooldownAuto
            ? isDirectlyAddressed
              ? Math.min(baseAutoGrpCooldown, 3500)
              : baseAutoGrpCooldown
            : (botConfig.groupCooldownMs ?? 6000);
      const lastGroupSent = autoReplyCooldowns.get(cooldownBucketKey) || 0;
      const canTextReply = Date.now() - lastGroupSent >= cooldownWindowMs;

      // Zero-Token Media Path for pure Stickers/Photos/Videos/Reactions in Group
      // (Skipped when real Groq Whisper voice transcript was extracted!)
      if (
        !groupVoiceTranscript &&
        mediaInsight?.isMedia &&
        !matchedTarget &&
        shouldUsePureZeroTokenMediaReply(mediaInsight, isDirectlyAddressed)
      ) {
        const mode = botConfig.groupAiMode || 'smart_blend';
        const allowReply =
          botConfig.botStaticFallbackEnabled !== false &&
          (mode !== 'mention_only' || isDirectlyAddressed) &&
          canTextReply &&
          mediaInsight.kind !== 'reaction';
        const reactionEmoji =
          botConfig.groupReactionEnabled !== false && mediaInsight.kind !== 'reaction'
            ? mediaInsight.recommendedReaction
            : '';

        let actualGroupReact = '';
        if (reactionEmoji) {
          const ok = await sendSafeReaction(sock, remoteJid, msg.key, reactionEmoji);
          actualGroupReact = ok ? reactionEmoji : '';
        }

        let replyText = '';
        if (allowReply) {
          const generated = generateZeroTokenMediaReply({
            insight: mediaInsight,
            context: 'group',
            senderName,
            tone: botConfig.assistantTone,
            ownerName: botConfig.ownerName,
            previousReplies: getPreviousAssistantRepliesForChat(remoteJid),
          });
          replyText = generated.replyText;
        }

        await recordZeroTokenMediaExchange({
          chatJid: remoteJid,
          displayName: groupName,
          isGroup: true,
          senderNameInGroup: senderName,
          incomingSummary: mediaInsight.compactContextLine,
          replyText: replyText || undefined,
        });

        tokenTelemetry.recordZeroTokenMediaRead({
          kind: mediaInsight.kind,
          isStory: false,
          repliedWithZeroTokens: Boolean(replyText),
        });

        realtimeHub.recordRealtimeEvent({
          dedupeKey: `grp|${remoteJid}|${msg.key.id || Date.now()}`,
          sourceType: 'group',
          chatJid: remoteJid,
          sourceTitle: groupName,
          senderName,
          mediaKind: mediaInsight.kind,
          contentText: mediaInsight.caption || mediaInsight.compactContextLine,
          aiSummary: replyText || mediaInsight.banglaSceneLabel,
          eventAtMs: Date.now(),
        });
        realtimeHub.recordMediaVaultItem({
          sourceType: 'group',
          chatJid: remoteJid,
          senderName: `${groupName} · ${senderName}`,
          mediaKind: mediaInsight.kind,
          summary: mediaInsight.banglaSceneLabel,
          captionOrTranscript: mediaInsight.caption || mediaInsight.compactContextLine,
          mimeType: '',
          durationSec: 0,
        });

        recordMediaStoryFeedItem({
          source: 'group',
          senderName: `${groupName} · ${senderName}`,
          senderJid: remoteJid,
          kind: mediaInsight.kind,
          sentiment: mediaInsight.sentiment,
          banglaSceneLabel: mediaInsight.banglaSceneLabel,
          compactContextLine: mediaInsight.compactContextLine,
          reactionSent: actualGroupReact,
          replySent: replyText,
          replyMode: replyText ? 'zero_token' : 'read_only',
        });

        if (replyText) {
          if (botConfig.humanTypingEnabled) {
            void sock.sendPresenceUpdate('composing', remoteJid).catch(() => {});
          }
          try {
            const stillOk = await waitReplyDelayIfConfigured(sock, remoteJid, botConfig.replyDelayMs || 0);
            if (!stillOk) return;
            if (cooldownWindowMs > 0) {
              autoReplyCooldowns.set(cooldownBucketKey, Date.now());
            }
            if (botConfig.groupCooldownAuto) {
              autoChatDynamicCooldownMs.set(cooldownBucketKey, {
                ms: grpPacing.recommendedCooldownMs,
                updatedAt: Date.now(),
              });
            }
            adaptiveEngine.recordReplyPaceTimestamp(remoteJid);
            await sendTrackedMessage(
              sock,
              remoteJid,
              { text: replyText },
              { quoted: msg }
            );
            dailyReplyCount += 1;
            pushLog(
              'autoreply',
              `${groupName} · ${senderName}`,
              `0-Token Media (${mediaInsight.banglaSceneLabel}${reactionEmoji ? ` · ${reactionEmoji}` : ''}) -> Text SMS`,
              'success'
            );
          } finally {
            if (botConfig.humanTypingEnabled) {
              void sock.sendPresenceUpdate('paused', remoteJid).catch(() => {});
            }
          }
        } else if (reactionEmoji) {
          pushLog(
            'autoreply',
            `${groupName} · ${senderName}`,
            `0-Token Media React ${reactionEmoji} (${mediaInsight.banglaSceneLabel})`,
            'info'
          );
        }
        return;
      }

      if (mediaInsight?.isMedia) {
        tokenTelemetry.recordZeroTokenMediaRead({
          kind: mediaInsight.kind,
          isStory: false,
          repliedWithZeroTokens: false,
        });
      }

      const startedAt = Date.now();
      const decision = await runGroupCloneTurn({
        groupJid: remoteJid,
        groupName,
        senderName,
        senderJid: resolvedSenderPnJid || senderJid,
        senderAlt: resolvedSenderPnJid || senderAlt,
        incomingText: effectiveIncomingText,
        isDirectlyAddressed: isDirectlyAddressed || Boolean(liveGroupMission),
        canTextReply,
        conversationDepthGuidance: grpPacing.promptGuidance,
        missionDirective: groupMissionDirective,
      });

      if (Date.now() < (ownerTakeoverUntil.get(remoteJid) || 0)) {
        pushThrottledGroupDiag(
          `grp_takeover_mid:${remoteJid}`,
          45_000,
          groupName,
          'Group AI reply cancelled because owner started typing in this group.',
          'info'
        );
        return;
      }

      if (mediaInsight?.isMedia) {
        recordMediaStoryFeedItem({
          source: 'group',
          senderName: `${groupName} · ${senderName}`,
          senderJid: remoteJid,
          kind: mediaInsight.kind,
          sentiment: mediaInsight.sentiment,
          banglaSceneLabel: mediaInsight.banglaSceneLabel,
          compactContextLine: mediaInsight.compactContextLine,
          reactionSent: decision.reactionEmoji || mediaInsight.recommendedReaction,
          replySent: decision.replyText || '',
          replyMode: decision.providerUsed === 'offline_emotion' ? 'zero_token' : 'hybrid_text_ai',
        });
      }

      realtimeHub.recordRealtimeEvent({
        dedupeKey: `grp|${remoteJid}|${msg.key.id || Date.now()}`,
        sourceType: 'group',
        chatJid: remoteJid,
        sourceTitle: groupName,
        senderName,
        mediaKind: mediaInsight?.kind || 'text',
        contentText: effectiveIncomingText,
        aiSummary: decision.replyText || decision.reason || '',
        eventAtMs: Date.now(),
      });
      if (mediaInsight?.isMedia) {
        realtimeHub.recordMediaVaultItem({
          sourceType: 'group',
          chatJid: remoteJid,
          senderName: `${groupName} · ${senderName}`,
          mediaKind: mediaInsight.kind,
          summary: mediaInsight.banglaSceneLabel,
          captionOrTranscript: mediaInsight.caption || mediaInsight.compactContextLine,
          mimeType: '',
          durationSec: 0,
        });
      }

      // Send WhatsApp Emoji Reaction if selected
      if (
        (decision.action === 'react' || decision.action === 'reply_and_react') &&
        botConfig.groupReactionEnabled &&
        decision.reactionEmoji &&
        mediaInsight?.kind !== 'reaction'
      ) {
        await sendSafeReaction(sock, remoteJid, msg.key, decision.reactionEmoji);
      }

      // Send Group Clone Reply if selected (always text-only SMS; respect botStaticFallbackEnabled when offline)
      const allowGroupSend =
        decision.providerUsed !== 'offline_emotion' || botConfig.botStaticFallbackEnabled !== false;
      if ((decision.action === 'reply' || decision.action === 'reply_and_react') && decision.replyText && allowGroupSend) {
        if (botConfig.humanTypingEnabled) {
          void sock.sendPresenceUpdate('composing', remoteJid).catch(() => {});
        }
        try {
          const adaptiveGrpDelay = computeAdaptiveReplyDelayMs({
            incomingText: effectiveIncomingText,
            replyText: decision.replyText,
            elapsedGenerationMs: Date.now() - startedAt,
            manualReplyDelayMs: botConfig.replyDelayMs || 0,
            autoPacingEnabled: botConfig.humanAutoPacingEnabled !== false,
            autoCooldownActive: botConfig.groupCooldownAuto === true,
            recommendedAutoDelayMs: grpPacing.recommendedReplyDelayMs,
          });
          const stillOk = await waitReplyDelayIfConfigured(sock, remoteJid, adaptiveGrpDelay);
          if (!stillOk) return;
          if (cooldownWindowMs > 0 || botConfig.groupCooldownAuto) {
            autoReplyCooldowns.set(cooldownBucketKey, Date.now());
          }
          if (botConfig.groupCooldownAuto) {
            autoChatDynamicCooldownMs.set(cooldownBucketKey, {
              ms: grpPacing.recommendedCooldownMs,
              updatedAt: Date.now(),
            });
          }
          adaptiveEngine.recordReplyPaceTimestamp(remoteJid);
          const quoteOrMention = decision.shouldQuote && mediaInsight?.kind !== 'reaction' ? msg : undefined;
          const burstRes = await sendMicroBurstMessage(sock, remoteJid, decision.replyText, {
            quoted: quoteOrMention,
            mentions: decision.mentionTarget && senderJid ? [senderJid] : undefined,
            bypassHarnessApproval: Boolean(liveGroupMission),
            microBurst: liveGroupMission?.microBurstEnabled ?? botConfig.microBurstReplyEnabled !== false,
            maxBubbles: 3,
          });
          dailyReplyCount += Math.max(1, burstRes.sentCount);
          if (liveGroupMission) {
            chatMissionEngine.recordBotMissionReply(liveGroupMission.id, decision.replyText);
          }

          // Group Warm-Lead Funnel -> DM Invite to Owner's Channel / Goal
          if (
            liveGroupMission &&
            grpMissionEval?.newlyWarmLead &&
            liveGroupMission.autoDmWarmResponders &&
            resolvedSenderPhone
          ) {
            const leadDmJid = `${resolvedSenderPhone}@s.whatsapp.net`;
            const channelHint =
              liveGroupMission.channelUrl || realtimeHub.getChannels(5)[0]?.name || 'আমাদের চ্যানেল';
            const dmInviteGoal = `In "${groupName}", ${senderName} reacted very warmly ("${effectiveIncomingText.slice(0, 80)}"). Send a 1st-person friendly English+Banglish DM greeting referencing the group chat and inviting them casually to check out ${channelHint}. Goal: ${liveGroupMission.goal}`;
            const leadOpener = await generateDirectCommandText({
              keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
              groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
              openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
              huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
              settings: botConfig,
              actionType: 'dm_knock',
              targetName: senderName,
              instruction: dmInviteGoal,
              useAiCraft: true,
              missionDirective: groupMissionDirective,
              isFirstKnockEnglishBanglish: true,
            });
            if (botConfig.agentRequireApproval) {
              chatMissionEngine.markGroupResponderDmStatus(liveGroupMission.id, resolvedSenderPhone, 'pending_approval');
              const apr = harnessSuite.enqueueApproval(
                leadDmJid,
                `${senderName} (Warm Lead · ${groupName})`,
                leadOpener.messageText,
                `Group Funnel (${liveGroupMission.id}): Warm responder (${grpMissionEval.responderState?.warmthScore}/100) ready for channel invite DM`,
                {
                  toolName: 'send_whatsapp_message',
                  args: { targetPhonesOrNames: [leadDmJid], messageText: leadOpener.messageText },
                }
              );
              void dispatchWhatsAppApprovalCard(apr);
            } else {
              const dmRes = await sendMicroBurstMessage(sock, leadDmJid, leadOpener.messageText, {
                bypassHarnessApproval: true,
                microBurst: liveGroupMission.microBurstEnabled,
                maxBubbles: 3,
              });
              chatMissionEngine.markGroupResponderDmStatus(
                liveGroupMission.id,
                resolvedSenderPhone,
                dmRes.sentCount > 0 ? 'sent' : 'none'
              );
              if (dmRes.sentCount > 0) {
                dailyReplyCount += dmRes.sentCount;
                await recordZeroTokenMediaExchange({
                  chatJid: leadDmJid,
                  displayName: senderName,
                  isGroup: false,
                  incomingSummary: `[Group Funnel Warm Lead from ${groupName}]: ${effectiveIncomingText.slice(0, 80)}`,
                  replyText: leadOpener.messageText,
                });
              }
            }
          }

          const elapsedMs = Date.now() - startedAt;
          pushLog(
            'autoreply',
            `${groupName} · ${senderName}${decision.matchedTargetName ? ` [Target: ${decision.matchedTargetName}]` : ''}`,
            `Group Clone (${decision.action}${decision.reactionEmoji ? ` ${decision.reactionEmoji}` : ''} · ${decision.providerUsed || 'gemini'} · ${elapsedMs}ms${burstRes.sentCount > 1 ? ` · ${burstRes.sentCount} bubbles` : ''})`,
            'success'
          );
        } finally {
          if (botConfig.humanTypingEnabled) {
            void sock.sendPresenceUpdate('paused', remoteJid).catch(() => {});
          }
        }
      } else if ((decision.action === 'reply' || decision.action === 'reply_and_react') && !allowGroupSend) {
        pushLog(
          'autoreply',
          `${groupName} · ${senderName}`,
          `Group Reply Suppressed (AI providers timed out/unavailable & Offline Bot Reply is OFF — check AI keys/test in Overview or turn ON Static Bot Reply)`,
          'blocked'
        );
      } else if (decision.action === 'react' && decision.reactionEmoji) {
        pushLog(
          'autoreply',
          `${groupName} · ${senderName}`,
          `Group Reaction ${decision.reactionEmoji} (${decision.reason})`,
          'info'
        );
      } else {
        pushLog(
          'autoreply',
          `${groupName} · ${senderName}`,
          `Group Observed Silently (${decision.reason})`,
          'info'
        );
      }
    });
    return;
  }

  // 3B. Automated Private Inbox Assistant & Active Conversational Knock Missions (Private DMs Only)
  const isPrivateChat =
    !isGroup &&
    !remoteJid.endsWith('@g.us') &&
    (remoteJid.endsWith('@s.whatsapp.net') || remoteJid.endsWith('@lid'));
  if (isPrivateChat && !msg.key.fromMe) {
    if (!text && (!hasNonTextMedia || !botConfig.mediaIntelligenceEnabled)) return;

    const dmAlt = ((msg.key as { remoteJidAlt?: string }).remoteJidAlt || '').split(':')[0];
    const dmLid = isLidJid(remoteJid) ? remoteJid.split(':')[0] : isLidJid(dmAlt) ? dmAlt : '';
    let dmPhoneDigits =
      extractPhoneDigitsOnly(isPhoneJid(remoteJid) ? remoteJid : isPhoneJid(dmAlt) ? dmAlt : '') ||
      (dmLid ? await resolveLidToPnDigits(sock, dmLid) : '');
    const canonicalDmJid = dmPhoneDigits ? `${dmPhoneDigits}@s.whatsapp.net` : remoteJid.split(':')[0];
    const entryInboundSeq = bumpInboundSeq([canonicalDmJid, remoteJid]);

    const activeDmMission = chatMissionEngine.findActiveMissionForChat({
      jids: [canonicalDmJid, remoteJid, dmAlt, dmLid],
      phone: dmPhoneDigits || extractPhoneDigitsOnly(remoteJid),
      scope: 'dm',
    });
    if (!botConfig.autoreply && !activeDmMission) return;

    const botDigits = extractDigits(sock.user?.id);
    const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
    const senderDigits = extractDigits(remoteJid);
    if (
      (botDigits && (senderDigits === botDigits || dmPhoneDigits === botDigits)) ||
      (botLidDigits && (senderDigits === botLidDigits || extractDigits(dmLid) === botLidDigits))
    ) {
      return;
    }

    // Record unified Name + Phone + LID into real-time directory + Adaptive Algorithm
    const upsertedDm = upsertContactRecord({
      id: canonicalDmJid,
      lid: dmLid || undefined,
      phoneNumber: dmPhoneDigits || undefined,
      notify: msg.pushName || undefined,
    });
    if (!dmPhoneDigits && upsertedDm?.phone) {
      dmPhoneDigits = upsertedDm.phone;
    }
    const existingDmContact = findContactForIdentity({
      jid: canonicalDmJid,
      lid: dmLid || undefined,
      phone: dmPhoneDigits || undefined,
    });
    const contactName =
      (msg.pushName && !isDefaultNumericLabel(msg.pushName) ? msg.pushName.trim() : '') ||
      (existingDmContact?.name && !isDefaultNumericLabel(existingDmContact.name) ? existingDmContact.name : '') ||
      (dmPhoneDigits ? `+${dmPhoneDigits}` : senderDigits || 'Contact');

    const pausedUntil = Math.max(
      ownerTakeoverUntil.get(canonicalDmJid) || 0,
      ownerTakeoverUntil.get(remoteJid) || 0
    );
    if (Date.now() < pausedUntil) {
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, text, false);
      return;
    }

    const dmContactPolicy = findMatchingContactPolicy({
      jids: [canonicalDmJid, remoteJid, dmAlt, dmLid],
      phone: dmPhoneDigits || extractPhoneDigitsOnly(remoteJid),
      names: [contactName, msg.pushName],
    });

    if (dmContactPolicy?.mode === 'mute_ai') {
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, text, false);
      pushLog('autoreply', contactName, 'Contact Policy (Mute): skipped auto-reply [0 Tokens].', 'blocked');
      return;
    }

    if (harnessSuite.isSafeModeEnabled() || inboundAudit?.safeModeActive) {
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, text, false);
      pushLog('system', contactName, 'Safe-Mode (#096) ON: message logged passively, auto-reply paused.', 'info');
      return;
    }

    if (inboundAudit?.quietHoursActive && inboundAudit.quietHoursReplyText) {
      const qLast = autoReplyCooldowns.get(canonicalDmJid) || 0;
      if (Date.now() - qLast > 6 * 60 * 60 * 1000) {
        autoReplyCooldowns.set(canonicalDmJid, Date.now());
        await sendTrackedMessage(sock, remoteJid, { text: inboundAudit.quietHoursReplyText }, { quoted: msg });
      }
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, text, false);
      return;
    }

    if (inboundAudit?.mediaSafetyBlocked || inboundAudit?.promptInjectionDetected) {
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, inboundAudit.normalizedText || text, false);
      pushLog('system', contactName, 'Security Guard (#022/#066): blocked unsafe/injection prompt from AI.', 'blocked');
      return;
    }

    const preDmPacing = computeSmartConversationPacing({
      isGroup: false,
      incomingText: text || '[media]',
      isDirectlyAddressed: true,
      isLongEngage: dmContactPolicy?.mode === 'long_engage',
      recentBotRepliesInWindow: adaptiveEngine.getRecentRepliesInWindowCount(canonicalDmJid),
    });
    const storedDynamicDmCooldown = autoChatDynamicCooldownMs.get(canonicalDmJid)?.ms;
    const baseAutoDmCooldown = storedDynamicDmCooldown ?? preDmPacing.recommendedCooldownMs;
    const effectiveCooldown = activeDmMission
      ? Math.min(botConfig.dmCooldownAuto ? baseAutoDmCooldown : botConfig.cooldownMs, 1500)
      : dmContactPolicy?.mode === 'long_engage'
        ? Math.min(botConfig.dmCooldownAuto ? baseAutoDmCooldown : botConfig.cooldownMs, 2000)
        : botConfig.dmCooldownAuto
          ? preDmPacing.mode === 'short_snappy'
            ? Math.min(baseAutoDmCooldown, 3000)
            : baseAutoDmCooldown
          : botConfig.cooldownMs;
    const lastSent = autoReplyCooldowns.get(canonicalDmJid) || 0;
    if (Date.now() - lastSent < effectiveCooldown) {
      if (text) recordPassiveIncomingTurn(canonicalDmJid, contactName, text, false);
      return;
    }

    const executeDmWorker = async (
      activeMsg: WAMessage,
      activeText: string,
      activeContactName: string,
      burstCount = 1
    ) => {
      const workerInboundSeq = Math.max(
        entryInboundSeq,
        latestInboundSeqByJid.get(canonicalDmJid) || 0,
        latestInboundSeqByJid.get(remoteJid.split(':')[0]) || 0
      );
      const currentMission = chatMissionEngine.findActiveMissionForChat({
        jids: [canonicalDmJid, remoteJid, dmAlt, dmLid],
        phone: dmPhoneDigits || extractPhoneDigitsOnly(remoteJid),
        scope: 'dm',
      });
      if ((!botConfig.autoreply && !currentMission) || currentSocket !== sock) return;
      const inFlightKey = `dm:${canonicalDmJid}`;
      const inFlightTtlMs = Math.max(
        45_000,
        Math.max(0, Number(botConfig.microBurstSpreadSec ?? 55)) * 1000 + 25_000
      );
      if (!adaptiveEngine.acquireInFlightLock(inFlightKey, inFlightTtlMs)) return;
      try {

      let mediaInsight: MediaInsight | null = null;
      let dmVoiceTranscript: string | null = null;
      let dmVisionSummary: string | null = null;
      const msgHasMedia = activeMsg === msg && hasNonTextMedia;
      if (msgHasMedia && botConfig.mediaIntelligenceEnabled) {
        mediaInsight = await readMediaMessageZeroToken(activeMsg, sock);
        if (mediaInsight.kind === 'reaction' && (!mediaInsight.reactionTargetFromMe || !mediaInsight.reactionEmojiReceived)) {
          return;
        }
        if (unwrappedMsg?.audioMessage) {
          dmVoiceTranscript = await tryTranscribeVoiceNoteWithGroq(activeMsg, sock);
          if (dmVoiceTranscript && mediaInsight.isMedia) {
            mediaInsight = {
              ...mediaInsight,
              caption: dmVoiceTranscript,
              compactContextLine: `[ভয়েস নোট ট্রান্সক্রিপ্ট]: "${dmVoiceTranscript}"`,
            };
          }
        } else if (
          unwrappedMsg?.imageMessage &&
          shouldTriggerConditionalVision({
            isSelfChat: false,
            caption: activeText || mediaInsight.caption,
            mediaKind: mediaInsight.kind,
            enabled: botConfig.conditionalVisionEnabled !== false,
          })
        ) {
          dmVisionSummary = await tryAnalyzeImageWithConditionalVision(
            activeMsg,
            sock,
            false,
            activeText || mediaInsight.caption || ''
          );
          if (dmVisionSummary && mediaInsight.isMedia) {
            mediaInsight = {
              ...mediaInsight,
              compactContextLine: `[ইমেজ/স্ক্রিনশট ভিশন OCR]: ${dmVisionSummary}`,
            };
          }
        }
      }

      const effectiveIncomingText = dmVoiceTranscript
        ? `[ভয়েস নোট ট্রান্সক্রিপ্ট]: "${dmVoiceTranscript}"`
        : dmVisionSummary
          ? `${activeText ? `${activeText}\n` : ''}[ইমেজ/স্ক্রিনশট ভিশন OCR]: ${dmVisionSummary}`
          : mediaInsight?.isMedia
            ? mediaInsight.compactContextLine
            : activeText;
      if (!effectiveIncomingText) return;

      const dmPacing = computeSmartConversationPacing({
        isGroup: false,
        incomingText: effectiveIncomingText,
        isDirectlyAddressed: true,
        isLongEngage: dmContactPolicy?.mode === 'long_engage',
        recentBotRepliesInWindow: adaptiveEngine.getRecentRepliesInWindowCount(canonicalDmJid),
      });

      const latestPausedUntil = Math.max(
        ownerTakeoverUntil.get(canonicalDmJid) || 0,
        ownerTakeoverUntil.get(remoteJid) || 0
      );
      if (Date.now() < latestPausedUntil) {
        recordPassiveIncomingTurn(canonicalDmJid, activeContactName, effectiveIncomingText, false);
        return;
      }

      const daily = getDailyReplyStats();
      if (daily.count >= daily.limit) {
        recordPassiveIncomingTurn(canonicalDmJid, activeContactName, effectiveIncomingText, false);
        pushLog(
          'autoreply',
          activeContactName,
          `Daily safety cap (${daily.limit} replies/day) reached; auto-reply skipped (saved passively).`,
          'blocked'
        );
        return;
      }

      if (botConfig.cooldownMs > 0 || botConfig.dmCooldownAuto) {
        autoReplyCooldowns.set(canonicalDmJid, Date.now());
      }

      // Humanized delayed blue-tick (1.5s–6.0s Gaussian) + live typing presence
      if (botConfig.humanTypingEnabled) {
        scheduleHumanReadReceipt(sock, activeMsg.key, effectiveIncomingText.length);
        void sock.sendPresenceUpdate('composing', remoteJid).catch(() => {});
      }

      try {
        // Pure Zero-Token DM Media Path (skipped when Whisper transcript or Conditional Vision OCR was extracted!)
        if (!dmVoiceTranscript && !dmVisionSummary && mediaInsight?.isMedia && shouldUsePureZeroTokenMediaReply(mediaInsight, false)) {
          const mediaStartAt = Date.now();
          const generated = generateZeroTokenMediaReply({
            insight: mediaInsight,
            context: 'dm',
            senderName: activeContactName,
            tone: botConfig.assistantTone,
            ownerName: botConfig.ownerName,
            previousReplies: getPreviousAssistantRepliesForChat(canonicalDmJid),
          });
          const reactionEmoji =
            botConfig.dmReactionEnabled !== false && mediaInsight.kind !== 'reaction' && generated.reactionEmoji
              ? generated.reactionEmoji
              : '';
          let actualReact = '';
          if (reactionEmoji) {
            const ok = await sendSafeReaction(sock, remoteJid, activeMsg.key, reactionEmoji);
            actualReact = ok ? reactionEmoji : '';
          }
          if (botConfig.botStaticFallbackEnabled === false) {
            await recordZeroTokenMediaExchange({
              chatJid: canonicalDmJid,
              displayName: activeContactName,
              isGroup: false,
              incomingSummary: mediaInsight.compactContextLine,
            });
            tokenTelemetry.recordZeroTokenMediaRead({
              kind: mediaInsight.kind,
              isStory: false,
              repliedWithZeroTokens: false,
            });
            pushLog('autoreply', activeContactName, `0-Token Media read only (Static Bot Reply OFF)${actualReact ? ` · React ${actualReact}` : ''}`, 'info');
            return;
          }
          const adaptiveMediaDelay = computeAdaptiveReplyDelayMs({
            incomingText: effectiveIncomingText,
            replyText: generated.replyText,
            elapsedGenerationMs: Date.now() - mediaStartAt,
            manualReplyDelayMs: botConfig.replyDelayMs || 0,
            autoPacingEnabled: botConfig.humanAutoPacingEnabled !== false,
            autoCooldownActive: botConfig.dmCooldownAuto === true,
            recommendedAutoDelayMs: dmPacing.recommendedReplyDelayMs,
          });
          const stillOk = await waitReplyDelayIfConfigured(sock, remoteJid, adaptiveMediaDelay);
          if (!stillOk) return;
          await sendTrackedMessage(
            sock,
            remoteJid,
            { text: generated.replyText },
            mediaInsight.kind !== 'reaction' ? { quoted: activeMsg } : undefined
          );
          if (botConfig.dmCooldownAuto) {
            autoChatDynamicCooldownMs.set(canonicalDmJid, {
              ms: dmPacing.recommendedCooldownMs,
              updatedAt: Date.now(),
            });
          }
          adaptiveEngine.recordReplyPaceTimestamp(canonicalDmJid);
          dailyReplyCount += 1;

          await recordZeroTokenMediaExchange({
            chatJid: canonicalDmJid,
            displayName: activeContactName,
            isGroup: false,
            incomingSummary: mediaInsight.compactContextLine,
            replyText: generated.replyText,
          });

          tokenTelemetry.recordZeroTokenMediaRead({
            kind: mediaInsight.kind,
            isStory: false,
            repliedWithZeroTokens: true,
          });

          realtimeHub.recordRealtimeEvent({
            dedupeKey: `dm|${canonicalDmJid}|${activeMsg.key.id || Date.now()}`,
            sourceType: 'dm',
            chatJid: canonicalDmJid,
            sourceTitle: activeContactName,
            senderName: activeContactName,
            mediaKind: mediaInsight.kind,
            contentText: mediaInsight.caption || mediaInsight.compactContextLine,
            aiSummary: generated.replyText,
            eventAtMs: Date.now(),
          });
          realtimeHub.recordMediaVaultItem({
            sourceType: 'dm',
            chatJid: canonicalDmJid,
            senderName: activeContactName,
            mediaKind: mediaInsight.kind,
            summary: mediaInsight.banglaSceneLabel,
            captionOrTranscript: mediaInsight.caption || mediaInsight.compactContextLine,
            mimeType: '',
            durationSec: 0,
          });

          recordMediaStoryFeedItem({
            source: 'dm',
            senderName: activeContactName,
            senderJid: canonicalDmJid,
            kind: mediaInsight.kind,
            sentiment: mediaInsight.sentiment,
            banglaSceneLabel: mediaInsight.banglaSceneLabel,
            compactContextLine: mediaInsight.compactContextLine,
            reactionSent: actualReact,
            replySent: generated.replyText,
            replyMode: 'zero_token',
          });

          pushLog(
            'autoreply',
            activeContactName,
            `0-Token Media DM (${mediaInsight.banglaSceneLabel}) -> Text SMS`,
            'success'
          );
          return;
        }

        if (mediaInsight?.isMedia) {
          tokenTelemetry.recordZeroTokenMediaRead({
            kind: mediaInsight.kind,
            isStory: false,
            repliedWithZeroTokens: false,
          });
        }

        // Zero-Token Polite Hold/Wait Policy Path
        if (dmContactPolicy?.mode === 'hold_wait') {
          const holdReply = generateZeroTokenHoldReply({
            contactName: activeContactName,
            note: dmContactPolicy.note,
            previousAssistantReplies: getPreviousAssistantRepliesForChat(canonicalDmJid),
            ownerName: botConfig.ownerName,
          });
          await sendTrackedMessage(sock, remoteJid, { text: holdReply }, { quoted: activeMsg });
          dailyReplyCount += 1;
          await recordZeroTokenMediaExchange({
            chatJid: canonicalDmJid,
            displayName: activeContactName,
            isGroup: false,
            incomingSummary: effectiveIncomingText,
            replyText: holdReply,
          });
          pushLog('autoreply', activeContactName, 'Contact Policy (Hold/Wait): 0-Token polite hold sent.', 'info');
          return;
        }

        let dmMissionDirective: string | undefined;
        let isMissionFirstPerson = false;
        if (currentMission) {
          const evalRes = chatMissionEngine.recordTargetTurnAndEvaluate(currentMission.id, {
            senderJid: canonicalDmJid,
            senderPhone: dmPhoneDigits,
            senderName: activeContactName,
            messageText: effectiveIncomingText,
          });
          if (evalRes.shouldStop) {
            const selfJid = getOwnerSelfChatJid(sock);
            if (selfJid) {
              const noteTxt = `🛑 *মিশন স্বয়ংক্রিয়ভাবে থামানো হয়েছে (${currentMission.id})*\n• প্রাপক: *${activeContactName}*\n• কারণ: প্রাপক কথা বন্ধ করতে বলেছেন ("${effectiveIncomingText.slice(0, 80)}")।`;
              recentSelfBotTextCache.set(`${selfJid}|${noteTxt.slice(0, 80)}`, Date.now() + 20_000);
              void sendTrackedMessage(sock, selfJid, { text: noteTxt }, { bypassHarnessApproval: true }).catch(() => {});
            }
            recordPassiveIncomingTurn(canonicalDmJid, activeContactName, effectiveIncomingText, false);
            return;
          }
          if (evalRes.goalCompleted) {
            const selfJid = getOwnerSelfChatJid(sock);
            if (selfJid) {
              const noteTxt = `🎉 *মিশনের লক্ষ্য অর্জিত হয়েছে! (${currentMission.id})*\n• প্রাপক: *${activeContactName}*\n• ধরন: ${currentMission.archetype}\n• সর্বশেষ উত্তর: "${effectiveIncomingText.slice(0, 100)}"`;
              recentSelfBotTextCache.set(`${selfJid}|${noteTxt.slice(0, 80)}`, Date.now() + 20_000);
              void sendTrackedMessage(sock, selfJid, { text: noteTxt }, { bypassHarnessApproval: true }).catch(() => {});
            }
          }
          isMissionFirstPerson = true;
          dmMissionDirective = chatMissionEngine.buildMissionSystemDirective(currentMission, {
            isOpeningKnock: false,
            channelSummaryHint: realtimeHub.getChannels(5)[0]?.name || '',
          });
        }

        const startedAt = Date.now();
        const {
          replyText,
          detectedDistrict,
          usedFallback,
          providerUsed,
          keySlotUsed,
          fallbackReason,
        } = await runExecutiveAssistantTurn({
          contactJid: canonicalDmJid,
          contactName: activeContactName,
          incomingText: effectiveIncomingText,
          contactPolicy: dmContactPolicy ? { mode: dmContactPolicy.mode, note: dmContactPolicy.note } : undefined,
          conversationDepthGuidance: dmPacing.promptGuidance,
          missionDirective: dmMissionDirective,
          isMissionFirstPerson,
        });

        if (Date.now() < Math.max(ownerTakeoverUntil.get(canonicalDmJid) || 0, ownerTakeoverUntil.get(remoteJid) || 0)) {
          return;
        }

        if ((usedFallback || providerUsed === 'offline_emotion') && botConfig.botStaticFallbackEnabled === false) {
          pushLog(
            'autoreply',
            activeContactName,
            `Skipped static/offline bot reply (${fallbackReason || 'AI OFF/Unavailable'} · Static Fallback OFF)`,
            'info'
          );
          return;
        }

        realtimeHub.recordRealtimeEvent({
          dedupeKey: `dm|${canonicalDmJid}|${activeMsg.key.id || Date.now()}`,
          sourceType: 'dm',
          chatJid: canonicalDmJid,
          sourceTitle: activeContactName,
          senderName: activeContactName,
          mediaKind: mediaInsight?.kind || 'text',
          contentText: effectiveIncomingText,
          aiSummary: replyText,
          eventAtMs: Date.now(),
        });

        let dmReactSent = '';
        if (botConfig.dmReactionEnabled !== false && mediaInsight?.kind !== 'reaction') {
          const desiredReact = mediaInsight?.isMedia
            ? mediaInsight.recommendedReaction
            : pickSmartMessageReaction(effectiveIncomingText, 'text');
          if (desiredReact) {
            const ok = await sendSafeReaction(sock, remoteJid, activeMsg.key, desiredReact);
            dmReactSent = ok ? desiredReact : '';
          }
        }

        if (mediaInsight?.isMedia) {
          realtimeHub.recordMediaVaultItem({
            sourceType: 'dm',
            chatJid: canonicalDmJid,
            senderName: activeContactName,
            mediaKind: mediaInsight.kind,
            summary: mediaInsight.banglaSceneLabel,
            captionOrTranscript: mediaInsight.caption || mediaInsight.compactContextLine,
            mimeType: '',
            durationSec: 0,
          });
          recordMediaStoryFeedItem({
            source: 'dm',
            senderName: activeContactName,
            senderJid: canonicalDmJid,
            kind: mediaInsight.kind,
            sentiment: mediaInsight.sentiment,
            banglaSceneLabel: mediaInsight.banglaSceneLabel,
            compactContextLine: mediaInsight.compactContextLine,
            reactionSent: dmReactSent,
            replySent: replyText,
            replyMode: usedFallback ? 'zero_token' : 'hybrid_text_ai',
          });
        }

        const styleCtxForAudit = adaptiveEngine.buildStylePromptContext({
          contactJid: canonicalDmJid,
          contactName: activeContactName,
          isGroup: false,
        });
        const dmPriorMem = chatMemories[sanitizeId(canonicalDmJid)];
        const decisionEval = adaptiveEngine.evaluatePreSendDecision({
          contactJid: canonicalDmJid,
          contactName: activeContactName,
          incomingText: effectiveIncomingText,
          draftReplyText: replyText,
          providerUsed,
          usedFallback,
          hasPriorMemory: Boolean(dmPriorMem && dmPriorMem.turns.length > 2),
          isGroup: false,
          ownerName: botConfig.ownerName,
          isFirstTimeUnknown: !dmPriorMem || dmPriorMem.turns.length <= 2,
          isDirectlyAddressed: true,
          isLongEngage: dmContactPolicy?.mode === 'long_engage',
        });

        let finalReplyText = replyText;
        let auditOutcome: 'sent' | 'holding' | 'escalated' = 'sent';
        if (
          botConfig.smartEscalationEnabled !== false &&
          decisionEval.escalationAction === 'escalate_to_self_chat' &&
          decisionEval.safeHoldingReply
        ) {
          finalReplyText = decisionEval.safeHoldingReply;
          auditOutcome = 'escalated';
          const ownerSelfJid = sock.user?.id ? jidNormalizedUser(sock.user.id) : '';
          if (
            ownerSelfJid &&
            decisionEval.escalationAlertText &&
            adaptiveEngine.tryAcquireIdempotencyKey('escalation_alert', canonicalDmJid, 10 * 60_000)
          ) {
            void sendTrackedMessage(
              sock,
              ownerSelfJid,
              { text: decisionEval.escalationAlertText },
              { bypassHarnessApproval: true }
            ).catch(() => {});
          }
        } else if (
          botConfig.smartEscalationEnabled !== false &&
          decisionEval.escalationAction === 'send_safe_holding' &&
          decisionEval.safeHoldingReply
        ) {
          finalReplyText = decisionEval.safeHoldingReply;
          auditOutcome = 'holding';
        }

        const adaptiveDmDelay = computeAdaptiveReplyDelayMs({
          incomingText: effectiveIncomingText,
          replyText: finalReplyText,
          elapsedGenerationMs: Date.now() - startedAt,
          manualReplyDelayMs: botConfig.replyDelayMs || 0,
          autoPacingEnabled: botConfig.humanAutoPacingEnabled !== false,
          autoCooldownActive: botConfig.dmCooldownAuto === true,
          recommendedAutoDelayMs: decisionEval.recommendedDelayMs || dmPacing.recommendedReplyDelayMs,
        });
        const stillOk = await waitReplyDelayIfConfigured(sock, remoteJid, adaptiveDmDelay);
        if (!stillOk) return;

        const shouldQuote = (burstCount > 1 || Math.random() < 0.35) && mediaInsight?.kind !== 'reaction';
        const burstRes = await sendMicroBurstMessage(sock, remoteJid, finalReplyText, {
          quoted: shouldQuote ? activeMsg : undefined,
          bypassHarnessApproval: Boolean(currentMission),
          microBurst: currentMission?.microBurstEnabled ?? botConfig.microBurstReplyEnabled !== false,
          maxBubbles: 4,
          abortOnInboundSeq: workerInboundSeq,
          canonicalJid: canonicalDmJid,
        });

        if (botConfig.dmCooldownAuto) {
          autoChatDynamicCooldownMs.set(canonicalDmJid, {
            ms: decisionEval.recommendedCooldownMs || dmPacing.recommendedCooldownMs,
            updatedAt: Date.now(),
          });
        }
        adaptiveEngine.recordReplyPaceTimestamp(canonicalDmJid);
        adaptiveEngine.recordBotReplyForDiffWatch(canonicalDmJid, activeContactName, finalReplyText);
        if (currentMission) {
          chatMissionEngine.recordBotMissionReply(currentMission.id, finalReplyText);
        }

        const elapsedMs = Date.now() - startedAt;
        dailyReplyCount += Math.max(1, burstRes.sentCount);
        adaptiveEngine.recordDecisionAudit({
          channel: 'dm',
          chatJid: canonicalDmJid,
          label: activeContactName,
          providerUsed,
          latencyMs: elapsedMs,
          stateBefore: decisionEval.stateBefore,
          stateAfter: decisionEval.stateAfter,
          priorityTier: decisionEval.priorityTier,
          slaScore: decisionEval.slaScore,
          confidenceScore: decisionEval.confidenceScore,
          escalationAction: botConfig.smartEscalationEnabled !== false ? decisionEval.escalationAction : 'send_normally',
          pronounApplied: styleCtxForAudit.pronounApplied,
          styleHintsCount: styleCtxForAudit.styleHintsCount,
          correctionsAppliedCount: styleCtxForAudit.correctionsAppliedCount,
          decisionReason:
            (decisionEval.reasons.length > 0 ? decisionEval.reasons.join(', ') : 'normal_dm') +
            ` · mode=${decisionEval.conversationMode}` +
            (burstCount > 1 ? ` · batched_${burstCount}` : ''),
          outcome: auditOutcome,
        });

        const burstTag = burstCount > 1 ? ` · Batched ${burstCount} SMS` : '';
        const escTag = auditOutcome === 'escalated' ? ' · Escalated' : auditOutcome === 'holding' ? ' · Safe Hold' : '';
        const summaryLabel =
          providerUsed === 'groq'
            ? `Groq Auto Failover (${detectedDistrict}${burstTag}${escTag} · ${elapsedMs}ms)`
            : providerUsed === 'openrouter'
              ? `OpenRouter Failover (${detectedDistrict}${burstTag}${escTag} · ${elapsedMs}ms)`
              : providerUsed === 'huggingface'
                ? `HuggingFace Auto Failover (${detectedDistrict}${burstTag}${escTag} · ${elapsedMs}ms)`
                : usedFallback || providerUsed === 'offline_emotion'
                  ? `Offline Emotion Engine (${fallbackReason || 'Static/Offline'}${burstTag}${escTag} · ${elapsedMs}ms)`
                  : `Gemini Key #${keySlotUsed || 1} (${detectedDistrict}${burstTag}${escTag} · ${elapsedMs}ms)`;
        pushLog('autoreply', activeContactName, summaryLabel, usedFallback ? 'info' : 'success');
      } finally {
        if (botConfig.humanTypingEnabled) {
          void sock.sendPresenceUpdate('paused', remoteJid).catch(() => {});
        }
      }
      } finally {
        adaptiveEngine.releaseInFlightLock(inFlightKey);
      }
    };

    // Human Burst Debouncer: batches rapid consecutive texts ("হাই" -> "কেমন" -> "আছো") into ONE AI call & reply
    if (botConfig.burstDebounceEnabled !== false && !hasNonTextMedia && text) {
      dmBurstDebouncer.enqueue({
        chatJid: canonicalDmJid,
        text,
        msg,
        contactName,
        onFlush: (batch) => {
          enqueuePrivateReply(canonicalDmJid, async () => {
            await executeDmWorker(batch.latestMsg, batch.combinedText, batch.contactName, batch.messageCount);
          });
        },
      });
    } else {
      enqueuePrivateReply(canonicalDmJid, async () => {
        await executeDmWorker(msg, text, contactName, 1);
      });
    }
    return;
  }

  // 3C. Passive Zero-Token Conversation Archival (all non-AI groups & DMs when autoreply is off)
  if (!msg.key.fromMe && text && !text.startsWith(PREFIX)) {
    const botDigits = extractDigits(sock.user?.id);
    const botLidDigits = extractDigits((sock.user as { lid?: string } | undefined)?.lid);
    const senderDigits = extractDigits(senderJid);
    if ((botDigits && senderDigits === botDigits) || (botLidDigits && senderDigits === botLidDigits)) {
      return;
    }

    if (isGroup) {
      const meta = await getCachedGroupMetadata(sock, remoteJid).catch(() => null);
      const groupName = meta?.subject || extractDigits(remoteJid) || 'WhatsApp Group';
      const senderName = msg.pushName || senderDigits || 'Member';
      recordPassiveIncomingTurn(remoteJid, groupName, text, true, senderName);
      realtimeHub.recordRealtimeEvent({
        dedupeKey: `pgrp|${remoteJid}|${msg.key.id || Date.now()}`,
        sourceType: 'group',
        chatJid: remoteJid,
        sourceTitle: groupName,
        senderName,
        mediaKind: 'text',
        contentText: text,
        aiSummary: '',
        eventAtMs: Date.now(),
      });
    } else if (remoteJid.endsWith('@s.whatsapp.net') || remoteJid.endsWith('@lid')) {
      const contactName = msg.pushName || senderDigits || 'Contact';
      recordPassiveIncomingTurn(remoteJid, contactName, text, false);
      realtimeHub.recordRealtimeEvent({
        dedupeKey: `pdm|${remoteJid}|${msg.key.id || Date.now()}`,
        sourceType: 'dm',
        chatJid: remoteJid,
        sourceTitle: contactName,
        senderName: contactName,
        mediaKind: 'text',
        contentText: text,
        aiSummary: '',
        eventAtMs: Date.now(),
      });
    }
  }
}

// ----------------------------------------------------------------------------
// Baileys Session Cloud Backup & Socket Connection
// ----------------------------------------------------------------------------
async function backupCredsToCloud() {
  try {
    const credsPath = path.join(AUTH_DIR, 'creds.json');
    if (!fs.existsSync(credsPath)) return;
    const credsData = JSON.parse(fs.readFileSync(credsPath, 'utf8'));
    await adminSaveDocument('bot_sessions', 'primary', {
      ownerId: activeCloudOwnerId,
      phoneNumber: currentPairingPhone || '',
      credsData,
    });
    await pgSaveSessionBackup('primary', activeCloudOwnerId, currentPairingPhone || '', credsData);

    // Also back up essential Signal / app-state sync keys (bounded safely under 450KB)
    const files = fs.readdirSync(AUTH_DIR).filter((f) => f.endsWith('.json') && f !== 'creds.json');
    const keyBundle: Record<string, unknown> = {};
    let totalBytes = 0;
    for (const fileName of files) {
      if (
        !fileName.startsWith('app-state-sync-') &&
        !fileName.startsWith('session-') &&
        !fileName.startsWith('sender-key-')
      ) {
        continue;
      }
      const raw = fs.readFileSync(path.join(AUTH_DIR, fileName), 'utf8');
      if (totalBytes + raw.length > 420_000) break;
      try {
        keyBundle[fileName] = JSON.parse(raw);
        totalBytes += raw.length;
      } catch {
        // ignore malformed file
      }
    }
    if (Object.keys(keyBundle).length > 0) {
      await adminSaveDocument('bot_sessions', 'keys_backup', {
        ownerId: activeCloudOwnerId,
        phoneNumber: currentPairingPhone || '',
        credsData: keyBundle,
      });
      await pgSaveSessionBackup('keys_backup', activeCloudOwnerId, currentPairingPhone || '', keyBundle);
    }
  } catch {
    // ignore backup failures
  }
}

function scheduleCloudCredsBackup() {
  if (credsBackupTimer) clearTimeout(credsBackupTimer);
  credsBackupTimer = setTimeout(() => {
    credsBackupTimer = null;
    void backupCredsToCloud();
  }, 6000);
}

function cancelReconnectTimer() {
  if (reconnectTimer) {
    clearTimeout(reconnectTimer);
    reconnectTimer = null;
  }
}

async function restoreCredsFromCloudIfMissing(): Promise<boolean> {
  const credsPath = path.join(AUTH_DIR, 'creds.json');
  if (fs.existsSync(credsPath)) {
    try {
      const existing = JSON.parse(fs.readFileSync(credsPath, 'utf8')) as { registered?: boolean };
      if (existing?.registered) return true;
    } catch {
      // fall through to restore clean backup if local file got corrupted
    }
  }
  const firestoreDoc = await adminLoadDocument<{ credsData?: Record<string, unknown> }>('bot_sessions', 'primary');
  const credsData = firestoreDoc?.credsData || (await pgLoadSessionBackup('primary'));
  if (credsData) {
    fs.mkdirSync(AUTH_DIR, { recursive: true });
    fs.writeFileSync(credsPath, JSON.stringify(credsData, null, 2), 'utf8');

    const keysDoc = await adminLoadDocument<{ credsData?: Record<string, unknown> }>('bot_sessions', 'keys_backup');
    const keysBundle = keysDoc?.credsData || (await pgLoadSessionBackup('keys_backup'));
    if (keysBundle && typeof keysBundle === 'object') {
      for (const [fileName, content] of Object.entries(keysBundle)) {
        if (!fileName.endsWith('.json') || fileName.includes('/') || fileName.includes('..')) continue;
        fs.writeFileSync(path.join(AUTH_DIR, fileName), JSON.stringify(content), 'utf8');
      }
    }
    pushLog('cloud', 'Cloud/PG', 'Restored WhatsApp session credentials & sync keys from database backup.', 'success');
    return Boolean((credsData as { registered?: boolean }).registered);
  }
  return false;
}

async function startBaileysConnection(phoneNumber?: string, resetBackoff = true): Promise<{ pairingCode: string | null }> {
  if (isShuttingDown) {
    throw new Error('Server is shutting down.');
  }

  if (!phoneNumber && connectionAttemptInFlight) {
    return connectionAttemptInFlight;
  }

  const runAttempt = (async (): Promise<{ pairingCode: string | null }> => {
    if (resetBackoff) {
      reconnectAttempts = 0;
    }
    manualDisconnect = false;
    lastBotError = null;
    currentPairingCode = null;
    cancelReconnectTimer();

    if (currentSocket) {
      const staleSocket = currentSocket;
      currentSocket = null;
      try {
        staleSocket.end(undefined);
      } catch {
        // ignore
      }
    }

    await restoreCredsFromCloudIfMissing();
    fs.mkdirSync(AUTH_DIR, { recursive: true });
    const { state, saveCreds } = await useMultiFileAuthState(AUTH_DIR);

    let socketVersion;
    try {
      const { version } = await withTimeout(
        fetchLatestBaileysVersion(),
        8_000,
        'Baileys WA version fetch'
      );
      socketVersion = version;
    } catch {
      // fall back to built-in version
    }

    botStatus = 'connecting';
    connectingStartedAtMs = Date.now();

    const sock = makeWASocket({
      ...(socketVersion ? { version: socketVersion } : {}),
      logger: baileysLogger,
      printQRInTerminal: false,
      browser: Browsers.ubuntu('Chrome'),
      auth: {
        creds: state.creds,
        keys: makeCacheableSignalKeyStore(state.keys, baileysLogger),
      },
      keepAliveIntervalMs: 25_000,
      connectTimeoutMs: 30_000,
      retryRequestDelayMs: 500,
      markOnlineOnConnect: false,
      syncFullHistory: false,
      generateHighQualityLinkPreview: false,
      getMessage: async (key) => {
        const chatJid = key.remoteJid;
        if (!chatJid) return undefined;
        const mem = chatMemories[chatJid] || chatMemories[sanitizeId(chatJid)];
        const lastTurn = mem?.turns?.slice(-1)[0];
        return lastTurn?.text ? { conversation: lastTurn.text } : undefined;
      },
    });

    currentSocket = sock;
    sock.ev.on('creds.update', async () => {
      await saveCreds();
      scheduleCloudCredsBackup();
    });

    sock.ev.on('connection.update', async (update) => {
      if (currentSocket !== sock || isShuttingDown) return;
      const { connection, lastDisconnect } = update;

      if (connection === 'open') {
        botStatus = 'connected';
        connectingStartedAtMs = 0;
        reconnectAttempts = 0;
        currentPairingCode = null;
        lastBotError = null;
        socketConnectedAtMs = Date.now();
        await backupCredsToCloud();
        pushLog('pairing', sock.user?.id || 'WhatsApp', 'WhatsApp device linked and online.', 'success');
        setTimeout(() => {
          if (currentSocket === sock && botStatus === 'connected' && !isShuttingDown) {
            void runRealtimeDirectoryScan(sock, 'connection_open');
          }
        }, 1500);
      }

      if (connection === 'close') {
        socketConnectedAtMs = 0;
        const errObj = lastDisconnect?.error as
          | { output?: { statusCode?: number }; statusCode?: number; message?: string }
          | undefined;
        const statusCode = errObj?.output?.statusCode ?? errObj?.statusCode;

        if (manualDisconnect || isShuttingDown) {
          connectingStartedAtMs = 0;
          botStatus = 'disconnected';
          return;
        }

        if (
          statusCode === DisconnectReason.loggedOut ||
          statusCode === DisconnectReason.forbidden ||
          statusCode === DisconnectReason.badSession
        ) {
          connectingStartedAtMs = 0;
          botStatus = 'disconnected';
          lastBotError = 'Session logged out or expired. Clear session and pair again.';
          fs.rmSync(AUTH_DIR, { recursive: true, force: true });
          void adminDeleteDocument('bot_sessions', 'primary');
          void adminDeleteDocument('bot_sessions', 'keys_backup');
          void pgDeleteSessionBackup();
          pushLog('pairing', 'WhatsApp', 'Session logged out; local + cloud/PG backups cleared.', 'error');
          return;
        }

        if (statusCode === DisconnectReason.connectionReplaced) {
          connectingStartedAtMs = 0;
          botStatus = 'disconnected';
          lastBotError = 'Session replaced by another WhatsApp Web login.';
          pushLog('pairing', 'WhatsApp', 'Connection replaced by another client.', 'error');
          return;
        }

        // Baileys 515 (restartRequired) happens normally right after pairing — reconnect immediately without counting as a failure
        if (statusCode === DisconnectReason.restartRequired) {
          botStatus = 'connecting';
          connectingStartedAtMs = Date.now();
          pushLog('pairing', 'Baileys', 'Stream restart required (515) — reconnecting immediately.', 'info');
          cancelReconnectTimer();
          reconnectTimer = setTimeout(() => {
            reconnectTimer = null;
            if (!manualDisconnect && !isShuttingDown) {
              startBaileysConnection(currentPairingPhone || undefined, false).catch((err) => {
                lastBotError = (err as Error).message;
                connectingStartedAtMs = 0;
                botStatus = 'disconnected';
              });
            }
          }, 500);
          return;
        }

        const encClass = harnessSuite.classifyEncryptionError(
          `${statusCode || ''} ${errObj?.message || ''}`
        );
        if (encClass.category === 'bad_mac_signal_drift') {
          pushLog('system', 'Harness #088', `${encClass.category}: ${encClass.recoveryHint}`, 'info');
        }

        reconnectAttempts += 1;
        if (reconnectAttempts > 10) {
          connectingStartedAtMs = 0;
          botStatus = 'disconnected';
          lastBotError = 'Stopped reconnecting after 10 consecutive failed attempts (Watchdog will retry).';
          pushLog('system', 'Baileys', 'Reconnect limit reached; Watchdog will keep retrying every 5m.', 'error');
          return;
        }

        botStatus = 'connecting';
        connectingStartedAtMs = Date.now();
        const delayMs = Math.min(2000 * Math.pow(1.5, reconnectAttempts - 1), 30_000);
        cancelReconnectTimer();
        reconnectTimer = setTimeout(() => {
          reconnectTimer = null;
          if (!manualDisconnect && !isShuttingDown) {
            startBaileysConnection(currentPairingPhone || undefined, false).catch((err) => {
              lastBotError = (err as Error).message;
              connectingStartedAtMs = 0;
              botStatus = 'disconnected';
            });
          }
        }, delayMs);
      }
    });

  sock.ev.on('messaging-history.set', ({ messages, contacts, lidPnMappings }) => {
    if (currentSocket !== sock || isShuttingDown) return;
    try {
      if (Array.isArray(lidPnMappings)) {
        for (const m of lidPnMappings) {
          if (m?.lid && m?.pn) {
            upsertContactRecord({ lid: m.lid, pn: m.pn });
          }
        }
      }
      if (Array.isArray(contacts)) {
        for (const c of contacts as Contact[]) {
          upsertContactRecord({
            id: c.id,
            lid: c.lid,
            phoneNumber: c.phoneNumber,
            name: c.name,
            notify: c.notify,
            verifiedName: c.verifiedName,
          });
        }
      }
      ingestHistoryMessages(messages);
    } catch (err) {
      pushLog('cloud', 'Inbox Sync', `History ingest warning: ${(err as Error).message}`, 'info');
    }
  });

  sock.ev.on('contacts.upsert', (contacts) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(contacts)) return;
    for (const c of contacts) {
      upsertContactRecord({
        id: c.id,
        lid: c.lid,
        phoneNumber: c.phoneNumber,
        name: c.name,
        notify: c.notify,
        verifiedName: c.verifiedName,
      });
    }
  });

  sock.ev.on('contacts.update', (updates) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(updates)) return;
    for (const c of updates) {
      upsertContactRecord({
        id: c.id,
        lid: c.lid,
        phoneNumber: c.phoneNumber,
        name: c.name,
        notify: c.notify,
        verifiedName: c.verifiedName,
      });
    }
  });

  sock.ev.on('lid-mapping.update', (mapping) => {
    if (currentSocket !== sock || isShuttingDown || !mapping) return;
    upsertContactRecord({ lid: mapping.lid, pn: mapping.pn });
  });

  sock.ev.on('chats.upsert', (chats) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(chats)) return;
    for (const chat of chats) {
      const chatId = (chat?.id || '').split(':')[0];
      if (!chatId) continue;
      if (isJidGroup(chatId)) {
        if (chat.name) {
          const prev = knownGroupsMeta[chatId];
          knownGroupsMeta[chatId] = {
            jid: chatId,
            name: chat.name,
            participantCount: prev?.participantCount || 0,
            updatedAt: new Date().toISOString(),
          };
          scheduleSaveGroupsMeta();
          scheduleIdentityGraphSync();
        }
      } else if (!chatId.endsWith('@broadcast')) {
        upsertContactRecord({ id: chatId, name: chat.name || undefined });
      }
    }
  });

  sock.ev.on('chats.update', (updates) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(updates)) return;
    for (const upd of updates) {
      const chatId = (upd?.id || '').split(':')[0];
      if (!chatId) continue;
      if (isJidGroup(chatId)) {
        if (upd.name) {
          const prev = knownGroupsMeta[chatId];
          knownGroupsMeta[chatId] = {
            jid: chatId,
            name: upd.name,
            participantCount: prev?.participantCount || 0,
            updatedAt: new Date().toISOString(),
          };
          scheduleSaveGroupsMeta();
          scheduleIdentityGraphSync();
        }
      } else if (!chatId.endsWith('@broadcast') && upd.name) {
        upsertContactRecord({ id: chatId, name: upd.name });
      }
    }
  });

  sock.ev.on('groups.upsert', (groups) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(groups)) return;
    for (const meta of groups) {
      if (meta?.id) {
        void recordParticipantsFromMetadataAsync(sock, meta.id, meta);
      }
    }
  });

  sock.ev.on('groups.update', (updates) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(updates)) return;
    for (const upd of updates) {
      if (upd?.id) {
        groupMetadataCache.delete(upd.id);
        if (upd.subject) {
          const prev = knownGroupsMeta[upd.id];
          knownGroupsMeta[upd.id] = {
            jid: upd.id,
            name: upd.subject,
            participantCount: prev?.participantCount || 0,
            updatedAt: new Date().toISOString(),
          };
          scheduleSaveGroupsMeta();
          scheduleIdentityGraphSync();
        }
      }
    }
  });

  sock.ev.on('group-participants.update', async (ev) => {
    if (currentSocket !== sock || isShuttingDown || !ev?.id) return;
    groupMetadataCache.delete(ev.id);
    if (ev.action === 'add' && Array.isArray(ev.participants)) {
      const raid = harnessSuite.recordGroupJoinEvent(ev.id, ev.participants.length);
      if (raid.isRaid) {
        pushLog(
          'antilink',
          extractDigits(ev.id) || ev.id,
          `Anti-Raid Guard (#085): ${raid.recentJoins} joins within 60s detected!`,
          'blocked'
        );
      }
    }
    if (Array.isArray(ev.participants)) {
      for (const p of ev.participants as Array<
        GroupParticipant & { lid?: string; phoneNumber?: string; notify?: string; name?: string }
      >) {
        const rawId = (p?.id || '').split(':')[0];
        if (!rawId) continue;
        const rawLid = (p.lid || (isLidJid(rawId) ? rawId : '')).split(':')[0];
        const rawPhoneJid = p.phoneNumber || (isPhoneJid(rawId) ? rawId : '');
        let phoneDigits = extractPhoneDigitsOnly(rawPhoneJid);
        if (!phoneDigits && rawLid) {
          phoneDigits = await resolveLidToPnDigits(sock, rawLid);
        }
        upsertGroupMemberRecord(ev.id, {
          jid: phoneDigits ? `${phoneDigits}@s.whatsapp.net` : rawId,
          lid: rawLid || undefined,
          phone: phoneDigits,
          name: (p.notify || p.name || '').trim(),
          isAdmin: p.admin === 'admin' || p.admin === 'superadmin',
        });
      }
    }
  });

  // #055 Incoming Call Auto-Handler
  sock.ev.on('call', async (calls) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(calls)) return;
    lastInboundEventAtMs = Date.now();
    inboundEventsCount += 1;
    for (const c of calls) {
      if (c.status !== 'offer' || !c.from) continue;
      const decision = harnessSuite.recordIncomingCall(c.from, Boolean(c.isVideo));
      const shouldSendCallReply = decision.shouldAutoReply && botConfig.callAutoReplyEnabled !== false;
      const callerDigits = extractDigits(c.from) || c.from;
      pushLog(
        'system',
        callerDigits,
        `Incoming ${c.isVideo ? 'video' : 'voice'} call (#055): ${shouldSendCallReply ? 'auto-reply queued' : 'logged only'}.`,
        'info'
      );
      if (!isJidGroup(c.from)) {
        if (botConfig.cognitiveReflectionEnabled !== false) {
          const dirMatch = collectDirectoryContacts().find(
            (d) => d.jid === c.from || (callerDigits.length >= 6 && d.phone.endsWith(callerDigits.slice(-10)))
          );
          const callerName = chatMemories[c.from]?.contactName || dirMatch?.name || callerDigits;
          cognitiveEngine.recordEpisode({
            contactJid: c.from,
            contactName: callerName,
            category: 'meeting_schedule',
            summary: `${callerName} একটু আগে ${c.isVideo ? 'ভিডিও কল' : 'ভয়েস কল'} দিয়েছিলেন (${shouldSendCallReply ? 'অটো-রিপ্লাই পাঠানো হয়েছে' : 'মিসড কল লগড'})।`,
            importance: 6,
          });
        }
        if (shouldSendCallReply) {
          try {
            await sendTrackedMessage(sock, c.from, { text: decision.replyText }, { bypassHarnessApproval: true });
          } catch {
            // ignore send errors on call busy notice
          }
        }
      }
    }
  });

  // #051 Edited Message Diff Handler + #052 Revoked Message Cleaner
  sock.ev.on('messages.update', (updates) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(updates)) return;
    for (const upd of updates) {
      const msgId = upd.key?.id;
      const chatJid = upd.key?.remoteJid;
      if (!msgId || !chatJid) continue;
      const editedText =
        upd.update?.message?.editedMessage?.message?.conversation ||
        upd.update?.message?.editedMessage?.message?.extendedTextMessage?.text ||
        '';
      if (editedText) {
        harnessSuite.recordEditedMessage(msgId, chatJid, editedText);
      }
      const protoType = upd.update?.message?.protocolMessage?.type;
      if (protoType === 0 || upd.update?.messageStubType === 1) {
        harnessSuite.recordRevokedMessage(msgId, chatJid);
      }
    }
  });

  // #054 Reaction Event Interpreter + Approval Card Fallback Listener
  sock.ev.on('messages.reaction', (reactions) => {
    if (currentSocket !== sock || isShuttingDown || !Array.isArray(reactions)) return;
    lastInboundEventAtMs = Date.now();
    inboundEventsCount += 1;
    for (const r of reactions) {
      const emoji = (r.reaction?.text || '').trim();
      const chatJid = r.key?.remoteJid || '';
      const targetMsgId = r.key?.id || '';
      if (emoji && chatJid) {
        pushLog('autoreply', extractDigits(chatJid) || chatJid, `Reaction received (#054): ${emoji}`, 'info');
      }
      if (r.reaction?.key?.fromMe && targetMsgId && chatJid && emoji) {
        const matched = harnessSuite.findPendingApprovalByMessageId(targetMsgId);
        if (matched) {
          const decision = parseOwnerApprovalReplyDecision(emoji);
          if (decision !== null) {
            void executeAndReportWhatsAppApprovalCardDecision(sock, chatJid, matched.id, decision);
          }
        }
      }
    }
  });

  sock.ev.on('messages.upsert', async ({ messages, type }) => {
    if (currentSocket !== sock || isShuttingDown) return;
    lastInboundEventAtMs = Date.now();
    inboundEventsCount += 1;
    const nowSec = Math.floor(Date.now() / 1000);
    for (const msg of messages) {
      const rawTs = Number(msg.messageTimestamp || 0);
      const isFreshOwnEcho = type === 'append' && msg.key.fromMe && (rawTs === 0 || nowSec - rawTs < 25);
      if (type !== 'notify' && !isFreshOwnEcho) continue;
      try {
        await handleLiveMessage(sock, msg);
      } catch (err) {
        pushLog('system', 'Message Router', (err as Error).message, 'error');
      }
    }
  });

    if (!sock.authState.creds.registered) {
      const cleanNumber = (phoneNumber || currentPairingPhone || '').replace(/\D/g, '');
      if (!cleanNumber || cleanNumber.length < 8) {
        throw new Error('Enter a valid phone number with country code (e.g. 8801712345678).');
      }
      currentPairingPhone = cleanNumber;
      await new Promise((resolve) => setTimeout(resolve, 2500));
      if (currentSocket !== sock || isShuttingDown) {
        throw new Error('Socket superseded before pairing code was issued.');
      }
      const rawCode = await withTimeout(
        sock.requestPairingCode(cleanNumber),
        15_000,
        'Pairing code request'
      );
      const formatted = rawCode?.match(/.{1,4}/g)?.join('-') || rawCode;
      currentPairingCode = formatted;
      connectingStartedAtMs = 0;
      botStatus = 'awaiting_pairing';
      pushLog('pairing', `+${cleanNumber}`, `Generated 8-digit pairing code ${formatted}`, 'info');
      return { pairingCode: formatted };
    }

    return { pairingCode: null };
  })();

  connectionAttemptInFlight = runAttempt;
  try {
    return await runAttempt;
  } finally {
    if (connectionAttemptInFlight === runAttempt) {
      connectionAttemptInFlight = null;
    }
  }
}

// ----------------------------------------------------------------------------
// Hydrate from Server-Side Admin Firestore on Boot (if configured)
// ----------------------------------------------------------------------------
async function hydrateFromCloudAdmin() {
  let activeConfigTs = parseConfigTimestampMs(botConfig.configUpdatedAt);

  // 1. Hydrate from External PostgreSQL (if DATABASE_URL is configured)
  if (isPostgresConfigured()) {
    try {
      const pgSettings = await pgLoadSettings();
      if (pgSettings?.config) {
        if (pgSettings.ownerId && pgSettings.ownerId !== 'server_admin') {
          activeCloudOwnerId = pgSettings.ownerId;
        }
        const pgTs = parseConfigTimestampMs(pgSettings.config.configUpdatedAt || pgSettings.config.updatedAt);
        if (activeConfigTs === 0 || pgTs >= activeConfigTs) {
          botConfig = normalizeConfig({
            ...(pgSettings.config as Partial<BotConfig>),
            configUpdatedAt:
              typeof pgSettings.config.configUpdatedAt === 'string' && pgSettings.config.configUpdatedAt
                ? pgSettings.config.configUpdatedAt
                : new Date().toISOString(),
          });
          activeConfigTs = parseConfigTimestampMs(botConfig.configUpdatedAt);
          saveJsonFile(CONFIG_FILE, botConfig);
        }
      }

      const pgDict = await pgLoadDictionary(MAX_RAM_DICTIONARY_ITEMS);
      if (pgDict.length > 0) {
        dictionaryEntries = pgDict;
        persistDictionary();
      }
      totalDictionaryCount = Math.max(dictionaryEntries.length, await pgGetDictionaryCount());

      const pgMems = await pgLoadRecentMemories();
      if (pgMems.length > 0) {
        for (const mem of pgMems) {
          if (mem.chatId === '__self_chat__') continue;
          chatMemories[mem.chatId] = mem;
          syncArchiveTurns(mem.chatId, mem.turns);
        }
        persistMemories();
      }

      try {
        const pgSelfTurns = await pgGetChatArchive('__self_chat__', 50);
        if (pgSelfTurns.length > 0) {
          const existingKeys = new Set(
            selfChatHistory.map((t) => `${t.role}|${t.text.trim()}|${t.timestamp.slice(0, 19)}`)
          );
          for (const pt of pgSelfTurns) {
            const role: 'owner' | 'assistant' = pt.role === 'user' ? 'owner' : 'assistant';
            const k = `${role}|${pt.text.trim()}|${pt.timestamp.slice(0, 19)}`;
            if (!existingKeys.has(k)) {
              existingKeys.add(k);
              selfChatHistory.push({
                id: `sct_pg_${Date.parse(pt.timestamp) || Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
                role,
                text: pt.text,
                timestamp: pt.timestamp,
              });
            }
          }
          selfChatHistory.sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp));
          if (selfChatHistory.length > 50) selfChatHistory = selfChatHistory.slice(-50);
          saveJsonFileAsync(SELF_CHAT_FILE, selfChatHistory);
        }
      } catch {
        // non-fatal
      }

      const pgNotes = await pgLoadNotes();
      if (pgNotes.length > 0) {
        inboxNotes = pgNotes;
        persistNotes();
      }
      try {
        const pgPin = (await pgLoadSessionBackup('security_pin')) as {
          pinHash?: string;
          pinUpdatedAt?: string;
        } | null;
        if (pgPin) hydrateSecurityPinFromCloud(pgPin);
      } catch {
        // non-fatal
      }
      pushLog('cloud', 'PostgreSQL', 'Hydrated persistent state from PostgreSQL.', 'success');
    } catch (err) {
      pushLog('cloud', 'PostgreSQL', `Hydration warning: ${(err as Error).message}`, 'error');
    }
  }

  // 2. Hydrate from Server-Side Admin Firestore (if configured) without overwriting newer Postgres/local config
  const { db, mode } = getAdminFirestore();
  if (!db) {
    adaptiveEngine.syncIdentityDirectory(collectDirectoryContacts(), collectAllKnownGroupSummaries());
    return;
  }
  try {
    const cloudSettings = await adminLoadDocument<Partial<BotConfig> & { ownerId?: string; updatedAt?: unknown }>(
      'bot_settings',
      'primary'
    );
    if (cloudSettings) {
      if (cloudSettings.ownerId && cloudSettings.ownerId !== 'server_admin') {
        activeCloudOwnerId = cloudSettings.ownerId;
      }
      const fsTs = parseConfigTimestampMs(cloudSettings.configUpdatedAt || cloudSettings.updatedAt);
      if (activeConfigTs === 0 || fsTs > activeConfigTs) {
        botConfig = normalizeConfig({
          ...cloudSettings,
          configUpdatedAt:
            typeof cloudSettings.configUpdatedAt === 'string' && cloudSettings.configUpdatedAt
              ? cloudSettings.configUpdatedAt
              : fsTs > 0
                ? new Date(fsTs).toISOString()
                : new Date().toISOString(),
        });
        saveJsonFile(CONFIG_FILE, botConfig);
      }
    }

    const cloudDict = await adminLoadCollection<DictionaryEntry>('dictionary_entries');
    if (cloudDict.length > 0 && (!isPostgresConfigured() || dictionaryEntries.length === 0)) {
      dictionaryEntries = cloudDict.slice(0, MAX_RAM_DICTIONARY_ITEMS);
      if (!isPostgresConfigured()) {
        totalDictionaryCount = cloudDict.length;
      }
      persistDictionary();
    }

    const cloudMemories = await adminLoadCollection<ChatMemoryRecord>('chat_memories');
    if (cloudMemories.length > 0) {
      for (const mem of cloudMemories) {
        if (mem.id === '__self_chat__') continue;
        if (!chatMemories[mem.id] || Date.parse(mem.updatedAt) > Date.parse(chatMemories[mem.id].updatedAt)) {
          chatMemories[mem.id] = { ...mem, chatId: mem.id };
        }
        syncArchiveTurns(mem.id, mem.turns || []);
      }
      persistMemories();
    }

    const cloudSelfChat = await adminLoadDocument<{ turns?: SelfChatTurnItem[]; updatedAt?: string }>(
      'bot_settings',
      'self_chat_history'
    );
    if (cloudSelfChat && Array.isArray(cloudSelfChat.turns) && cloudSelfChat.turns.length > 0) {
      const existingIds = new Set(selfChatHistory.map((t) => t.id));
      const existingKeys = new Set(
        selfChatHistory.map((t) => `${t.role}|${t.text.trim()}|${t.timestamp.slice(0, 19)}`)
      );
      for (const ct of cloudSelfChat.turns) {
        if (!ct?.text) continue;
        const k = `${ct.role}|${ct.text.trim()}|${String(ct.timestamp || '').slice(0, 19)}`;
        if (!existingIds.has(ct.id) && !existingKeys.has(k)) {
          existingIds.add(ct.id);
          existingKeys.add(k);
          selfChatHistory.push(ct);
        }
      }
      selfChatHistory.sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp));
      if (selfChatHistory.length > 50) selfChatHistory = selfChatHistory.slice(-50);
      saveJsonFileAsync(SELF_CHAT_FILE, selfChatHistory);
    }

    const cloudDirectory = await adminLoadDocument<{
      contacts?: Array<{ jid?: string; lid?: string; phone?: string; name?: string; saved?: boolean }>;
      groups?: Array<{ jid: string; name: string }>;
    }>('bot_settings', 'directory_snapshot');
    if (cloudDirectory) {
      if (Array.isArray(cloudDirectory.contacts)) {
        for (const c of cloudDirectory.contacts) {
          upsertContactRecord({
            id: c.jid,
            lid: c.lid,
            phoneNumber: c.phone,
            name: c.name,
            saved: c.saved,
          });
        }
      }
      if (Array.isArray(cloudDirectory.groups)) {
        for (const g of cloudDirectory.groups) {
          if (g?.jid && g.name && !knownGroupsMeta[g.jid]) {
            knownGroupsMeta[g.jid] = {
              jid: g.jid,
              name: g.name,
              participantCount: 0,
              updatedAt: new Date().toISOString(),
            };
          }
        }
        scheduleSaveGroupsMeta();
      }
    }

    const cloudNotes = await adminLoadCollection<InboxNoteRecord>('inbox_notes');
    if (cloudNotes.length > 0) {
      const notesById = new Map<string, InboxNoteRecord>();
      for (const existingNote of inboxNotes) {
        if (existingNote?.id) notesById.set(existingNote.id, existingNote);
      }
      for (const cloudNote of cloudNotes) {
        if (cloudNote?.id && !notesById.has(cloudNote.id)) {
          notesById.set(cloudNote.id, cloudNote);
        }
      }
      inboxNotes = Array.from(notesById.values())
        .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt))
        .slice(0, 200);
      persistNotes();
    }

    try {
      const cloudHost = await adminLoadDocument<{ baseUrl?: string }>('bot_settings', 'runtime_host');
      const normalizedCloudHost = normalizeKeepAliveBaseUrl(cloudHost?.baseUrl);
      if (normalizedCloudHost) {
        cloudLearnedPublicBaseUrl = normalizedCloudHost;
        selfPingEngine?.setLearnedPublicBaseUrl(normalizedCloudHost);
      }
    } catch {
      // non-fatal
    }

    try {
      const cloudPin = await adminLoadDocument<{ pinHash?: string; pinUpdatedAt?: string }>(
        'bot_settings',
        'security_pin'
      );
      if (cloudPin) hydrateSecurityPinFromCloud(cloudPin);
    } catch {
      // non-fatal
    }

    adaptiveEngine.syncIdentityDirectory(collectDirectoryContacts(), collectAllKnownGroupSummaries());
    pushLog('cloud', 'Firestore Admin', `Hydrated state from Firestore (${mode}).`, 'success');
  } catch (err) {
    adaptiveEngine.syncIdentityDirectory(collectDirectoryContacts(), collectAllKnownGroupSummaries());
    pushLog('cloud', 'Firestore Admin', `Hydration warning: ${(err as Error).message}`, 'error');
  }
}

// ----------------------------------------------------------------------------
// Express Server & API Routes
// ----------------------------------------------------------------------------
async function bootstrap() {
  // Start cloud hydration immediately without blocking HTTP server port binding
  const hydrationPromise = hydrateFromCloudAdmin();

  const app = express();
  app.use(express.json({ limit: '5mb' }));

  const RUNTIME_HOST_FILE = path.resolve('./bot-runtime-host.json');
  let learnedPublicBaseUrl = cloudLearnedPublicBaseUrl || '';
  try {
    if (!learnedPublicBaseUrl && fs.existsSync(RUNTIME_HOST_FILE)) {
      const savedHost = JSON.parse(fs.readFileSync(RUNTIME_HOST_FILE, 'utf8'));
      const clean = normalizeKeepAliveBaseUrl(savedHost?.baseUrl);
      if (clean) {
        learnedPublicBaseUrl = clean;
      }
    }
  } catch {
    // ignore
  }

  let lastCloudHostSaveAt = 0;
  function rememberPublicBaseUrl(candidateRaw: string) {
    const candidate = normalizeKeepAliveBaseUrl(candidateRaw);
    if (!candidate || /^https?:\/\/(127\.0\.0\.1|localhost|0\.0\.0\.0)(:|\/|$)/i.test(candidate)) {
      return;
    }
    const changed = candidate !== learnedPublicBaseUrl;
    if (changed) {
      learnedPublicBaseUrl = candidate;
      cloudLearnedPublicBaseUrl = candidate;
      try {
        fs.writeFileSync(
          RUNTIME_HOST_FILE,
          JSON.stringify({ baseUrl: candidate, updatedAt: new Date().toISOString() }),
          'utf8'
        );
      } catch {
        // ignore
      }
    }
    selfPingEngine?.setLearnedPublicBaseUrl(candidate);
    if (changed && Date.now() - lastCloudHostSaveAt > 30_000) {
      lastCloudHostSaveAt = Date.now();
      void adminSaveDocument('bot_settings', 'runtime_host', {
        ownerId: activeCloudOwnerId,
        baseUrl: candidate,
        updatedAt: new Date().toISOString(),
      });
    }
  }

  // Learn live external public URL automatically from incoming requests (so Render works even without RENDER_EXTERNAL_URL env var)
  app.use((req, _res, next) => {
    const rawHost = String(req.headers['x-forwarded-host'] || req.headers.host || '').split(',')[0].trim();
    if (
      rawHost &&
      !rawHost.startsWith('127.0.0.1') &&
      !rawHost.startsWith('localhost') &&
      !rawHost.startsWith('0.0.0.0')
    ) {
      const proto = String(req.headers['x-forwarded-proto'] || req.protocol || 'https').split(',')[0].trim();
      rememberPublicBaseUrl(`${proto}://${rawHost}`);
    }
    next();
  });

  // --------------------------------------------------------------------------
  // Public Owner Authentication & Anti-Bot Challenge Endpoints
  // --------------------------------------------------------------------------
  app.get('/api/auth/status', (_req, res) => {
    res.json({
      ownerEmail: OWNER_EMAIL,
      pinConfigured: isPinConfigured(),
      telegramBotConfigured: Boolean(getTelegramBotToken()),
      telegramOwnerConfigured: getTelegramOwnerIds().length > 0,
    });
  });

  app.get('/api/auth/challenge', (_req, res) => {
    res.json(createMathChallenge());
  });

  app.post('/api/auth/google', async (req, res) => {
    const ip = getClientIp(req);
    const limit = checkRateLimit(ip);
    if (!limit.allowed) {
      res.status(429).json({
        error: `Too many failed attempts. Try again in ${limit.retryAfterSec}s.`,
      });
      return;
    }

    try {
      const idToken = String(req.body?.idToken || '');
      const challengeToken = String(req.body?.challengeToken || '');
      const challengeAnswer = String(req.body?.challengeAnswer ?? '');

      if (!verifyMathChallenge(challengeToken, challengeAnswer)) {
        recordAuthFailure(ip);
        res.status(400).json({ error: 'Verification answer was incorrect or expired. Try the new math check.' });
        return;
      }

      const identity = await verifyGoogleFirebaseIdToken(idToken);
      if (!identity.emailVerified || identity.email !== OWNER_EMAIL) {
        recordAuthFailure(ip);
        pushLog('system', identity.email || ip, 'Blocked unauthorized dashboard Google login attempt.', 'blocked');
        res.status(403).json({
          error: `Access denied. Only authorized owner (${OWNER_EMAIL}) can unlock this dashboard.`,
        });
        return;
      }

      clearRateLimit(ip);

      if (isPinConfigured()) {
        res.json({
          requiresPin: true,
          preAuthToken: issuePreAuthToken(identity.email),
          email: identity.email,
        });
        return;
      }

      const sessionToken = issueSessionToken(identity.email);
      pushLog('system', identity.email, 'Owner unlocked dashboard via Google Auth.', 'success');
      res.json({
        requiresPin: false,
        sessionToken,
        email: identity.email,
        pinConfigured: false,
      });
    } catch (err) {
      recordAuthFailure(ip);
      res.status(401).json({ error: (err as Error).message || 'Google sign-in verification failed.' });
    }
  });

  app.post('/api/auth/verify-pin', (req, res) => {
    const ip = getClientIp(req);
    const limit = checkRateLimit(ip);
    if (!limit.allowed) {
      res.status(429).json({ error: `Locked due to failed attempts. Try again in ${limit.retryAfterSec}s.` });
      return;
    }

    const preAuthToken = String(req.body?.preAuthToken || '');
    const pin = String(req.body?.pin || '');
    const email = verifyPreAuthToken(preAuthToken);

    if (!email) {
      res.status(401).json({ error: 'Pre-auth session expired. Sign in with Google again.' });
      return;
    }

    if (!verifyConfiguredPin(pin)) {
      const failure = recordAuthFailure(ip);
      res.status(401).json({
        error: failure.locked
          ? 'Too many incorrect PIN attempts. Temporarily locked for 5 minutes.'
          : `Incorrect 2FA Security PIN (${failure.attemptsLeft} attempts remaining).`,
      });
      return;
    }

    clearRateLimit(ip);
    const sessionToken = issueSessionToken(email);
    pushLog('system', email, 'Owner verified 2FA Security PIN.', 'success');
    res.json({
      sessionToken,
      email,
      pinConfigured: true,
    });
  });

  app.post('/api/auth/pin-unlock', (req, res) => {
    const ip = getClientIp(req);
    const limit = checkRateLimit(ip);
    if (!limit.allowed) {
      res.status(429).json({ error: `Locked due to failed attempts. Try again in ${limit.retryAfterSec}s.` });
      return;
    }

    if (!isPinConfigured()) {
      res.status(400).json({ error: 'No Security PIN is set yet. Unlock using Google Sign-In first.' });
      return;
    }

    const pin = String(req.body?.pin || '');
    const challengeToken = String(req.body?.challengeToken || '');
    const challengeAnswer = String(req.body?.challengeAnswer ?? '');

    if (!verifyMathChallenge(challengeToken, challengeAnswer)) {
      recordAuthFailure(ip);
      res.status(400).json({ error: 'Verification math answer was incorrect or expired.' });
      return;
    }

    if (!verifyConfiguredPin(pin)) {
      const failure = recordAuthFailure(ip);
      pushLog('system', ip, 'Failed PIN unlock attempt.', 'blocked');
      res.status(401).json({
        error: failure.locked
          ? 'Too many incorrect PIN attempts. Temporarily locked for 5 minutes.'
          : `Incorrect Security PIN (${failure.attemptsLeft} attempts remaining).`,
      });
      return;
    }

    clearRateLimit(ip);
    const sessionToken = issueSessionToken(OWNER_EMAIL);
    pushLog('system', OWNER_EMAIL, 'Owner unlocked dashboard via 2FA PIN.', 'success');
    res.json({
      sessionToken,
      email: OWNER_EMAIL,
      pinConfigured: true,
    });
  });

  app.post('/api/auth/telegram-webapp', (req, res) => {
    const ip = getClientIp(req);
    const limit = checkRateLimit(ip);
    if (!limit.allowed) {
      res.status(429).json({ error: `Locked. Try again in ${limit.retryAfterSec}s.` });
      return;
    }

    try {
      const botToken = getTelegramBotToken();
      if (!botToken) {
        res.status(400).json({
          error: 'TELEGRAM_BOT_TOKEN is not configured on this server.',
        });
        return;
      }

      const initData = String(req.body?.initData || '');
      const tgUser = verifyTelegramWebAppInitData(initData, botToken);
      const ownerIds = getTelegramOwnerIds();

      if (ownerIds.length === 0) {
        res.status(403).json({
          error: `TELEGRAM_OWNER_ID is not configured. Your Telegram User ID is ${tgUser.id} — add it to TELEGRAM_OWNER_ID, or unlock via 2FA PIN.`,
          telegramUserId: tgUser.id,
        });
        return;
      }

      if (!ownerIds.includes(tgUser.id)) {
        recordAuthFailure(ip);
        pushLog('system', `TG:${tgUser.id}`, 'Blocked unauthorized Telegram Mini App unlock attempt.', 'blocked');
        res.status(403).json({
          error: `Access denied. Telegram User ID ${tgUser.id} is not in TELEGRAM_OWNER_ID.`,
          telegramUserId: tgUser.id,
        });
        return;
      }

      clearRateLimit(ip);

      if (isPinConfigured()) {
        const optionalPin = String(req.body?.pin || '').trim();
        if (optionalPin) {
          if (!verifyConfiguredPin(optionalPin)) {
            const failure = recordAuthFailure(ip);
            res.status(401).json({
              error: `Incorrect 2FA Security PIN (${failure.attemptsLeft} attempts remaining).`,
            });
            return;
          }
          pushLog('system', `TG:${tgUser.id}`, 'Owner unlocked dashboard via Telegram Mini App + PIN.', 'success');
          res.json({
            requiresPin: false,
            sessionToken: issueSessionToken(OWNER_EMAIL),
            email: OWNER_EMAIL,
            pinConfigured: true,
            telegramUser: tgUser,
          });
          return;
        }

        res.json({
          requiresPin: true,
          preAuthToken: issuePreAuthToken(OWNER_EMAIL),
          email: OWNER_EMAIL,
          telegramUser: tgUser,
        });
        return;
      }

      pushLog('system', `TG:${tgUser.id}`, 'Owner unlocked dashboard via Telegram Mini App.', 'success');
      res.json({
        requiresPin: false,
        sessionToken: issueSessionToken(OWNER_EMAIL),
        email: OWNER_EMAIL,
        pinConfigured: false,
        telegramUser: tgUser,
      });
    } catch (err) {
      recordAuthFailure(ip);
      res.status(401).json({ error: (err as Error).message || 'Telegram Mini App verification failed.' });
    }
  });

  // Scoped Client Portal Middleware (strictly isolated to a single botId + valid clientAccessKey + active === true)
  const requireClientPortalAccess = (
    req: express.Request,
    res: express.Response,
    next: express.NextFunction
  ) => {
    const botId = String(req.params.botId || '').trim();
    const key =
      String(req.headers['x-client-access-key'] || '').trim() ||
      String(req.query.access || '').trim();
    const check = clientBotManager.verifyClientAccessKey(botId, key);
    if (!check.ok) {
      if (check.reason === 'NOT_FOUND') {
        res.status(404).json({ error: 'Client bot portal not found.', code: 'NOT_FOUND' });
        return;
      }
      if (check.reason === 'SUSPENDED') {
        res.status(403).json({
          error: 'This bot service has been paused/suspended by the administrator.',
          code: 'SUSPENDED',
          clientName: check.bot?.clientName || botId,
        });
        return;
      }
      res.status(401).json({ error: 'Invalid or missing client portal access key.', code: 'INVALID_KEY' });
      return;
    }
    next();
  };

  const requireClientPinIfLocked = (
    req: express.Request,
    res: express.Response,
    next: express.NextFunction
  ) => {
    const botId = String(req.params.botId || '').trim();
    const view = clientBotManager.getBotView(botId);
    if (!view) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    if (!view.ownerLocked) {
      next();
      return;
    }
    const candidatePin = String(req.headers['x-client-owner-pin'] || '').trim();
    if (!candidatePin || !clientBotManager.verifyOwnerPin(botId, candidatePin)) {
      res.status(403).json({
        error: 'এই বটটি Owner Lock PIN দিয়ে সুরক্ষিত। প্রবেশ করতে সঠিক PIN দিন।',
        code: 'OWNER_PIN_REQUIRED',
        clientName: view.clientName,
        ownerLocked: true,
      });
      return;
    }
    next();
  };

  app.post('/api/client-portal/:botId/unlock', requireClientPortalAccess, (req, res) => {
    const botId = String(req.params.botId);
    const pin = String(req.body?.pin || '').trim();
    const view = clientBotManager.getBotView(botId);
    if (!view) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    if (view.ownerLocked && !clientBotManager.verifyOwnerPin(botId, pin)) {
      res.status(403).json({ error: 'ভুল Owner Lock PIN।', code: 'INVALID_OWNER_PIN' });
      return;
    }
    res.json({ ok: true, bot: view });
  });

  app.post(
    '/api/client-portal/:botId/owner-lock',
    requireClientPortalAccess,
    requireClientPinIfLocked,
    (req, res) => {
      const botId = String(req.params.botId);
      const enabled = Boolean(req.body?.enabled);
      const pin = String(req.body?.pin || req.headers['x-client-owner-pin'] || '').trim();
      const currentPin = String(req.body?.currentPin || req.headers['x-client-owner-pin'] || '').trim();
      const outcome = clientBotManager.setOwnerLock(botId, {
        enabled,
        pin,
        currentPin,
        actor: 'Client Portal',
      });
      if (!outcome.ok || !outcome.bot) {
        res.status(400).json({ error: outcome.error || 'Could not update Owner Lock.' });
        return;
      }
      res.json({ bot: outcome.bot });
    }
  );

  app.post(
    '/api/client-portal/:botId/sync-local-state',
    requireClientPortalAccess,
    requireClientPinIfLocked,
    (req, res) => {
      const botId = String(req.params.botId);
      const body = (req.body || {}) as ClientBotPatchInput;
      const updated = clientBotManager.importLocalState(
        botId,
        {
          deviceMemoryOnly: typeof body.deviceMemoryOnly === 'boolean' ? body.deviceMemoryOnly : undefined,
          moderateAllGroups: body.moderateAllGroups,
          defaultModeration: body.defaultModeration,
          groupRules: body.groupRules,
          savedReplyEnabled: body.savedReplyEnabled,
          savedReplyMessage: body.savedReplyMessage,
          savedReplyCooldownMs: body.savedReplyCooldownMs,
          keywordReplies: body.keywordReplies,
        },
        'Phone Local Backup'
      );
      if (!updated) {
        res.status(404).json({ error: 'Client bot not found.' });
        return;
      }
      res.json({ bot: updated });
    }
  );

  app.get('/api/client-portal/:botId', requireClientPortalAccess, requireClientPinIfLocked, (req, res) => {
    const view = clientBotManager.getBotView(String(req.params.botId));
    if (!view) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: view });
  });

  app.patch('/api/client-portal/:botId', requireClientPortalAccess, requireClientPinIfLocked, (req, res) => {
    const body = (req.body || {}) as ClientBotPatchInput;
    const updated = clientBotManager.updateBot(
      String(req.params.botId),
      {
        deviceMemoryOnly: body.deviceMemoryOnly,
        moderateAllGroups: body.moderateAllGroups,
        defaultModeration: body.defaultModeration,
        groupRules: body.groupRules,
        upsertGroupRule: body.upsertGroupRule,
        removeGroupJid: body.removeGroupJid,
        savedReplyEnabled: body.savedReplyEnabled,
        savedReplyMessage: body.savedReplyMessage,
        savedReplyCooldownMs: body.savedReplyCooldownMs,
        keywordReplies: body.keywordReplies,
      },
      'Client Portal'
    );
    if (!updated) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: updated });
  });

  app.post('/api/client-portal/:botId/pair', requireClientPortalAccess, requireClientPinIfLocked, async (req, res) => {
    try {
      const bot = await clientBotManager.pairBot(
        String(req.params.botId),
        String(req.body?.phoneNumber || '')
      );
      res.json({ bot });
    } catch (err) {
      res.status(400).json({ error: (err as Error).message });
    }
  });

  app.post('/api/client-portal/:botId/disconnect', requireClientPortalAccess, requireClientPinIfLocked, (req, res) => {
    const bot = clientBotManager.disconnectBot(String(req.params.botId));
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot });
  });

  app.post('/api/client-portal/:botId/reset-session', requireClientPortalAccess, requireClientPinIfLocked, async (req, res) => {
    const bot = await clientBotManager.resetBotSession(String(req.params.botId));
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot });
  });

  app.get('/api/client-portal/:botId/groups', requireClientPortalAccess, requireClientPinIfLocked, async (req, res) => {
    const groups = await clientBotManager.fetchLiveGroups(String(req.params.botId));
    res.json({ groups });
  });

  app.post(
    '/api/client-portal/:botId/groups/:groupJid/reset-warnings',
    requireClientPortalAccess,
    requireClientPinIfLocked,
    (req, res) => {
      const bot = clientBotManager.resetGroupWarnings(
        String(req.params.botId),
        decodeURIComponent(String(req.params.groupJid)),
        req.body?.userKey ? String(req.body.userKey) : undefined
      );
      if (!bot) {
        res.status(404).json({ error: 'Client bot not found.' });
        return;
      }
      res.json({ bot });
    }
  );

  // Protect ALL other /api/* routes behind authenticated owner session token
  app.use('/api', (req, res, next) => {
    if (
      req.path.startsWith('/auth/') ||
      req.path.startsWith('/client-portal/') ||
      req.path === '/telegram/webhook' ||
      req.path === '/chrome/companion/poll' ||
      req.path === '/chrome/companion/report'
    ) {
      next();
      return;
    }
    requireOwnerAuth(req, res, next);
  });

  // Web Research, Lead Vault, Gmail OAuth + SMTP Profile + Resend/Brevo Email & Anti-Ban WhatsApp Outreach (Additive Module)
  outreachController = registerWebOutreachRoutes(app, {
    geminiPool,
    openRouterReader,
    tokenTelemetry,
    getBotConfig: () => botConfig,
    getSocket: () => currentSocket,
    getBotStatus: () => botStatus,
    sendTrackedMessage: (sock, jid, content) => sendTrackedMessage(sock, jid, content),
    pushLog,
    onLeadWhatsAppSent: ({ phoneDigits, jid, leadName }) => {
      upsertContactRecord({ id: jid, phoneNumber: phoneDigits, name: leadName });
    },
  });

  // Mobile Browser / PWA Offload Queue (Uses phone RAM & mobile data)
  registerMobileOffloadRoutes(app, mobileOffloadQueue, ({ url, emails, phones, title, snippet }) => {
    outreachController?.ingestExternalLead({
      name: title || url,
      sourceUrl: url,
      topic: 'Mobile PWA Offload',
      emails,
      phones,
      snippet: snippet || '',
    });
  });

  let telegramBotRef: TelegramBotController | null = null;
  const chromeBrowserAgent = new ChromeBrowserAgent({
    geminiPool,
    openRouterReader,
    tokenTelemetry,
    getOwnerName: () => botConfig.ownerName || 'Sir',
    notifyTelegramScreenshot: async (caption, jpegBase64) => {
      const ownerIds = getTelegramOwnerIds();
      const bot = telegramBotRef;
      if (!bot || ownerIds.length === 0 || !getTelegramBotToken()) return;
      if (jpegBase64) {
        await bot
          .sendPhotoBuffer(ownerIds[0], Buffer.from(jpegBase64, 'base64'), caption)
          .catch(() => bot.sendMessage(ownerIds[0], caption));
      } else {
        await bot.sendMessage(ownerIds[0], caption);
      }
    },
    pushLog,
  });

  // Autonomous Action Agent Engine ("Brain + Hands & Feet") & 5-Min Self-Healing Watchdog
  const agentLiveBridge: {
    checkAllAiProvidersLive?: () => Promise<Record<string, unknown>>;
    scanContactOrChat?: (params: {
      query: string;
      speakerA?: string;
      speakerB?: string;
      searchText?: string;
    }) => Promise<{
      found: boolean;
      chatId?: string;
      chatName?: string;
      phone?: string;
      kind?: string;
      totalMessages?: number;
      ownerMessages?: number;
      otherMessages?: number;
      speakers?: Array<{ name: string; count: number; percentage: number }>;
      sampleMessages?: Array<{ speaker: string; text: string; dhakaTime: string }>;
      links?: string[];
      amounts?: string[];
      phones?: string[];
      pairwiseSummary?: string;
      reason?: string;
    }>;
    listAllScannedChats?: () => Promise<{
      totalChats: number;
      privateChats: number;
      groupChats: number;
      totalMessages: number;
      topChats: Array<{ name: string; phone: string; kind: string; totalMessages: number }>;
    }>;
  } = {};

  autonomousAgentEngine = new AutonomousAgentEngine({
    geminiPool,
    openRouterReader,
    groqReader,
    huggingFaceReader,
    liquidControl: liquidControlEngine,
    tokenTelemetry,
    outreach: outreachController,
    offloadQueue: mobileOffloadQueue,
    getWatchdog: () => selfHealingWatchdog,
    getChromeAgent: () => chromeBrowserAgent,
    getBotConfig: () => botConfig,
    getBotStatus: () => botStatus,
    getMemoryRssMb: () => Math.round(process.memoryUsage().rss / (1024 * 1024)),
    getDirectoryContacts: () => collectDirectoryContacts(),
    getKnownGroups: () =>
      collectAllKnownGroupSummaries().map((g) => ({
        jid: g.jid,
        name: g.name,
        members: Object.values(knownGroupMembers[g.jid] || {}).map((m) => ({
          jid: m.jid,
          phone: m.phone,
          name: m.name,
        })),
      })),
    getRecentMemories: () =>
      Object.values(chatMemories)
        .sort((a, b) => Date.parse(b.updatedAt || '') - Date.parse(a.updatedAt || ''))
        .slice(0, 12),
    getUnreadNotes: () => inboxNotes.filter((n) => !n.resolved).slice(0, 12),
    getSelfPingStats: () => getRuntimeSelfPingSnapshot(),
    scanContactOrChat: async (params) => {
      if (!agentLiveBridge.scanContactOrChat) {
        return { found: false, reason: 'Scanner engine initializing.' };
      }
      return agentLiveBridge.scanContactOrChat(params);
    },
    listAllScannedChats: async () => {
      if (!agentLiveBridge.listAllScannedChats) {
        return { totalChats: 0, privateChats: 0, groupChats: 0, totalMessages: 0, topChats: [] };
      }
      return agentLiveBridge.listAllScannedChats();
    },
    checkAllAiProvidersLive: async () => {
      if (!agentLiveBridge.checkAllAiProvidersLive) {
        return { error: 'Provider health checker initializing.' };
      }
      return agentLiveBridge.checkAllAiProvidersLive();
    },
    dispatchDirectDm: async ({ targets, messageText, originalInstruction, autoContextCraft, strictLiteral }) =>
      executeDirectDmDispatch({
        targets,
        messageText,
        originalInstruction,
        autoContextCraft,
        strictLiteral,
        sourceLabel: 'agent',
      }),
    dispatchGroupMention: async ({ groupJid, groupName, members, messageText }) => {
      let deliveredLive = false;
      const mentionJids = members.map((m) => m.jid).filter(Boolean).slice(0, 20);
      if (currentSocket && botStatus === 'connected') {
        const sent = await sendTrackedMessage(
          currentSocket,
          groupJid,
          { text: messageText, mentions: mentionJids },
          { bypassHarnessApproval: true }
        );
        if (sent) {
          deliveredLive = true;
          dailyReplyCount += 1;
        }
      }
      return { deliveredLive, groupName, mentionedCount: mentionJids.length };
    },
    groupModerationAction: async (modParams) => executeGroupModerationAction(currentSocket, modParams),
    kickGroupMember: async ({ groupJid, groupName, targetPhoneOrName }) => {
      const r = await executeGroupModerationAction(currentSocket, {
        action: 'kick',
        groupJid,
        groupName,
        targetPhoneOrName,
      });
      return { ok: r.ok, kickedLabel: targetPhoneOrName, reason: r.message };
    },
    upsertContactPolicies: async (entries) => {
      const current = [...(botConfig.contactPolicies || [])];
      const nowIso = new Date().toISOString();
      for (const item of entries) {
        const pn = normalizePhoneForWa(item.phone || item.jid);
        const idx = current.findIndex(
          (c) => (item.jid && c.jid === item.jid) || (pn && normalizePhoneForWa(c.phone || c.jid).slice(-10) === pn.slice(-10))
        );
        if (item.mode === 'normal') {
          if (idx !== -1) current.splice(idx, 1);
          continue;
        }
        const nextEntry: ContactPolicyEntry = {
          id: idx !== -1 ? current[idx].id : sanitizeId(`cpol_${Date.now()}_${current.length}`),
          name: item.name || (pn ? `+${pn}` : 'Contact'),
          phone: pn,
          jid: item.jid || (pn ? `${pn}@s.whatsapp.net` : undefined),
          mode: item.mode,
          note: item.note || (idx !== -1 ? current[idx].note : undefined),
          updatedAt: nowIso,
        };
        if (idx !== -1) current[idx] = nextEntry;
        else current.unshift(nextEntry);
      }
      botConfig = normalizeConfig({ ...botConfig, contactPolicies: current.slice(0, 200), configUpdatedAt: nowIso });
      persistConfig(true);
      return botConfig.contactPolicies;
    },
    updateSystemSettings: async (patch) => {
      botConfig = normalizeConfig({ ...botConfig, ...(patch as Partial<BotConfig>), configUpdatedAt: new Date().toISOString() });
      persistConfig(true);
    },
    restoreBotConfig: async (snapshotConfig) => {
      botConfig = normalizeConfig({
        ...(snapshotConfig as Partial<BotConfig>),
        configUpdatedAt: new Date().toISOString(),
      });
      persistConfig(true);
    },
    sendOwnerSelfChatReport: async (text: string) => {
      if (!currentSocket || botStatus !== 'connected') return false;
      const myPn = normalizePhoneForWa(currentSocket.user?.id || currentPairingPhone);
      if (!myPn) return false;
      await sendTrackedMessage(currentSocket, `${myPn}@s.whatsapp.net`, { text });
      recordSelfChatTurn({ role: 'assistant', text, actionSummary: 'Scheduled Autonomous Agent Report' });
      return true;
    },
    enqueueApproval: (jid, contactName, draftText, reason, actionPayload) =>
      harnessSuite.enqueueApproval(jid, contactName, draftText, reason, actionPayload),
    getPendingApprovals: () => harnessSuite.getApprovals(),
    sendApprovalCard: async ({ approvalId, targetLabel, draftText, reason, actionPayload }) => {
      let item = approvalId
        ? harnessSuite.getApprovals().find((a) => a.id === approvalId && a.status === 'pending') || null
        : null;
      if (!item && targetLabel && draftText) {
        item = harnessSuite.enqueueApproval(
          'agent:manual_approval_card',
          targetLabel,
          draftText,
          reason || 'Owner approval card requested',
          actionPayload
        );
      }
      if (!item) {
        return {
          ok: false,
          cardSent: false,
          pollSent: false,
          message: 'No matching pending approval found and insufficient details to create one.',
        };
      }
      const dispatched = await dispatchWhatsAppApprovalCard(item);
      return {
        ok: dispatched.cardSent || dispatched.pollSent,
        approvalId: item.id,
        cardSent: dispatched.cardSent,
        pollSent: dispatched.pollSent,
        message:
          dispatched.cardSent || dispatched.pollSent
            ? `WhatsApp Approval Card sent to Self-Chat (${item.id}).`
            : `Approval ${item.id} queued, but WhatsApp Self-Chat is not connected right now.`,
      };
    },
    tryAcquireActionLock: (scope, key, ttlMs) =>
      adaptiveEngine.tryAcquireIdempotencyKey(scope, key, ttlMs),
    releaseActionLock: (scope, key) => adaptiveEngine.releaseIdempotencyKey(scope, key),
    getAlgoStatus: () => adaptiveEngine.getStatusSnapshot() as unknown as Record<string, unknown>,
    startConversationalMission: async (mParams) => {
      const res = await launchConversationalChatMission(mParams);
      return {
        ok: res.ok,
        missionId: res.missionId,
        summaryText: res.message,
        scannedTurnsCount: res.scannedTurns,
        bubblesSent: res.knockBubbles?.length ?? 0,
      };
    },
    manageConversationalMissions: async (mParams) => {
      const res = await manageConversationalMissionsAction(mParams);
      return {
        ok: res.ok,
        summaryText: res.message,
        missionsCount: chatMissionEngine.listMissions().length,
      };
    },
    resumeAndReplyChat: async (resumeParams) => {
      const r = await resumeChatPauseAndReply(resumeParams);
      return {
        ok: r.ok,
        unpausedCount: r.resumedCount,
        targetName: r.targetLabel,
        targetJid: r.targetJid,
        lastIncomingText: r.lastIncomingSms,
        draftedReply: r.replyPreview,
        deliveredLive: (r.sentCount || 0) > 0,
        message: r.message,
      };
    },
    resetSafeDefaults: async () => {
      const defaults = defaultConfig();
      const snapshotId = liquidControlEngine.captureSnapshot(
        botConfig as unknown as Record<string, unknown>,
        'Safe defaults reset (contacts/schedules/groups preserved)',
        ['Safe Defaults Reset']
      );
      const preserved = {
        contactPolicies: botConfig.contactPolicies,
        antilinkGroups: botConfig.antilinkGroups,
        groupAiGroups: botConfig.groupAiGroups,
        groupDirectives: botConfig.groupDirectives,
        storyAllowedContacts: botConfig.storyAllowedContacts,
        ownerName: botConfig.ownerName,
        ownerProfession: botConfig.ownerProfession,
        ownerLocation: botConfig.ownerLocation,
        ownerBio: botConfig.ownerBio,
        ownerBoundaries: botConfig.ownerBoundaries,
        strictLogicRules: botConfig.strictLogicRules,
      };
      botConfig = normalizeConfig({
        ...defaults,
        ...preserved,
        configUpdatedAt: new Date().toISOString(),
      });
      persistConfig(true);
      return {
        changedLabels: [
          'replyDelayMs',
          'cooldownMs',
          'groupCooldownMs',
          'humanTypingEnabled',
          'humanAutoPacingEnabled',
          'fastReplyMode',
          'agentModeEnabled',
          'agentMaxSteps',
          'agentRequireApproval',
          'dailyBriefingEnabled',
        ],
        snapshotId,
      };
    },
    generateAndSendImage: async ({ prompt, sendToSelfChat = true }) => {
      const cleanPrompt = String(prompt || '').trim().slice(0, 600);
      if (!cleanPrompt) {
        return { ok: false, provider: 'none', sentToSelfChat: false, message: 'Image prompt is empty.' };
      }
      const hfToken = String(process.env.HF_TOKEN || '')
        .trim()
        .replace(/^["'`“”‘’]+|["'`“”‘’]+$/g, '')
        .replace(/^bearer\s+/i, '')
        .replace(/[^\x21-\x7E]/g, '');
      let imgBuffer: Buffer | null = null;
      let provider = '';
      if (hfToken && !hfToken.startsWith('YOUR_')) {
        try {
          const hfResp = await fetch(
            'https://router.huggingface.co/hf-inference/models/black-forest-labs/FLUX.1-schnell',
            {
              method: 'POST',
              headers: {
                Authorization: `Bearer ${hfToken}`,
                'Content-Type': 'application/json',
              },
              body: JSON.stringify({ inputs: cleanPrompt }),
              signal: AbortSignal.timeout(25_000),
            }
          );
          if (hfResp.ok) {
            const arr = await hfResp.arrayBuffer();
            if (arr.byteLength > 1000) {
              imgBuffer = Buffer.from(arr);
              provider = 'HuggingFace FLUX.1-schnell';
            }
          }
        } catch {
          // fallback below
        }
      }
      if (!imgBuffer) {
        const seed = Math.floor(Math.random() * 999_999);
        const url = `https://image.pollinations.ai/prompt/${encodeURIComponent(cleanPrompt)}?width=1024&height=1024&nologo=true&seed=${seed}`;
        const resp = await fetch(url, {
          method: 'GET',
          signal: AbortSignal.timeout(25_000),
          headers: { 'User-Agent': 'WaNexus-Liquid-Agent/1.0' },
        });
        if (!resp.ok) {
          return {
            ok: false,
            provider: 'failed',
            sentToSelfChat: false,
            message: `Image generation HTTP ${resp.status}. Configure HF_TOKEN for FLUX.1-schnell.`,
          };
        }
        const buf = Buffer.from(await resp.arrayBuffer());
        if (buf.byteLength < 800) {
          return { ok: false, provider: 'failed', sentToSelfChat: false, message: 'Image response was empty.' };
        }
        imgBuffer = buf;
        provider = 'Pollinations Free AI';
      }
      let sent = false;
      if (sendToSelfChat && currentSocket && botStatus === 'connected') {
        const myPn = normalizePhoneForWa(currentSocket.user?.id || currentPairingPhone);
        if (myPn) {
          const selfJid = `${myPn}@s.whatsapp.net`;
          const caption = `🎨 *${provider}*\nPrompt: ${cleanPrompt.slice(0, 180)}`;
          recentSelfBotTextCache.set(`${selfJid}|${caption.slice(0, 80)}`, Date.now() + 25_000);
          const sentImg = await currentSocket.sendMessage(selfJid, {
            image: imgBuffer,
            caption,
          });
          const sentId = sentImg?.key?.id;
          if (sentId) {
            botSentMessageIds.add(sentId);
            if (botSentMessageIds.size > 500) {
              const first = botSentMessageIds.values().next().value;
              if (first) botSentMessageIds.delete(first);
            }
          }
          sent = true;
        }
      }
      return {
        ok: true,
        provider,
        sentToSelfChat: sent,
        message: sent
          ? `Image generated via ${provider} and sent to Self-Chat.`
          : `Image generated via ${provider} (WhatsApp not connected for Self-Chat send).`,
      };
    },
    onStepTrace: (trace) => {
      pushLog(
        'system',
        `Agent Step #${trace.stepNumber}`,
        `[${trace.riskLevel}] ${trace.toolName} (${trace.latencyMs}ms) -> ${trace.summary.slice(0, 90)}`,
        trace.outcome === 'ok' ? 'success' : 'error'
      );
    },
    pushLog,
  });
  autonomousAgentEngine.startScheduler();

  selfHealingWatchdog = new SelfHealingWatchdog({
    getMemoryRssMb: () => Math.round(process.memoryUsage().rss / (1024 * 1024)),
    pruneRuntimeCaches: () => pruneRuntimeCaches(),
    getBotStatus: () => botStatus,
    getConnectingDurationMs: () =>
      botStatus === 'connecting' && connectingStartedAtMs > 0 ? Date.now() - connectingStartedAtMs : 0,
    isManualDisconnect: () => manualDisconnect,
    hasRegisteredCreds: () => {
      try {
        const credsPath = path.join(AUTH_DIR, 'creds.json');
        if (!fs.existsSync(credsPath)) return false;
        const parsed = JSON.parse(fs.readFileSync(credsPath, 'utf8'));
        return Boolean(parsed?.registered);
      } catch {
        return false;
      }
    },
    tryRestoreCredsIfMissing: () => restoreCredsFromCloudIfMissing(),
    hasPendingReconnectTimer: () => Boolean(reconnectTimer),
    triggerWhatsAppReconnect: async () => {
      await startBaileysConnection(currentPairingPhone || undefined);
    },
    getInboundEventHealth: () => ({
      connectedAtMs: socketConnectedAtMs,
      lastInboundAtMs: lastInboundEventAtMs,
      inboundEventsCount,
      deafThresholdMs: 8 * 60 * 1000,
    }),
    probeSocketAlive: async () => {
      const sock = currentSocket;
      if (!sock || botStatus !== 'connected') return false;
      const wsAny = (sock as unknown as { ws?: { isOpen?: boolean; readyState?: number } }).ws;
      if (wsAny && (wsAny.isOpen === false || (typeof wsAny.readyState === 'number' && wsAny.readyState !== 1))) {
        return false;
      }
      try {
        await withTimeout(
          sock.query({
            tag: 'iq',
            attrs: { to: 's.whatsapp.net', type: 'get', xmlns: 'w:p' },
            content: [{ tag: 'ping', attrs: {} }],
          }),
          6_000,
          'WA socket ping probe'
        );
        lastInboundEventAtMs = Date.now();
        return true;
      } catch (err) {
        const msg = String((err as Error)?.message || '').toLowerCase();
        if (
          msg &&
          !msg.includes('timed out') &&
          !msg.includes('closed') &&
          !msg.includes('not open') &&
          !msg.includes('stream')
        ) {
          lastInboundEventAtMs = Date.now();
          return true;
        }
        return false;
      }
    },
    forceResetDeafSocket: async (reason) => {
      pushLog('system', 'Deaf-Session Guard', `Resetting silent socket: ${reason}`, 'info');
      clearPendingReadReceiptTimers();
      connectingStartedAtMs = 0;
      if (currentSocket) {
        try {
          currentSocket.end(undefined);
        } catch {
          // ignore
        }
        currentSocket = null;
      }
      botStatus = 'disconnected';
      await startBaileysConnection(currentPairingPhone || undefined);
    },
    healStuckQueuesAndAgents: () => {
      const actions: string[] = [];
      const offloadHealed = mobileOffloadQueue.pruneStuckJobs();
      if (offloadHealed > 0) actions.push(`Cleaned ${offloadHealed} stale mobile offload job(s)`);
      if (autonomousAgentEngine) {
        actions.push(...autonomousAgentEngine.healStuckRuns());
      }
      return actions;
    },
    verifyAndRepairJsonFiles: (files) => repairCorruptJsonFiles(files),
    pushLog,
  });
  selfHealingWatchdog.start();

  registerAutonomousAgentRoutes(app, autonomousAgentEngine, () => selfHealingWatchdog);

  const getLiquidAvailability = () => ({
    gemini: geminiPool.hasKeys(),
    openrouter: openRouterReader.hasKeys(),
    groq: groqReader.hasKeys(),
    huggingface: huggingFaceReader.hasKeys(),
  });

  const buildLiquidStatusPayload = () => ({
    ...liquidControlEngine.getStatusSnapshot(getLiquidAvailability()),
    agentConfig: {
      agentModeEnabled: botConfig.agentModeEnabled !== false,
      agentMaxSteps: botConfig.agentMaxSteps ?? 5,
      agentRequireApproval: botConfig.agentRequireApproval === true,
      dailyBriefingEnabled: botConfig.dailyBriefingEnabled !== false,
    },
    pendingApprovals: harnessSuite.getApprovals().filter((a) => a.status === 'pending').slice(0, 15),
    pendingApprovalsCount: harnessSuite.getApprovals().filter((a) => a.status === 'pending').length,
  });

  app.get('/api/liquid/status', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json(buildLiquidStatusPayload());
  });

  app.get('/api/liquid/briefing', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const slotInfo = getDhakaBriefingSlot();
    res.json({
      ok: true,
      briefing: buildLiquidBriefingText('manual'),
      dateKey: slotInfo.dateKey,
      slot: slotInfo.slot,
      dailyBriefingEnabled: botConfig.dailyBriefingEnabled !== false,
    });
  });

  app.get('/api/agent/status', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const snap = autonomousAgentEngine ? autonomousAgentEngine.getSnapshot() : null;
    res.json({
      agentConfig: {
        agentModeEnabled: botConfig.agentModeEnabled !== false,
        agentMaxSteps: botConfig.agentMaxSteps ?? 5,
        agentRequireApproval: botConfig.agentRequireApproval === true,
      },
      latestRun: snap?.runs?.[0] || null,
      runsCount: snap?.runs?.length || 0,
      schedulesCount: snap?.schedules?.length || 0,
      pendingApprovals: harnessSuite.getApprovals().filter((a) => a.status === 'pending').slice(0, 15),
      pendingApprovalsCount: harnessSuite.getApprovals().filter((a) => a.status === 'pending').length,
    });
  });

  app.post('/api/liquid/rollback', requireOwnerAuth, (req, res) => {
    const snapshotId =
      typeof req.body?.snapshotId === 'string' ? req.body.snapshotId.trim() : '';
    const restored = snapshotId
      ? liquidControlEngine.rollbackTo(snapshotId)
      : liquidControlEngine.rollbackLast();
    if (!restored) {
      res.status(404).json({
        ok: false,
        error: 'কোনো রোলব্যাক স্ন্যাপশট পাওয়া যায়নি।',
        liquidStatus: liquidControlEngine.getStatusSnapshot(getLiquidAvailability()),
      });
      return;
    }
    botConfig = normalizeConfig({
      ...(restored.config as Partial<BotConfig>),
      configUpdatedAt: new Date().toISOString(),
    });
    persistConfig(true);
    liquidControlEngine.recordAudit({
      source: 'dashboard',
      goal: snapshotId ? `Restore snapshot ${snapshotId}` : 'Undo last change',
      providerUsed: 'zero_token',
      modelUsed: 'snapshot_rollback',
      latencyMs: 1,
      toolsUsed: ['rollback_settings'],
      snapshotId: restored.snapshot.id,
      status: 'completed',
      summary: `Restored: ${restored.snapshot.reason}`,
    });
    res.json({
      ok: true,
      restored: restored.snapshot,
      config: botConfig,
      liquidStatus: buildLiquidStatusPayload(),
    });
  });

  app.post('/api/liquid/command', requireOwnerAuth, async (req, res) => {
    const goal = String(req.body?.goal || '').trim();
    if (!goal || goal.length < 2) {
      res.status(400).json({ ok: false, error: 'দয়া করে একটি কমান্ড বা নির্দেশনা লিখুন।' });
      return;
    }
    if (!autonomousAgentEngine) {
      res.status(503).json({ ok: false, error: 'Dynamic Liquid Engine এখনো প্রস্তুত নয়।' });
      return;
    }
    const source = req.body?.source === 'self_chat' ? 'self_chat' : 'dashboard';
    const dryRun = Boolean(req.body?.dryRun);
    const run = await autonomousAgentEngine.executeMission({ goal, source, dryRun });
    res.json({
      ok: run.status === 'completed',
      run,
      liquidStatus: buildLiquidStatusPayload(),
    });
  });

  app.post('/api/liquid/approvals/:id/resolve', requireOwnerAuth, async (req, res) => {
    const id = String(req.params.id || '').trim();
    const approve = Boolean(req.body?.approve);
    const outcome = await resolveApprovalDecision(id, approve, 'dashboard');
    if (!outcome.approval) {
      res.status(404).json({ ok: false, error: 'অ্যাপ্রুভাল আইটেম পাওয়া যায়নি বা আগেই প্রক্রিয়া সম্পন্ন হয়েছে।' });
      return;
    }
    res.json({
      ok: true,
      approval: outcome.approval,
      delivered: outcome.delivered,
      executionOk: outcome.executionOk,
      executionSummary: outcome.executionSummary,
      liquidStatus: buildLiquidStatusPayload(),
    });
  });

  // Automatically push interactive WhatsApp Approval Card + 1-Tap Poll to Self-Chat whenever Queue 101 holds an action
  harnessSuite.setOnApprovalQueued((item) => {
    void dispatchWhatsAppApprovalCard(item);
  });

  registerHarnessRoutes(app, harnessSuite, {
    sendText: async (jid: string, text: string) => {
      if (!currentSocket || botStatus !== 'connected') return false;
      const sent = await sendTrackedMessage(currentSocket, jid, { text }, { bypassHarnessApproval: true });
      return Boolean(sent);
    },
    executeApprovedAction: async (toolName: string, args: Record<string, unknown>) => {
      if (!autonomousAgentEngine) {
        return { ok: false, summary: 'Autonomous Agent engine is not ready.' };
      }
      return autonomousAgentEngine.executeApprovedToolAction(toolName, args);
    },
    pushLog,
  });

  app.get('/api/realtime-hub/status', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ...realtimeHub.getStatusSnapshot(),
      replyDelayMs: botConfig.replyDelayMs || 0,
      dmReactionEnabled: botConfig.dmReactionEnabled !== false,
    });
  });

  app.post('/api/realtime-hub/schedules', requireOwnerAuth, (req, res) => {
    const body = (req.body || {}) as {
      targetJid?: string;
      targetName?: string;
      messageText?: string;
      timeText?: string;
      scheduledAtMs?: number;
      recurrence?: 'once' | 'daily';
    };
    const msgText = String(body.messageText || '').trim();
    const rawTarget = String(body.targetJid || '').trim();
    if (!rawTarget || !msgText) {
      res.status(400).json({ error: 'targetJid and messageText are required.' });
      return;
    }
    const targetJid = rawTarget.includes('@') ? rawTarget : `${normalizePhoneForWa(rawTarget)}@s.whatsapp.net`;
    const parsedTime: { tsMs: number; recurrence: 'once' | 'daily' } | null =
      typeof body.scheduledAtMs === 'number' && Number.isFinite(body.scheduledAtMs)
        ? { tsMs: body.scheduledAtMs, recurrence: body.recurrence === 'daily' ? 'daily' : 'once' }
        : parseDhakaScheduleTimestamp(String(body.timeText || ''));
    if (!parsedTime) {
      res.status(400).json({ error: 'Provide scheduledAtMs or a valid Dhaka timeText.' });
      return;
    }
    const item = realtimeHub.createScheduledMessage({
      targetJid,
      targetName: String(body.targetName || targetJid.split('@')[0]),
      messageText: msgText,
      scheduledAtMs: parsedTime.tsMs,
      recurrence: parsedTime.recurrence,
    });
    res.json({ ok: true, schedule: item, formattedDhaka: formatDhakaDateTime(item.scheduledAtMs) });
  });

  app.delete('/api/realtime-hub/schedules/:id', requireOwnerAuth, (req, res) => {
    const cancelled = realtimeHub.cancelScheduledMessage(String(req.params.id || ''));
    res.json({ ok: true, cancelled });
  });

  // Adaptive Self-Learning Style Memory & Decision Audit Endpoints (Owner Only)
  app.get('/api/learning/status', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      styleLearningEnabled: botConfig.styleLearningEnabled !== false,
      smartEscalationEnabled: botConfig.smartEscalationEnabled !== false,
      ...adaptiveEngine.getStatusSnapshot(),
    });
  });

  app.get('/api/learning/audits', requireOwnerAuth, async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const limit = Math.max(1, Math.min(200, Number(req.query?.limit || 40)));
    const localAudits = adaptiveEngine.getAuditLogs(limit);
    const pgAudits =
      localAudits.length === 0 && isPostgresConfigured()
        ? await pgLoadRecentDecisionAudits(activeCloudOwnerId, limit).catch(() => [])
        : [];
    res.json({ ok: true, audits: localAudits.length > 0 ? localAudits : pgAudits });
  });

  app.post('/api/learning/correction', requireOwnerAuth, (req, res) => {
    const body = (req.body || {}) as {
      scope?: 'global' | 'contact';
      contactJid?: string;
      contactLabel?: string;
      badExample?: string;
      preferredStyle?: string;
    };
    const pref = String(body.preferredStyle || '').trim();
    if (!pref) {
      res.status(400).json({ error: 'preferredStyle is required.' });
      return;
    }
    const rule = adaptiveEngine.addCorrectionRule({
      scope: body.scope === 'contact' && body.contactJid ? 'contact' : 'global',
      chatId: body.contactJid ? body.contactJid.replace(/[^a-zA-Z0-9._@-]/g, '_').slice(0, 96) : undefined,
      contactLabel: body.contactLabel ? String(body.contactLabel).slice(0, 60) : undefined,
      source: 'self_chat_explicit',
      badExample: String(body.badExample || ''),
      preferredStyle: pref,
    });
    res.json({ ok: true, rule });
  });

  app.post('/api/learning/contact-persona', requireOwnerAuth, (req, res) => {
    const body = (req.body || {}) as {
      contactJid?: string;
      displayName?: string;
      relationshipTier?: RelationshipTier;
      preferredPronoun?: PronounRegister;
      customOwnerNote?: string;
    };
    if (!body.contactJid) {
      res.status(400).json({ error: 'contactJid is required.' });
      return;
    }
    const card = adaptiveEngine.setContactPersonaOverride({
      contactJid: String(body.contactJid),
      displayName: body.displayName,
      relationshipTier: body.relationshipTier,
      preferredPronoun: body.preferredPronoun,
      customOwnerNote: body.customOwnerNote,
    });
    res.json({ ok: true, card });
  });

  app.post('/api/learning/reset', requireOwnerAuth, (req, res) => {
    const targetChatId = req.body?.contactJid ? String(req.body.contactJid) : undefined;
    const message = adaptiveEngine.resetLearningProfile(targetChatId);
    res.json({ ok: true, message });
  });

  // 4-Layer Cognitive Memory, Bi-Temporal Facts & Background Reflection Endpoints (Owner Only)
  app.get('/api/cognitive/status', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      conditionalVisionEnabled: botConfig.conditionalVisionEnabled !== false,
      cognitiveReflectionEnabled: botConfig.cognitiveReflectionEnabled !== false,
      visionAnalysesCount,
      visionLastLatencyMs,
      ...cognitiveEngine.getStatusSnapshot(),
      contacts: cognitiveEngine.listTrackedContactSnapshots(30),
      openEpisodesList: cognitiveEngine.listOpenEpisodesGlobal(25),
    });
  });

  app.get('/api/cognitive/briefing', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      briefing: buildDailyOwnerBriefingText(),
      generatedAt: new Date().toISOString(),
    });
  });

  app.get('/api/cognitive/contact/:jid', requireOwnerAuth, (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const jid = decodeURIComponent(String(req.params.jid || '')).trim();
    if (!jid) {
      res.status(400).json({ error: 'contact jid is required.' });
      return;
    }
    res.json({
      ok: true,
      ...cognitiveEngine.getContactMemorySnapshot(jid),
    });
  });

  app.post('/api/cognitive/reflect', requireOwnerAuth, (_req, res) => {
    const result = cognitiveEngine.runReflectionSweep(
      Object.values(chatMemories).map((m) => ({
        contactJid: m.contactJid,
        contactName: m.contactName,
        turns: m.turns || [],
      }))
    );
    res.json({ ok: true, result });
  });

  app.post('/api/cognitive/resolve-episode', requireOwnerAuth, (req, res) => {
    const episodeId = String(req.body?.episodeId || '').trim();
    if (!episodeId) {
      res.status(400).json({ error: 'episodeId is required.' });
      return;
    }
    const resolved = cognitiveEngine.resolveEpisode(episodeId);
    res.json({ ok: true, resolved });
  });

  // Conversational Knock & Goal-Pursuit Missions API (Owner Only)
  app.get('/api/chat-missions', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      microBurstReplyEnabled: botConfig.microBurstReplyEnabled !== false,
      missions: chatMissionEngine.listMissions(),
    });
  });

  app.post('/api/chat-missions/start', requireOwnerAuth, async (req, res) => {
    try {
      const body = (req.body || {}) as {
        targetPhoneOrNameOrGroup?: string;
        goal?: string;
        scope?: 'auto' | 'dm' | 'group_funnel';
        channelUrl?: string;
        archetype?: ChatMissionArchetype;
        languageStyle?: MissionLanguageStyle;
        microBurstEnabled?: boolean;
        autoDmWarmResponders?: boolean;
      };
      const result = await launchConversationalChatMission({
        targetPhoneOrNameOrGroup: String(body.targetPhoneOrNameOrGroup || ''),
        goal: String(body.goal || ''),
        scope: body.scope || 'auto',
        channelUrl: body.channelUrl ? String(body.channelUrl) : undefined,
        archetype: body.archetype,
        languageStyle: body.languageStyle,
        microBurstEnabled: body.microBurstEnabled,
        autoDmWarmResponders: body.autoDmWarmResponders,
      });
      res.status(result.ok ? 200 : 400).json({
        ...result,
        missions: chatMissionEngine.listMissions(),
      });
    } catch (err) {
      res.status(500).json({ ok: false, error: (err as Error).message || 'Could not start mission.' });
    }
  });

  app.post('/api/chat-missions/:id/status', requireOwnerAuth, (req, res) => {
    const id = String(req.params.id || '').trim();
    const rawStatus = String(req.body?.status || '').trim();
    if (!['active', 'paused', 'completed', 'stopped_by_target'].includes(rawStatus)) {
      res.status(400).json({ ok: false, error: 'Invalid mission status.' });
      return;
    }
    const updated = chatMissionEngine.updateMissionStatus(
      id,
      rawStatus as ChatMissionStatus,
      req.body?.note ? String(req.body.note).slice(0, 200) : 'Updated from Dashboard'
    );
    if (!updated) {
      res.status(404).json({ ok: false, error: 'Mission not found.' });
      return;
    }
    res.json({ ok: true, mission: updated, missions: chatMissionEngine.listMissions() });
  });

  app.delete('/api/chat-missions/:id', requireOwnerAuth, (req, res) => {
    const id = String(req.params.id || '').trim();
    const deleted = chatMissionEngine.deleteMission(id);
    if (!deleted) {
      res.status(404).json({ ok: false, error: 'Mission not found.' });
      return;
    }
    res.json({ ok: true, missions: chatMissionEngine.listMissions() });
  });

  const telegramBotController = new TelegramBotController({
    geminiPool,
    openRouterReader,
    tokenTelemetry,
    outreach: outreachController,
    getAutonomousAgent: () => autonomousAgentEngine,
    getChromeAgent: () => chromeBrowserAgent,
    getOwnerName: () => botConfig.ownerName || 'Sir',
    getBotConfig: () => botConfig as unknown as Record<string, unknown> & typeof botConfig,
    updateBotConfig: async (patch) => {
      botConfig = normalizeConfig({
        ...botConfig,
        ...(patch as Partial<BotConfig>),
        configUpdatedAt: new Date().toISOString(),
      });
      persistConfig(true);
    },
    getMemoryRssMb: () => Math.round(process.memoryUsage().rss / (1024 * 1024)),
    pushLog,
  });
  telegramBotRef = telegramBotController;
  registerTelegramRoutes(app, telegramBotController, requireOwnerAuth);
  registerChromeRoutes(app, chromeBrowserAgent, requireOwnerAuth);

  // Owner Multi-Number Client Bot Management Endpoints (Unlimited Zero-AI Client Slots)
  app.get('/api/client-bots', (_req, res) => {
    res.json({
      bots: clientBotManager.listBots().map((b) => clientBotManager.sanitizeForMasterView(b)),
      summary: clientBotManager.getSummaryCounts(),
    });
  });

  app.post('/api/client-bots', (req, res) => {
    const clientName = String(req.body?.clientName || '').trim();
    if (!clientName) {
      res.status(400).json({ error: 'Client bot name is required.' });
      return;
    }
    const bot = clientBotManager.createBot({
      clientName,
      phoneNumber: req.body?.phoneNumber ? String(req.body.phoneNumber) : '',
      moderateAllGroups: req.body?.moderateAllGroups !== false,
      savedReplyEnabled: Boolean(req.body?.savedReplyEnabled),
      savedReplyMessage: req.body?.savedReplyMessage ? String(req.body.savedReplyMessage) : undefined,
    });
    res.status(201).json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.patch('/api/client-bots/:botId', (req, res) => {
    const botId = String(req.params.botId);
    const existing = clientBotManager.getBotView(botId);
    if (!existing) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    const body = (req.body || {}) as ClientBotPatchInput;
    if (existing.ownerLocked) {
      const allowedKeysWhenLocked = new Set(['active', 'clientName']);
      const attemptedKeys = Object.keys(body).filter((k) => (body as Record<string, unknown>)[k] !== undefined);
      const hasDisallowed = attemptedKeys.some((k) => !allowedKeysWhenLocked.has(k));
      if (hasDisallowed) {
        res.status(403).json({
          error: 'এই ক্লায়েন্ট বটটি Owner-Locked। মাস্টার প্যানেল থেকে শুধু Active/Suspend, Pair, বা Remove করা যাবে।',
          code: 'OWNER_LOCKED',
        });
        return;
      }
    }
    const bot = clientBotManager.updateBot(botId, body, 'Owner');
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.post('/api/client-bots/:botId/pair', async (req, res) => {
    try {
      const bot = await clientBotManager.pairBot(
        String(req.params.botId),
        String(req.body?.phoneNumber || '')
      );
      res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
    } catch (err) {
      res.status(400).json({ error: (err as Error).message });
    }
  });

  app.post('/api/client-bots/:botId/disconnect', (req, res) => {
    const bot = clientBotManager.disconnectBot(String(req.params.botId));
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.post('/api/client-bots/:botId/reset-session', async (req, res) => {
    const bot = await clientBotManager.resetBotSession(String(req.params.botId));
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.post('/api/client-bots/:botId/rotate-key', (req, res) => {
    const existing = clientBotManager.getBotView(String(req.params.botId));
    if (!existing) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    if (existing.ownerLocked) {
      res.status(403).json({ error: 'Owner-Locked অবস্থায় Client Portal Key পরিবর্তন করা যাবে না।', code: 'OWNER_LOCKED' });
      return;
    }
    const bot = clientBotManager.rotateAccessKey(String(req.params.botId));
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.delete('/api/client-bots/:botId', async (req, res) => {
    const deleted = await clientBotManager.deleteBot(String(req.params.botId));
    if (!deleted) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ ok: true });
  });

  app.get('/api/client-bots/:botId/groups', async (req, res) => {
    const groups = await clientBotManager.fetchLiveGroups(String(req.params.botId));
    res.json({ groups });
  });

  app.post('/api/client-bots/:botId/groups/:groupJid/reset-warnings', (req, res) => {
    const existing = clientBotManager.getBotView(String(req.params.botId));
    if (!existing) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    if (existing.ownerLocked) {
      res.status(403).json({ error: 'Owner-Locked বটের ওয়ার্নিং শুধু ক্লায়েন্ট পোর্টাল থেকে রিসেট করা যাবে।', code: 'OWNER_LOCKED' });
      return;
    }
    const bot = clientBotManager.resetGroupWarnings(
      String(req.params.botId),
      decodeURIComponent(String(req.params.groupJid)),
      req.body?.userKey ? String(req.body.userKey) : undefined
    );
    if (!bot) {
      res.status(404).json({ error: 'Client bot not found.' });
      return;
    }
    res.json({ bot: clientBotManager.sanitizeForMasterView(bot) });
  });

  app.get('/api/security/stats', (_req, res) => {
    res.json({
      ownerEmail: OWNER_EMAIL,
      pinConfigured: isPinConfigured(),
      envPinActive: Boolean(process.env.DASHBOARD_PIN?.trim()),
      dailyReplyStats: getDailyReplyStats(),
      activeTakeovers: getActiveTakeovers(),
      humanTypingEnabled: botConfig.humanTypingEnabled,
      dailyReplyLimit: botConfig.dailyReplyLimit,
      markOnlineOnConnect: false,
      humanPacing: {
        autoPacingEnabled: botConfig.humanAutoPacingEnabled !== false,
        burstDebounceEnabled: botConfig.burstDebounceEnabled !== false,
        pendingBurstsCount: dmBurstDebouncer.size(),
      },
      antiBanGuards: buildAntiBanGuardsSnapshot(),
      adaptiveLearning: buildAdaptiveLearningSummary(),
      cognitiveMemory: buildCognitiveMemorySummary(),
    });
  });

  app.post('/api/security/pin', (req, res) => {
    try {
      const action = String(req.body?.action || 'set');
      if (action === 'clear') {
        clearCustomDashboardPin();
        const pinSync = exportSecurityPinForCloud();
        void adminSaveDocument('bot_settings', 'security_pin', pinSync);
        void pgSaveSessionBackup('security_pin', activeCloudOwnerId, '', pinSync);
        pushLog('system', OWNER_EMAIL, 'Removed custom 2FA dashboard PIN.', 'info');
        res.json({ pinConfigured: isPinConfigured() });
        return;
      }
      const newPin = String(req.body?.pin || '');
      setCustomDashboardPin(newPin);
      const pinSync = exportSecurityPinForCloud();
      void adminSaveDocument('bot_settings', 'security_pin', pinSync);
      void pgSaveSessionBackup('security_pin', activeCloudOwnerId, '', pinSync);
      pushLog('system', OWNER_EMAIL, 'Updated dashboard 2FA Security PIN.', 'success');
      res.json({ pinConfigured: isPinConfigured() });
    } catch (err) {
      res.status(400).json({ error: (err as Error).message });
    }
  });

  app.post('/api/security/resume-takeover', async (req, res) => {
    const jid = String(req.body?.jid || '').trim();
    const replyToLastSms = Boolean(req.body?.replyToLastSms);
    const instruction = req.body?.instruction ? String(req.body.instruction) : undefined;

    if (replyToLastSms) {
      const resumeResult = await resumeChatPauseAndReply({
        targetPhoneOrName: jid || undefined,
        instruction,
        replyToLastSms: true,
        bypassApproval: true,
      });
      res.json({ activeTakeovers: getActiveTakeovers(), resumeResult });
      return;
    }

    if (jid) {
      const targetSfx = normalizePhoneForWa(jid).slice(-10);
      for (const k of [...ownerTakeoverUntil.keys()]) {
        if (k === jid || sanitizeId(k) === sanitizeId(jid) || (targetSfx.length >= 7 && normalizePhoneForWa(k).slice(-10) === targetSfx)) {
          ownerTakeoverUntil.delete(k);
        }
      }
      pushLog('autoreply', extractDigits(jid) || jid, 'Owner manually resumed AI auto-reply.', 'info');
    } else {
      ownerTakeoverUntil.clear();
      pushLog('autoreply', 'Owner', 'Resumed AI auto-reply across all paused chats.', 'info');
    }
    res.json({ activeTakeovers: getActiveTakeovers() });
  });

  app.get('/api/system/env-status', (_req, res) => {
    const isSet = (name: string) => {
      const val = String(process.env[name] || '').trim();
      return Boolean(
        val &&
          val !== 'MY_GEMINI_API_KEY' &&
          val !== 'MY_APP_URL' &&
          !val.startsWith('YOUR_')
      );
    };

    const geminiStats = geminiPool.getStats();
    const openRouterStats = openRouterReader.getStats();

    res.json({
      runtime: {
        platform: process.platform,
        isTermux: Boolean(
          process.env.TERMUX_VERSION || (process.env.PREFIX || '').includes('com.termux')
        ),
        isVercel: Boolean(process.env.VERCEL),
        isNetlify: Boolean(process.env.NETLIFY),
        isRender: Boolean(process.env.RENDER || process.env.RENDER_EXTERNAL_URL),
        nodeVersion: process.version,
        port: PORT,
        nodeEnv: process.env.NODE_ENV || 'development',
        memoryMb: Math.round(process.memoryUsage().rss / (1024 * 1024)),
        uptimeSec: Math.round(process.uptime()),
        selfPingEnabled: selfPingEngine ? selfPingEngine.isEnabled() : process.env.ENABLE_SELF_PING !== 'false',
        selfPingIntervalMs: selfPingEngine ? selfPingEngine.getSnapshot().intervalMs : botConfig.selfPingIntervalMs || 150_000,
        selfPingTargetUrl: selfPingEngine ? selfPingEngine.getSnapshot().targetUrl : '',
        selfPingIsExternal: selfPingEngine ? selfPingEngine.getSnapshot().isExternalTarget : false,
        ownerEmail: OWNER_EMAIL,
        telegramBotConfigured: Boolean(getTelegramBotToken()),
      },
      geminiKeysCount: geminiStats.configuredKeysCount,
      openRouterKeysCount: openRouterStats.configuredKeysCount,
      groqKeysCount: groqReader.getConfiguredKeysCount(),
      huggingFaceKeysCount: huggingFaceReader.getConfiguredKeysCount(),
      firestore: getFirestoreAdminDiagnostics(),
      envItems: [
        {
          key: 'TELEGRAM_BOT_TOKEN',
          category: 'Telegram 24/7',
          configured: Boolean(getTelegramBotToken()),
          detail: Boolean(getTelegramBotToken()) ? 'Bot token active' : 'Optional (@BotFather token)',
        },
        {
          key: 'TELEGRAM_OWNER_ID',
          category: 'Telegram 24/7',
          configured: getTelegramOwnerIds().length > 0,
          detail: getTelegramOwnerIds().length > 0 ? `${getTelegramOwnerIds().length} owner ID(s)` : 'Optional Telegram Owner ID',
        },
        {
          key: 'GEMINI_API_KEY_1..5',
          category: 'AI Brain',
          configured: geminiStats.configuredKeysCount > 0,
          detail: `${geminiStats.configuredKeysCount} key slot(s) active`,
        },
        {
          key: 'GROQ_API_KEY',
          category: 'AI Brain & Whisper',
          configured: groqReader.hasKeys(),
          detail: groqReader.hasKeys()
            ? `${groqReader.getConfiguredKeysCount()} key(s) · ${groqReader.getStats().discoveredModelsCount} auto open-source model(s) + Whisper`
            : 'Optional (Groq open-source LPU — add GROQ_API_KEY in Render Secrets)',
        },
        {
          key: 'OPENROUTER_API_KEY',
          category: 'AI Brain',
          configured: openRouterStats.configuredKeysCount > 0,
          detail: `${openRouterStats.configuredKeysCount} key(s) active`,
        },
        {
          key: 'HF_TOKEN',
          category: 'AI Brain & Image Gen',
          configured: huggingFaceReader.hasKeys() || isSet('HF_TOKEN'),
          detail: huggingFaceReader.hasKeys()
            ? `${huggingFaceReader.getConfiguredKeysCount()} token(s) · ${huggingFaceReader.getStats().discoveredModelsCount} auto LLM(s) + FLUX.1-schnell`
            : 'Optional (add HF_TOKEN in Render Secrets for auto LLM router + FLUX)',
        },
        {
          key: 'DATABASE_URL',
          category: 'Database',
          configured: isPostgresConfigured(),
          detail: (() => {
            if (!isPostgresConfigured()) return 'Optional Neon/Render Postgres';
            const pgStatus = getPostgresStatus();
            return pgStatus.connected
              ? 'PostgreSQL Connected'
              : pgStatus.lastError
                ? `Configured (error: ${pgStatus.lastError.slice(0, 60)})`
                : 'Configured (connecting on demand)';
          })(),
        },
        {
          key: 'FIREBASE_SERVICE_ACCOUNT_JSON',
          category: 'Database',
          configured: isSet('FIREBASE_SERVICE_ACCOUNT_JSON'),
          detail: getFirestoreAdminDiagnostics().mode,
        },
        {
          key: 'TAVILY_API_KEY',
          category: 'Web Search',
          configured: isSet('TAVILY_API_KEY'),
          detail: isSet('TAVILY_API_KEY') ? 'Configured' : 'Optional (DuckDuckGo active)',
        },
        {
          key: 'SERPER_API_KEY',
          category: 'Web Search',
          configured: isSet('SERPER_API_KEY'),
          detail: isSet('SERPER_API_KEY') ? 'Configured' : 'Optional',
        },
        {
          key: 'CHROME_WS_ENDPOINT',
          category: 'Chrome Hands',
          configured: isSet('CHROME_WS_ENDPOINT') || chromeBrowserAgent.getActiveBackendMode() !== 'unconfigured',
          detail: `Mode: ${chromeBrowserAgent.getActiveBackendMode()}`,
        },
        {
          key: 'OWNER_EMAIL',
          category: 'Security',
          configured: isSet('OWNER_EMAIL'),
          detail: OWNER_EMAIL,
        },
        {
          key: 'DASHBOARD_PIN',
          category: 'Security',
          configured: isPinConfigured(),
          detail: isSet('DASHBOARD_PIN')
            ? 'Set via Env'
            : isPinConfigured()
              ? 'Set in Dashboard'
              : 'Not Set',
        },
        {
          key: 'RESEND_API_KEY',
          category: 'Email API',
          configured: isSet('RESEND_API_KEY'),
          detail: isSet('RESEND_API_KEY') ? 'Configured' : 'Optional',
        },
        {
          key: 'BREVO_API_KEY',
          category: 'Email API',
          configured: isSet('BREVO_API_KEY'),
          detail: isSet('BREVO_API_KEY') ? 'Configured' : 'Optional',
        },
        {
          key: 'ENABLE_SELF_PING',
          category: 'Uptime',
          configured: selfPingEngine ? selfPingEngine.isEnabled() : process.env.ENABLE_SELF_PING !== 'false',
          detail: (() => {
            const snap = selfPingEngine?.getSnapshot();
            if (!snap) return process.env.ENABLE_SELF_PING !== 'false' ? 'ON (Every 2.5m)' : 'Disabled';
            if (!snap.enabled) return snap.envDisabled ? 'Disabled by Env' : 'Paused in Dashboard';
            const sec = Math.round(snap.intervalMs / 1000);
            const label = sec >= 60 ? `${Number((sec / 60).toFixed(1))}m` : `${sec}s`;
            return `ON (Every ${label} · ${snap.isExternalTarget ? 'External URL' : 'Loopback'})`;
          })(),
        },
      ],
    });
  });

  const runLiveAiProvidersHealthCheck = async () => {
    const testGeminiLive = async () => {
      const started = Date.now();
      const stats = geminiPool.getStats();
      if (!geminiPool.hasKeys()) {
        return {
          ok: false,
          providerId: 'gemini' as const,
          displayName: 'Google Gemini Pool',
          configuredKeysCount: 0,
          activeKeySlot: 0,
          testedModel: 'gemini-3.1-flash-lite',
          latencyMs: Date.now() - started,
          error: 'No GEMINI_API_KEY configured in environment secrets.',
        };
      }
      try {
        const { keySlot } = await geminiPool.executeWithRotation(
          async (client) =>
            withTimeout(
              client.models.generateContent({
                model: 'gemini-3.1-flash-lite',
                contents: 'Health ping. Reply strictly with: OK',
              }),
              7_000,
              'Gemini health ping'
            ),
          undefined,
          { maxTotalMs: 8_000, channel: 'lite' }
        );
        return {
          ok: true,
          providerId: 'gemini' as const,
          displayName: 'Google Gemini Pool',
          configuredKeysCount: stats.configuredKeysCount,
          activeKeySlot: keySlot,
          testedModel: 'gemini-3.1-flash-lite',
          latencyMs: Date.now() - started,
        };
      } catch (err) {
        return {
          ok: false,
          providerId: 'gemini' as const,
          displayName: 'Google Gemini Pool',
          configuredKeysCount: stats.configuredKeysCount,
          activeKeySlot: stats.activeKeySlot,
          testedModel: 'gemini-3.1-flash-lite',
          latencyMs: Date.now() - started,
          error: (err as Error).message.slice(0, 260),
        };
      }
    };

    const [geminiHealth, groqHealth, openRouterHealth, hfHealth] = await Promise.all([
      testGeminiLive(),
      groqReader.testHealth(),
      openRouterReader.testHealth(),
      huggingFaceReader.testHealth(),
    ]);
    return {
      testedAt: new Date().toISOString(),
      gemini: geminiHealth,
      groq: groqHealth,
      openRouter: openRouterHealth,
      huggingFace: hfHealth,
      stats: {
        gemini: geminiPool.getStats(),
        groq: groqReader.getStats(),
        openRouter: openRouterReader.getStats(),
        huggingFace: huggingFaceReader.getStats(),
      },
    };
  };
  agentLiveBridge.checkAllAiProvidersLive = runLiveAiProvidersHealthCheck;

  app.post('/api/ai/test-providers', requireOwnerAuth, async (_req, res) => {
    res.json(await runLiveAiProvidersHealthCheck());
  });

  app.get('/api/bot/status', (_req, res) => {
    const sessionExists = fs.existsSync(path.join(AUTH_DIR, 'creds.json'));
    const { mode: firestoreAdminMode } = getAdminFirestore();
    const dailyStats = getDailyReplyStats();
    const geminiStats = geminiPool.getStats();
    const openRouterStats = openRouterReader.getStats();
    const groqStats = groqReader.getStats();
    const huggingFaceStats = huggingFaceReader.getStats();
    void tokenTelemetry.maybeRefreshOpenRouterKeyMeta(openRouterReader.getPrimaryKey());
    const tokenTelemetrySnapshot = tokenTelemetry.getSnapshot({
      whatsappUsedToday: dailyStats.count,
      whatsappDailyLimit: dailyStats.limit,
      configuredGeminiKeys: geminiStats.configuredKeysCount,
      geminiSlotCooldowns: geminiPool.getSlotCooldownStats(),
      openRouterConfiguredKeys: openRouterStats.configuredKeysCount,
      openRouterFreeModelsCount: openRouterStats.dynamicPool?.discoveredFreeModelsCount || 0,
      openRouterActiveModel:
        openRouterStats.dynamicPool?.activeFreeModel || openRouterStats.primaryModel,
      groqConfiguredKeys: groqStats.configuredKeysCount,
      groqModelsCount: groqStats.discoveredModelsCount,
      groqActiveModel: groqStats.activeModel,
      hfConfiguredKeys: huggingFaceStats.configuredKeysCount,
      hfModelsCount: huggingFaceStats.discoveredModelsCount,
      hfActiveModel: huggingFaceStats.activeModel,
    });

    res.json({
      status: botStatus,
      connectedUser: currentSocket?.user?.id || null,
      pairingCode: currentPairingCode,
      pairingPhone: currentPairingPhone,
      sessionExists,
      lastError: lastBotError,
      geminiConfigured: geminiPool.hasKeys(),
      geminiKeyPool: geminiStats,
      groqConfigured: groqReader.hasKeys(),
      groqStats,
      openRouterConfigured: openRouterReader.hasKeys(),
      openRouterStats,
      huggingFaceConfigured: huggingFaceReader.hasKeys(),
      huggingFaceStats,
      tokenTelemetry: tokenTelemetrySnapshot,
      postgres: getPostgresStatus(),
      firestoreAdminMode,
      config: botConfig,
      logs: eventLogs,
      dictionaryCount: totalDictionaryCount,
      memoryCount: Object.keys(chatMemories).length,
      unreadNotesCount: inboxNotes.filter((n) => !n.resolved).length,
      dailyReplyStats: dailyStats,
      activeTakeoversCount: getActiveTakeovers().length,
      antiBanGuards: buildAntiBanGuardsSnapshot(),
      adaptiveLearning: buildAdaptiveLearningSummary(),
      cognitiveMemory: buildCognitiveMemorySummary(),
    });
  });

  app.post('/api/bot/pair', async (req, res) => {
    try {
      const rawPhone = String(req.body?.phoneNumber || '');
      const cleanPhone = rawPhone.replace(/\D/g, '');
      if (cleanPhone.length < 8 || cleanPhone.length > 15) {
        res.status(400).json({ error: 'Phone number must be 8–15 digits including country code (e.g. 8801712345678).' });
        return;
      }
      const result = await startBaileysConnection(cleanPhone);
      res.json({
        status: botStatus,
        pairingCode: result.pairingCode,
        phoneNumber: cleanPhone,
      });
    } catch (err) {
      const message = (err as Error)?.message || 'Failed to initiate WhatsApp pairing.';
      lastBotError = message;
      botStatus = 'disconnected';
      pushLog('pairing', 'Baileys', `Pairing failed: ${message}`, 'error');
      res.status(500).json({ error: message });
    }
  });

  app.post('/api/bot/disconnect', (_req, res) => {
    manualDisconnect = true;
    currentPairingCode = null;
    cancelReconnectTimer();
    if (currentSocket) {
      const sockToClose = currentSocket;
      currentSocket = null;
      try {
        sockToClose.end(undefined);
      } catch {
        // ignore
      }
    }
    botStatus = 'disconnected';
    pushLog('system', 'Operator', 'Bot socket disconnected manually.', 'info');
    res.json({ status: botStatus });
  });

  app.post('/api/bot/reset-session', (_req, res) => {
    manualDisconnect = true;
    currentPairingCode = null;
    currentPairingPhone = null;
    lastBotError = null;
    cancelReconnectTimer();
    if (currentSocket) {
      const sockToClose = currentSocket;
      currentSocket = null;
      try {
        sockToClose.end(undefined);
      } catch {
        // ignore
      }
    }
    fs.rmSync(AUTH_DIR, { recursive: true, force: true });
    void adminDeleteDocument('bot_sessions', 'primary');
    void adminDeleteDocument('bot_sessions', 'keys_backup');
    void pgDeleteSessionBackup();
    botStatus = 'disconnected';
    pushLog('pairing', 'Operator', 'Cleared MultiFileAuthState credentials.', 'info');
    res.json({ status: botStatus, sessionExists: false });
  });

  app.post('/api/bot/config', async (req, res) => {
    const patch = (req.body || {}) as Partial<BotConfig>;
    botConfig = normalizeConfig({
      ...botConfig,
      ...patch,
      configUpdatedAt: new Date().toISOString(),
    });
    selfPingEngine?.configure({
      enabled: botConfig.selfPingEnabled !== false,
      intervalMs: botConfig.selfPingIntervalMs,
      customUrl: botConfig.selfPingCustomUrl ?? '',
    });
    await persistConfigAsync(false);
    pushLog('autoreply', 'Dashboard', 'Saved assistant & moderation configuration.', 'info');
    res.json({ config: botConfig });
  });

  app.get('/api/keepalive/status', (_req, res) => {
    if (!selfPingEngine) {
      res.json(getRuntimeSelfPingSnapshot());
      return;
    }
    res.json(selfPingEngine.getSnapshot());
  });

  app.post('/api/keepalive/ping-now', async (req, res) => {
    const rawHost = String(req.headers['x-forwarded-host'] || req.headers.host || '').split(',')[0].trim();
    if (rawHost && !rawHost.startsWith('127.0.0.1') && !rawHost.startsWith('localhost')) {
      const proto = String(req.headers['x-forwarded-proto'] || req.protocol || 'https').split(',')[0].trim();
      rememberPublicBaseUrl(`${proto}://${rawHost}`);
    }
    if (!selfPingEngine) {
      res.status(503).json({ error: 'Self-Ping Engine initializing.' });
      return;
    }
    const result = await selfPingEngine.pingNow(true);
    res.json({
      ok: result.ok,
      result,
      snapshot: selfPingEngine.getSnapshot(),
    });
  });

  app.post('/api/keepalive/config', async (req, res) => {
    const body = (req.body || {}) as {
      enabled?: boolean;
      intervalMs?: number;
      customUrl?: string;
    };
    const nextPatch: Partial<BotConfig> = {};
    if (typeof body.enabled === 'boolean') {
      nextPatch.selfPingEnabled = body.enabled;
    }
    if (typeof body.intervalMs === 'number' && Number.isFinite(body.intervalMs)) {
      nextPatch.selfPingIntervalMs = clampSelfPingIntervalMs(body.intervalMs);
    }
    if (typeof body.customUrl === 'string') {
      const rawCustom = body.customUrl.trim();
      if (rawCustom && !normalizeKeepAliveBaseUrl(rawCustom)) {
        res.status(400).json({ error: 'Public URL must start with https:// or http:// (e.g. https://your-app.onrender.com).' });
        return;
      }
      nextPatch.selfPingCustomUrl = rawCustom ? normalizeKeepAliveBaseUrl(rawCustom) : '';
    }
    botConfig = normalizeConfig({
      ...botConfig,
      ...nextPatch,
      configUpdatedAt: new Date().toISOString(),
    });
    selfPingEngine?.configure({
      enabled: botConfig.selfPingEnabled !== false,
      intervalMs: botConfig.selfPingIntervalMs,
      customUrl: botConfig.selfPingCustomUrl ?? '',
    });
    await persistConfigAsync(false);
    pushLog(
      'system',
      'Self-Ping Engine',
      `Updated keep-alive config (enabled=${botConfig.selfPingEnabled !== false}, interval=${Math.round((botConfig.selfPingIntervalMs || 150_000) / 1000)}s).`,
      'info'
    );
    res.json({
      config: botConfig,
      snapshot: selfPingEngine ? selfPingEngine.getSnapshot() : getRuntimeSelfPingSnapshot(),
    });
  });

  app.get('/api/groups', async (_req, res) => {
    const map = new Map<
      string,
      {
        jid: string;
        name: string;
        participantCount: number;
        antilinkEnabled: boolean;
        groupAiEnabled: boolean;
        members: KnownGroupMemberRecord[];
      }
    >();

    const getMembersForGroup = (jid: string): KnownGroupMemberRecord[] => {
      const bucket = knownGroupMembers[jid];
      if (!bucket) return [];
      return Object.values(bucket)
        .sort((a, b) => {
          if (a.isAdmin !== b.isAdmin) return a.isAdmin ? -1 : 1;
          return a.name.localeCompare(b.name);
        })
        .slice(0, 250);
    };

    // 1. Seed from saved configs, group directives & memories
    for (const [jid] of Object.entries(botConfig.antilinkGroups || {})) {
      if (!jid.endsWith('@g.us')) continue;
      map.set(jid, {
        jid,
        name: chatMemories[sanitizeId(jid)]?.contactName || jid,
        participantCount: 0,
        antilinkEnabled: isGroupAntilinkEnabled(jid),
        groupAiEnabled: isGroupAiEnabledForGroup(jid),
        members: getMembersForGroup(jid),
      });
    }
    for (const [jid] of Object.entries(botConfig.groupAiGroups || {})) {
      if (!jid.endsWith('@g.us')) continue;
      const existing = map.get(jid);
      map.set(jid, {
        jid,
        name: existing?.name || chatMemories[sanitizeId(jid)]?.contactName || jid,
        participantCount: existing?.participantCount || 0,
        antilinkEnabled: existing?.antilinkEnabled ?? isGroupAntilinkEnabled(jid),
        groupAiEnabled: isGroupAiEnabledForGroup(jid),
        members: getMembersForGroup(jid),
      });
    }
    for (const jid of Object.keys(botConfig.groupDirectives || {})) {
      if (!jid.endsWith('@g.us')) continue;
      if (!map.has(jid)) {
        map.set(jid, {
          jid,
          name: chatMemories[sanitizeId(jid)]?.contactName || jid,
          participantCount: 0,
          antilinkEnabled: isGroupAntilinkEnabled(jid),
          groupAiEnabled: isGroupAiEnabledForGroup(jid),
          members: getMembersForGroup(jid),
        });
      }
    }
    for (const mem of Object.values(chatMemories)) {
      if (mem.contactJid?.endsWith('@g.us') && !map.has(mem.contactJid)) {
        map.set(mem.contactJid, {
          jid: mem.contactJid,
          name: mem.contactName || mem.contactJid,
          participantCount: 0,
          antilinkEnabled: isGroupAntilinkEnabled(mem.contactJid),
          groupAiEnabled: isGroupAiEnabledForGroup(mem.contactJid),
          members: getMembersForGroup(mem.contactJid),
        });
      }
    }

    // 2. Enrich with live WhatsApp participating groups & resolved participants when connected
    let liveFetchError: string | null = null;
    if (currentSocket && botStatus === 'connected') {
      try {
        const participating = await withTimeout(
          currentSocket.groupFetchAllParticipating(),
          10_000,
          'Fetch participating groups'
        );
        for (const [jid, meta] of Object.entries(participating || {})) {
          await recordParticipantsFromMetadataAsync(currentSocket, jid, meta);
          const existing = map.get(jid);
          const members = getMembersForGroup(jid);
          map.set(jid, {
            jid,
            name: meta.subject || existing?.name || jid,
            participantCount: Array.isArray(meta.participants) ? meta.participants.length : members.length,
            antilinkEnabled: isGroupAntilinkEnabled(jid),
            groupAiEnabled: isGroupAiEnabledForGroup(jid),
            members,
          });
        }
      } catch (err) {
        liveFetchError = (err as Error).message;
      }
    }

    const nowMs = Date.now();
    const groups = Array.from(map.values())
      .map((g) => ({
        ...g,
        takeoverRemainingMs: Math.max(0, (ownerTakeoverUntil.get(g.jid) || 0) - nowMs),
      }))
      .sort((a, b) => a.name.localeCompare(b.name));
    res.json({
      connected: botStatus === 'connected',
      liveFetchError,
      groups,
    });
  });

  // Cloud Sync endpoint used by browser-authenticated Firestore client
  app.post('/api/cloud/sync', async (req, res) => {
    const { ownerId, settings, dictionary, memories, notes } = req.body || {};
    if (typeof ownerId === 'string' && ownerId.trim()) {
      activeCloudOwnerId = ownerId.trim();
    }
    if (settings && typeof settings === 'object') {
      const serverTs = parseConfigTimestampMs(botConfig.configUpdatedAt);
      const incomingObj = settings as Partial<BotConfig> & { updatedAt?: unknown };
      const incomingTs = parseConfigTimestampMs(incomingObj.configUpdatedAt || incomingObj.updatedAt);

      // Apply Firestore settings ONLY when server has never saved a timestamped config OR incoming Firestore settings are strictly newer
      if (serverTs === 0 || incomingTs > serverTs) {
        botConfig = normalizeConfig({
          ...botConfig,
          ...incomingObj,
          configUpdatedAt:
            typeof incomingObj.configUpdatedAt === 'string' && incomingObj.configUpdatedAt
              ? incomingObj.configUpdatedAt
              : incomingTs > 0
                ? new Date(incomingTs).toISOString()
                : new Date().toISOString(),
        });
        saveJsonFile(CONFIG_FILE, botConfig);
        void pgSaveSettings(activeCloudOwnerId, botConfig as unknown as Record<string, unknown>);
      }
    }
    if (Array.isArray(dictionary) && dictionary.length > 0) {
      if (!isPostgresConfigured() || dictionaryEntries.length === 0) {
        dictionaryEntries = dictionary.slice(0, MAX_RAM_DICTIONARY_ITEMS);
        persistDictionary();
      }
      if (!isPostgresConfigured()) {
        totalDictionaryCount = dictionaryEntries.length;
      }
    }
    if (Array.isArray(memories) && memories.length > 0) {
      for (const mem of memories) {
        if (!mem?.chatId) continue;
        const existing = chatMemories[mem.chatId];
        if (!existing || Date.parse(mem.updatedAt || '') > Date.parse(existing.updatedAt || '')) {
          chatMemories[mem.chatId] = mem;
        }
      }
      persistMemories();
    }
    if (Array.isArray(notes) && notes.length > 0) {
      const notesById = new Map<string, InboxNoteRecord>();
      for (const existingNote of inboxNotes) {
        if (existingNote?.id) notesById.set(existingNote.id, existingNote);
      }
      for (const incomingNote of notes) {
        if (incomingNote?.id && !notesById.has(incomingNote.id)) {
          notesById.set(incomingNote.id, incomingNote);
        }
      }
      inboxNotes = Array.from(notesById.values())
        .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt))
        .slice(0, 200);
      persistNotes();
    }
    pushLog('cloud', 'Browser Sync', 'Synced dashboard & Firestore cloud data with bot server.', 'success');
    res.json({
      config: botConfig,
      dictionary: dictionaryEntries,
      memories: Object.values(chatMemories),
      notes: inboxNotes,
    });
  });

  // --------------------------------------------------------------------------
  // 64-District Bangla & English Dictionary Endpoints (Zero-RAM Chunked & Paginated)
  // --------------------------------------------------------------------------
  app.get('/api/dictionary', async (req, res) => {
    const page = Math.max(1, Number(req.query.page || 1) || 1);
    const limit = Math.max(10, Math.min(100, Number(req.query.limit || 50) || 50));
    const search = String(req.query.search || '').trim();
    const district = String(req.query.district || 'ALL').trim();

    if (isPostgresConfigured()) {
      const result = await pgQueryDictionaryPage({ page, limit, search, district });
      totalDictionaryCount = Math.max(totalDictionaryCount, result.totalCount);
      res.json({
        ...result,
        storageMode: 'postgres',
      });
      return;
    }

    const qLower = search.toLowerCase();
    const filtered = dictionaryEntries.filter((entry) => {
      const matchesDistrict = !district || district === 'ALL' || entry.district === district;
      const matchesSearch =
        !qLower ||
        entry.term.toLowerCase().includes(qLower) ||
        entry.meaning.toLowerCase().includes(qLower) ||
        entry.district.toLowerCase().includes(qLower);
      return matchesDistrict && matchesSearch;
    });
    const totalCount = filtered.length;
    const totalPages = Math.max(1, Math.ceil(totalCount / limit));
    const safePage = Math.min(page, totalPages);
    const offset = (safePage - 1) * limit;
    const districts = Array.from(new Set(dictionaryEntries.map((d) => d.district))).sort();
    totalDictionaryCount = dictionaryEntries.length;

    res.json({
      entries: filtered.slice(offset, offset + limit),
      totalCount,
      page: safePage,
      totalPages,
      districts,
      storageMode: 'local',
    });
  });

  app.post('/api/dictionary', async (req, res) => {
    const term = String(req.body?.term || '').trim();
    const meaning = String(req.body?.meaning || '').trim();
    const district = String(req.body?.district || 'All Districts').trim();
    const language = (req.body?.language || 'bn_dialect') as DictionaryEntry['language'];
    const replyStyleHint = String(req.body?.replyStyleHint || '').trim();

    if (!term || !meaning) {
      res.status(400).json({ error: 'Term and meaning are required.' });
      return;
    }

    const entry: DictionaryEntry = {
      id: sanitizeId(`dict_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`),
      term: term.slice(0, 200),
      meaning: meaning.slice(0, 500),
      district: district.slice(0, 100),
      language,
      replyStyleHint: replyStyleHint.slice(0, 300),
    };
    dictionaryEntries = [entry, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
    persistDictionary();
    void adminSaveDocument('dictionary_entries', entry.id, {
      ownerId: activeCloudOwnerId,
      ...entry,
    });
    if (isPostgresConfigured()) {
      await pgSaveDictionaryEntries(activeCloudOwnerId, [entry]);
      totalDictionaryCount = await pgGetDictionaryCount();
    } else {
      totalDictionaryCount = dictionaryEntries.length;
    }
    pushLog('system', 'Dictionary', `Added term "${entry.term}" (${entry.district})`, 'success');
    res.json({ entry, entries: dictionaryEntries.slice(0, 50), totalCount: totalDictionaryCount });
  });

  app.post('/api/dictionary/import-chunk', async (req, res) => {
    try {
      const content = String(req.body?.content || '');
      const fileName = String(req.body?.fileName || 'dictionary.txt');
      const chunkIndex = Number(req.body?.chunkIndex || 0);
      const totalChunks = Number(req.body?.totalChunks || 1);

      const parsed = parseUploadedDictionary(content, fileName);
      let insertedCount = 0;

      if (parsed.length > 0) {
        if (isPostgresConfigured()) {
          insertedCount = await pgBulkInsertDictionaryEntries(activeCloudOwnerId, parsed);
          if (dictionaryEntries.length < MAX_RAM_DICTIONARY_ITEMS && chunkIndex === 0) {
            const sample = parsed.slice(0, 50).map((item, idx) => ({
              ...item,
              id: sanitizeId(`dict_${Date.now()}_${idx}`),
            }));
            dictionaryEntries = [...sample, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
            persistDictionary();
          }
          totalDictionaryCount = await pgGetDictionaryCount();
        } else {
          // Local fallback when DATABASE_URL is unavailable: keep safe RAM limit
          const batch: DictionaryEntry[] = parsed.map((item, idx) => ({
            ...item,
            id: sanitizeId(`dict_${Date.now()}_${chunkIndex}_${idx}`),
          }));
          dictionaryEntries = [...batch, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
          persistDictionary();
          insertedCount = batch.length;
          totalDictionaryCount = dictionaryEntries.length;
        }
      }

      if (chunkIndex === totalChunks - 1) {
        pushLog(
          'system',
          'Dictionary Upload',
          `Completed streaming upload (${fileName}, ${totalChunks} chunks). Total entries: ${totalDictionaryCount}.`,
          'success'
        );
      }

      res.json({
        parsedCount: parsed.length,
        insertedCount,
        totalCount: totalDictionaryCount,
        storageMode: isPostgresConfigured() ? 'postgres' : 'local',
      });
    } catch (err) {
      res.status(400).json({ error: `Chunk import failed: ${(err as Error).message}` });
    }
  });

  app.post('/api/dictionary/import', async (req, res) => {
    try {
      const content = String(req.body?.content || '');
      const fileName = String(req.body?.fileName || 'dictionary.txt');
      const parsed = parseUploadedDictionary(content, fileName);

      if (parsed.length === 0) {
        res.status(400).json({
          error:
            'No valid dictionary entries found. Supported formats: JSON, JSONL, CSV, TSV, Pipe (|), Dash (-), Colon (:), Equals (=), or Word + Meaning lines.',
        });
        return;
      }

      let importedCount = 0;
      if (isPostgresConfigured()) {
        importedCount = await pgBulkInsertDictionaryEntries(activeCloudOwnerId, parsed);
        const sample = parsed.slice(0, 50).map((item, idx) => ({
          ...item,
          id: sanitizeId(`dict_${Date.now()}_${idx}`),
        }));
        dictionaryEntries = [...sample, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
        persistDictionary();
        totalDictionaryCount = await pgGetDictionaryCount();
      } else {
        const added: DictionaryEntry[] = parsed.map((item, idx) => ({
          ...item,
          id: sanitizeId(`dict_${Date.now()}_${idx}_${Math.random().toString(36).slice(2, 5)}`),
        }));
        dictionaryEntries = [...added, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
        persistDictionary();
        importedCount = added.length;
        totalDictionaryCount = dictionaryEntries.length;
      }

      pushLog('system', 'Dictionary Upload', `Imported ${importedCount} entries from ${fileName}`, 'success');
      res.json({
        importedCount,
        totalCount: totalDictionaryCount,
        entries: dictionaryEntries.slice(0, 50),
      });
    } catch (err) {
      res.status(400).json({ error: `Failed to parse file: ${(err as Error).message}` });
    }
  });

  app.post('/api/dictionary/starter', async (_req, res) => {
    const existingTerms = new Set(dictionaryEntries.map((d) => d.term.toLowerCase()));
    const fresh = STARTER_REGIONAL_DICTIONARY.filter((d) => !existingTerms.has(d.term.toLowerCase())).map(
      (item, idx) => ({
        ...item,
        id: sanitizeId(`starter_${Date.now()}_${idx}`),
      })
    );
    dictionaryEntries = [...fresh, ...dictionaryEntries].slice(0, MAX_RAM_DICTIONARY_ITEMS);
    persistDictionary();
    for (const entry of fresh) {
      void adminSaveDocument('dictionary_entries', entry.id, {
        ownerId: activeCloudOwnerId,
        ...entry,
      });
    }
    if (isPostgresConfigured()) {
      await pgSaveDictionaryEntries(activeCloudOwnerId, fresh);
      totalDictionaryCount = await pgGetDictionaryCount();
    } else {
      totalDictionaryCount = dictionaryEntries.length;
    }
    pushLog('system', 'Dictionary', `Loaded ${fresh.length} starter 64-district entries.`, 'success');
    res.json({
      importedCount: fresh.length,
      added: fresh,
      entries: dictionaryEntries.slice(0, 50),
      totalCount: totalDictionaryCount,
    });
  });

  app.delete('/api/dictionary/:id', async (req, res) => {
    const id = req.params.id;
    dictionaryEntries = dictionaryEntries.filter((d) => d.id !== id);
    persistDictionary();
    void adminDeleteDocument('dictionary_entries', id);
    await pgDeleteDictionaryEntry(id);
    if (isPostgresConfigured()) {
      totalDictionaryCount = await pgGetDictionaryCount();
    } else {
      totalDictionaryCount = dictionaryEntries.length;
    }
    res.json({ entries: dictionaryEntries.slice(0, 50), totalCount: totalDictionaryCount });
  });

  app.delete('/api/dictionary', async (_req, res) => {
    dictionaryEntries = [];
    persistDictionary();
    await pgClearDictionary();
    totalDictionaryCount = 0;
    pushLog('system', 'Dictionary', 'Cleared all dictionary entries.', 'info');
    res.json({ ok: true, totalCount: 0 });
  });

  // --------------------------------------------------------------------------
  // Chat Memories & Notes for Sir Endpoints
  // --------------------------------------------------------------------------
  app.get('/api/assistant/inbox', (_req, res) => {
    const enrichedMemories = Object.values(chatMemories)
      .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
      .map((m) => ({
        ...m,
        archiveCount: Math.max(m.turns.length, getArchiveCount(m.chatId), (m as ChatMemoryRecord & { archiveCount?: number }).archiveCount || 0),
      }));
    res.json({
      memories: enrichedMemories,
      notes: inboxNotes,
    });
  });

  app.get('/api/memories/:chatId/archive', async (req, res) => {
    const chatId = req.params.chatId;
    const localTurns = getArchiveTurns(chatId);
    const pgTurns = isPostgresConfigured() ? await pgGetChatArchive(chatId) : [];
    const fallbackTurns = chatMemories[chatId]?.turns || [];
    const combined = [...pgTurns, ...localTurns, ...fallbackTurns];
    const seen = new Set<string>();
    const merged = combined
      .sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp))
      .filter((t) => {
        const key = `${t.role}|${t.text.trim()}|${(t.timestamp || '').slice(0, 16)}`;
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      });
    res.json({
      chatId,
      totalArchived: merged.length,
      turns: merged,
    });
  });

  app.delete('/api/memories/:chatId', (req, res) => {
    const chatId = req.params.chatId;
    delete chatMemories[chatId];
    clearArchiveTurns(chatId);
    persistMemories();
    void adminDeleteDocument('chat_memories', chatId);
    void pgDeleteChatMemory(chatId);
    res.json({ ok: true });
  });

  // --------------------------------------------------------------------------
  // Deep Chat Box Scanner Endpoints (Owner Only — Private + Group + Self-Chat)
  // --------------------------------------------------------------------------
  const resolveScannerChatMeta = (chatId: string) => {
    if (chatId === '__self_chat__') {
      return {
        chatId: '__self_chat__',
        contactJid: '__self_chat__',
        name: 'Self-Chat (Message Yourself)',
        phone: extractDigits(currentSocket?.user?.id || currentPairingPhone || ''),
        lastSummary: 'Owner private copilot & direct command thread',
        detectedDistrict: 'Standard',
      };
    }
    const mem = chatMemories[chatId];
    let contactJid = mem?.contactJid || '';
    let name = mem?.contactName || '';
    let phone = '';

    // Match group metadata if missing in chatMemories
    if (!contactJid) {
      for (const g of Object.values(knownGroupsMeta)) {
        if (sanitizeId(g.jid) === chatId) {
          contactJid = g.jid;
          name = name || g.name;
          break;
        }
      }
    }
    // Match known contacts if missing in chatMemories
    if (!contactJid) {
      for (const c of Object.values(knownContacts)) {
        const candJid = c.jid || '';
        if (candJid && sanitizeId(candJid) === chatId) {
          contactJid = candJid;
          name = name || c.name;
          phone = c.phone || '';
          break;
        }
      }
    }
    if (!contactJid) {
      contactJid = chatId;
    }
    const isGrp = detectChatBoxKind(chatId, contactJid) === 'group';
    if (isGrp) {
      const grpMeta = knownGroupsMeta[contactJid];
      if (grpMeta?.name && grpMeta.name !== contactJid) name = grpMeta.name;
      if (!name) name = extractDigits(contactJid) || 'WhatsApp Group';
    } else {
      const digits = phone || extractPhoneDigitsOnly(contactJid);
      phone = digits;
      const dirMatch = collectDirectoryContacts().find(
        (c) => sanitizeId(c.jid) === chatId || (digits && c.phone === digits)
      );
      if (dirMatch?.name && !/^\+?\d+$/.test(dirMatch.name.replace(/\s+/g, ''))) {
        name = dirMatch.name;
      } else if (!name) {
        name = dirMatch?.name || (digits ? `+${digits}` : contactJid.split('@')[0]);
      }
    }

    return {
      chatId,
      contactJid,
      name: name || chatId,
      phone,
      lastSummary: mem?.lastSummary || '',
      detectedDistrict: mem?.detectedDistrict || 'Standard',
    };
  };

  const collectLocalTurnsForScanner = (chatId: string, contactJid: string): ChatTurnWithSource[] => {
    const out: ChatTurnWithSource[] = [];
    if (chatId === '__self_chat__') {
      for (const s of selfChatHistory) {
        out.push({
          role: s.role === 'owner' ? 'user' : 'assistant',
          text: s.text,
          timestamp: s.timestamp,
          source: 'self_chat',
        });
      }
      return out;
    }
    const mem = chatMemories[chatId];
    if (mem?.turns?.length) {
      for (const t of mem.turns) {
        out.push({ ...t, source: 'memory' });
      }
    }
    const arch = getArchiveTurns(chatId);
    if (arch.length) {
      for (const t of arch) {
        out.push({ ...t, source: 'archive' });
      }
    }
    const rtFeed = realtimeHub.getRealtimeFeed(180);
    for (const ev of rtFeed) {
      if (ev.chatJid === contactJid || sanitizeId(ev.chatJid) === chatId) {
        const isGroupEvt = ev.sourceType === 'group';
        const formatted = isGroupEvt ? `[${ev.senderName}]: ${ev.contentText}` : ev.contentText;
        out.push({
          role: 'user',
          text: formatted,
          timestamp: new Date(ev.eventAtMs).toISOString(),
          source: 'realtime',
        });
      }
    }
    return out;
  };

  const collectAllScannerChatIds = (): string[] => {
    const ids = new Set<string>();
    ids.add('__self_chat__');
    for (const id of Object.keys(chatMemories)) ids.add(id);
    for (const id of getAllArchivedChatIds()) ids.add(id);
    for (const g of Object.values(knownGroupsMeta)) {
      if (g.jid) ids.add(sanitizeId(g.jid));
    }
    for (const c of Object.values(knownContacts)) {
      if (c.jid && !c.jid.endsWith('@broadcast') && !c.jid.endsWith('@newsletter')) {
        ids.add(sanitizeId(c.jid));
      }
    }
    return Array.from(ids);
  };

  app.get('/api/scanner/chats', requireOwnerAuth, (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const chatIds = collectAllScannerChatIds();
    const summaries = chatIds.map((chatId) => {
      const meta = resolveScannerChatMeta(chatId);
      const turns = collectLocalTurnsForScanner(chatId, meta.contactJid);
      return buildChatSummaryRow({
        ...meta,
        canPullDeeper:
          chatId !== '__self_chat__' &&
          botStatus === 'connected' &&
          Boolean(currentSocket) &&
          Boolean(chatScannerAnchors.getAnchor(chatId)),
        turns,
      });
    });

    summaries.sort((a, b) => {
      if (b.totalMessages !== a.totalMessages) return b.totalMessages - a.totalMessages;
      const bTs = b.lastMessageAt ? Date.parse(b.lastMessageAt) : 0;
      const aTs = a.lastMessageAt ? Date.parse(a.lastMessageAt) : 0;
      return bTs - aTs;
    });

    const totals = summaries.reduce(
      (acc, s) => {
        acc.totalChats += 1;
        if (s.kind === 'private') acc.privateChats += 1;
        else if (s.kind === 'group') acc.groupChats += 1;
        else acc.selfChats += 1;
        acc.totalMessages += s.totalMessages;
        return acc;
      },
      { totalChats: 0, privateChats: 0, groupChats: 0, selfChats: 0, totalMessages: 0 }
    );

    res.json({
      ok: true,
      connected: botStatus === 'connected',
      anchorsCount: chatScannerAnchors.getCount(),
      totals,
      chats: summaries,
    });
  });

  app.get('/api/scanner/search', requireOwnerAuth, (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const q = String(req.query?.q || '').trim().toLowerCase();
    const kindFilter = String(req.query?.kind || 'all').toLowerCase();
    const limit = Math.min(200, Math.max(10, Number(req.query?.limit || 80)));
    if (!q || q.length < 2) {
      res.json({ ok: true, query: q, totalHits: 0, hits: [] });
      return;
    }

    const hits: GlobalScanSearchHit[] = [];
    for (const chatId of collectAllScannerChatIds()) {
      const meta = resolveScannerChatMeta(chatId);
      const kind = detectChatBoxKind(chatId, meta.contactJid);
      if (kindFilter !== 'all' && kind !== kindFilter) continue;
      const turns = collectLocalTurnsForScanner(chatId, meta.contactJid);
      for (let i = 0; i < turns.length; i += 1) {
        const parsed = parseRawTurnToScannedMessage({
          turn: turns[i],
          contactName: meta.name,
          kind,
          source: turns[i].source,
          index: i,
        });
        if (
          parsed.text.toLowerCase().includes(q) ||
          parsed.speaker.toLowerCase().includes(q) ||
          meta.name.toLowerCase().includes(q)
        ) {
          hits.push({
            chatId,
            chatName: meta.name,
            kind,
            speaker: parsed.speaker,
            role: parsed.role,
            text: parsed.text.slice(0, 320),
            timestamp: parsed.timestamp,
            dhakaTime: parsed.dhakaTime,
            mediaKind: parsed.mediaKind,
          });
        }
      }
    }

    hits.sort((a, b) => (Date.parse(b.timestamp) || 0) - (Date.parse(a.timestamp) || 0));
    res.json({
      ok: true,
      query: q,
      totalHits: hits.length,
      hits: hits.slice(0, limit),
    });
  });

  const loadFullScannerTurns = async (
    chatId: string,
    contactJid: string,
    includeCloud = true
  ): Promise<ChatTurnWithSource[]> => {
    const turns = collectLocalTurnsForScanner(chatId, contactJid);
    if (includeCloud && isPostgresConfigured()) {
      try {
        const pgTurns = await pgGetChatArchive(chatId, 5000);
        for (const t of pgTurns) {
          turns.push({ ...t, source: 'postgres' });
        }
      } catch {
        // non-fatal
      }
    }
    if (includeCloud && chatId !== '__self_chat__') {
      try {
        const { db } = getAdminFirestore();
        if (db) {
          const fsTurns = await adminLoadSubCollection<{
            role?: 'user' | 'assistant';
            text?: string;
            timestamp?: string;
          }>('chat_memories', chatId, 'messages', 500);
          for (const d of fsTurns) {
            if (d?.text) {
              turns.push({
                role: d.role === 'assistant' ? 'assistant' : 'user',
                text: String(d.text),
                timestamp: String(d.timestamp || new Date().toISOString()),
                source: 'firestore',
              });
            }
          }
        }
      } catch {
        // non-fatal
      }
    }
    return turns;
  };

  app.get('/api/scanner/chat/:chatId', requireOwnerAuth, async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const chatId = decodeURIComponent(String(req.params.chatId || '')).trim();
    if (!chatId) {
      res.status(400).json({ error: 'chatId is required.' });
      return;
    }
    const meta = resolveScannerChatMeta(chatId);
    const turns = await loadFullScannerTurns(chatId, meta.contactJid, req.query?.cloud !== '0');
    const mediaRaw = String(req.query?.mediaKind || 'all').toLowerCase();
    const validMedia: Array<ScannedMediaKind | 'all'> = [
      'all', 'text', 'photo', 'video', 'voice', 'sticker', 'document', 'link', 'reaction',
    ];
    const mediaKind = validMedia.includes(mediaRaw as ScannedMediaKind | 'all')
      ? (mediaRaw as ScannedMediaKind | 'all')
      : 'all';

    const report = buildScannedChatReport({
      ...meta,
      canPullDeeper:
        chatId !== '__self_chat__' &&
        botStatus === 'connected' &&
        Boolean(currentSocket) &&
        Boolean(chatScannerAnchors.getAnchor(chatId)),
      turns,
      filters: {
        q: String(req.query?.q || ''),
        speakerA: String(req.query?.speakerA || ''),
        speakerB: String(req.query?.speakerB || ''),
        mediaKind,
        fromDate: String(req.query?.fromDate || ''),
        toDate: String(req.query?.toDate || ''),
        limit: Number(req.query?.limit || 1500),
      },
    });

    const cogSnap =
      chatId !== '__self_chat__' ? cognitiveEngine.getContactMemorySnapshot(meta.contactJid) : null;

    res.json({
      ok: true,
      connected: botStatus === 'connected',
      ...report,
      cognitiveFacts: (cogSnap?.activeFacts || []).slice(0, 30).map((f) => ({
        id: f.id,
        factKey: f.factKey,
        factValue: f.factValue,
        confidence: f.confidence,
        validFrom: f.validFrom,
      })),
      cognitiveEpisodes: (cogSnap?.episodes || []).slice(0, 30).map((e) => ({
        id: e.id,
        category: e.category,
        summary: e.summary,
        amountHint: e.amountHint,
        status: e.status,
        occurredAt: e.occurredAt,
      })),
    });
  });

  app.get('/api/scanner/chat/:chatId/export', requireOwnerAuth, async (req, res) => {
    const chatId = decodeURIComponent(String(req.params.chatId || '')).trim();
    const format = String(req.query?.format || 'txt').toLowerCase();
    const meta = resolveScannerChatMeta(chatId);
    const turns = await loadFullScannerTurns(chatId, meta.contactJid, true);
    const report = buildScannedChatReport({
      ...meta,
      canPullDeeper: false,
      turns,
      filters: {
        q: String(req.query?.q || ''),
        speakerA: String(req.query?.speakerA || ''),
        speakerB: String(req.query?.speakerB || ''),
        fromDate: String(req.query?.fromDate || ''),
        toDate: String(req.query?.toDate || ''),
        limit: 5000,
      },
    });
    const safeName = (meta.name || chatId).replace(/[^a-zA-Z0-9\u0980-\u09FF_-]+/g, '_').slice(0, 40) || 'chat';
    if (format === 'json') {
      res.setHeader('Content-Type', 'application/json; charset=utf-8');
      res.setHeader('Content-Disposition', `attachment; filename="wanexus-${safeName}.json"`);
      res.send(JSON.stringify(report, null, 2));
      return;
    }
    if (format === 'csv') {
      res.setHeader('Content-Type', 'text/csv; charset=utf-8');
      res.setHeader('Content-Disposition', `attachment; filename="wanexus-${safeName}.csv"`);
      res.send('\uFEFF' + formatReportAsCsv(report));
      return;
    }
    res.setHeader('Content-Type', 'text/plain; charset=utf-8');
    res.setHeader('Content-Disposition', `attachment; filename="wanexus-${safeName}.txt"`);
    res.send(formatReportAsTxt(report));
  });

  app.post('/api/scanner/chat/:chatId/pull-whatsapp', requireOwnerAuth, async (req, res) => {
    const chatId = decodeURIComponent(String(req.params.chatId || '')).trim();
    if (!chatId || chatId === '__self_chat__') {
      res.status(400).json({ error: 'Select a private or group chat to pull deeper WhatsApp history.' });
      return;
    }
    if (botStatus !== 'connected' || !currentSocket) {
      res.status(400).json({ error: 'WhatsApp is not connected right now. Pair/connect first.' });
      return;
    }
    const anchor = chatScannerAnchors.getAnchor(chatId);
    if (!anchor) {
      res.status(400).json({
        error: 'No WhatsApp message anchor saved for this chat yet. Wait for at least 1 message to sync, then pull deeper.',
      });
      return;
    }
    const cooldown = chatScannerAnchors.checkAndMarkPullCooldown(chatId, 10_000);
    if (!cooldown.allowed) {
      res.status(429).json({
        error: `Please wait ${cooldown.waitSec}s before pulling older history for this chat again.`,
      });
      return;
    }

    const beforeCount = getArchiveCount(chatId);
    const countToPull = Math.min(50, Math.max(10, Number(req.body?.count || 50)));
    try {
      const sockAny = currentSocket as unknown as {
        fetchMessageHistory?: (
          count: number,
          oldestMsgKey: { remoteJid: string; fromMe: boolean; id: string; participant?: string },
          oldestMsgTimestamp: number
        ) => Promise<unknown>;
      };
      if (typeof sockAny.fetchMessageHistory !== 'function') {
        res.status(501).json({ error: 'Connected WhatsApp client does not support fetchMessageHistory.' });
        return;
      }
      await sockAny.fetchMessageHistory(
        countToPull,
        {
          remoteJid: anchor.remoteJid,
          fromMe: anchor.fromMe,
          id: anchor.id,
          ...(anchor.participant ? { participant: anchor.participant } : {}),
        },
        anchor.timestampMs
      );
      await new Promise((resolve) => setTimeout(resolve, 2500));
      const afterCount = getArchiveCount(chatId);
      const added = Math.max(0, afterCount - beforeCount);
      pushLog(
        'cloud',
        'Chat Scanner',
        `Pulled older WhatsApp history for ${resolveScannerChatMeta(chatId).name} (+${added} archived).`,
        added > 0 ? 'success' : 'info'
      );
      res.json({
        ok: true,
        requestedCount: countToPull,
        beforeCount,
        afterCount,
        newlyAdded: added,
        message:
          added > 0
            ? `WhatsApp থেকে নতুন ${added}টি পুরোনো মেসেজ স্ক্যান হয়েছে!`
            : 'অনুরোধ পাঠানো হয়েছে—WhatsApp ফোন থেকে আরও পুরোনো মেসেজ এলে স্বয়ংক্রিয়ভাবে যুক্ত হবে (কিছু সেকেন্ড পর রিফ্রেশ করুন)।',
      });
    } catch (err) {
      res.status(500).json({ error: `WhatsApp history pull failed: ${(err as Error).message}` });
    }
  });

  app.post('/api/scanner/chat/:chatId/ai-summary', requireOwnerAuth, async (req, res) => {
    const chatId = decodeURIComponent(String(req.params.chatId || '')).trim();
    const speakerA = String(req.body?.speakerA || '').trim();
    const speakerB = String(req.body?.speakerB || '').trim();
    const meta = resolveScannerChatMeta(chatId);
    const turns = await loadFullScannerTurns(chatId, meta.contactJid, true);
    const report = buildScannedChatReport({
      ...meta,
      canPullDeeper: false,
      turns,
      filters: {
        speakerA,
        speakerB,
        limit: 120,
      },
    });
    if (report.messages.length === 0) {
      res.status(400).json({ error: 'এই চ্যাটে বা ফিল্টারে এখনো কোনো মেসেজ পাওয়া যায়নি।' });
      return;
    }

    const transcript = report.messages
      .slice(-80)
      .map((m) => `[${m.dhakaTime}] ${m.speaker}: ${m.text.slice(0, 220)}`)
      .join('\n');
    const systemPrompt =
      'You are an executive Bangla conversation analyst. Summarize the WhatsApp chat transcript accurately in clean, concise Bangla bullets: (১) মূল আলোচনার বিষয়, (২) কে কী বলেছে / দুইজনের অবস্থান, (৩) টাকা-পয়সা, তারিখ, প্রতিশ্রুতি বা গুরুত্বপূর্ণ সিদ্ধান্ত (যদি থাকে), (৪) পরবর্তী করণীয়। Never invent facts not present in the transcript.';
    const userPrompt = `Chat: ${report.name} (${report.kind})\nTotal Messages in Chat: ${report.totalMessagesRaw}\n${
      speakerA || speakerB ? `Focus Pair: ${speakerA || 'Any'} ↔ ${speakerB || 'Any'}\n` : ''
    }\nTranscript:\n${transcript}`;

    try {
      let summaryText = '';
      let providerUsed = 'none';
      if (geminiPool.hasKeys()) {
        for (const modelSpec of [
          { model: 'gemini-4-hydrogen', channel: 'primary' as const },
          { model: 'gemini-3.1-flash-lite', channel: 'lite' as const },
        ]) {
          try {
            const { value: resp, keySlot } = await geminiPool.executeWithRotation(
              (client) =>
                withTimeout(
                  client.models.generateContent({
                    model: modelSpec.model,
                    contents: userPrompt,
                    config: {
                      systemInstruction: systemPrompt,
                      temperature: 0.2,
                      maxOutputTokens: 700,
                    },
                  }),
                  10_000,
                  `Scanner AI Summary (${modelSpec.model})`
                ),
              (rot) => {
                tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason);
              },
              { maxTotalMs: 12_000, channel: modelSpec.channel }
            );
            const txt = String(resp?.text || '').trim();
            const um = resp?.usageMetadata;
            const totalTokens = Number(um?.totalTokenCount || 0);
            if (totalTokens > 0) {
              tokenTelemetry.recordUsage({
                provider: 'gemini',
                model: modelSpec.model,
                keySlot,
                category: 'summary',
                promptTokens: Number(um?.promptTokenCount || 0),
                completionTokens: Number(um?.candidatesTokenCount || 0),
                totalTokens,
              });
            }
            if (txt) {
              summaryText = txt;
              providerUsed = `gemini:${modelSpec.model}`;
              break;
            }
          } catch {
            // continue to next provider
          }
        }
      }
      if (!summaryText && groqReader.hasKeys()) {
        try {
          const gr = await groqReader.generateRawCompletion({
            systemPrompt,
            userPrompt,
            timeoutMs: 9_000,
            maxTokens: 700,
            temperature: 0.2,
          });
          if (gr.content?.trim()) {
            summaryText = gr.content.trim();
            providerUsed = `groq:${gr.modelUsed}`;
          }
        } catch {
          // continue
        }
      }
      if (!summaryText && openRouterReader.hasKeys()) {
        try {
          const orRes = await openRouterReader.generateAgentStepPlan({
            systemPrompt,
            transcript: userPrompt,
          });
          if (orRes.content?.trim()) {
            summaryText = orRes.content.trim();
            providerUsed = `openrouter:${orRes.modelUsed || 'free'}`;
          }
        } catch {
          // continue
        }
      }
      if (!summaryText && huggingFaceReader.hasKeys()) {
        try {
          const hf = await huggingFaceReader.generateRawCompletion({
            systemPrompt,
            userPrompt,
            timeoutMs: 18_000,
            maxTokens: 700,
            temperature: 0.2,
          });
          if (hf.content?.trim()) {
            summaryText = hf.content.trim();
            providerUsed = `huggingface:${hf.modelUsed}`;
          }
        } catch {
          // continue
        }
      }

      if (!summaryText) {
        res.status(503).json({
          error: 'No AI provider responded right now. Local scan stats & full transcript are still 100% available.',
        });
        return;
      }

      res.json({
        ok: true,
        providerUsed,
        summary: summaryText,
        messagesAnalyzed: Math.min(80, report.messages.length),
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message });
    }
  });

  app.post('/api/scanner/scan-all', requireOwnerAuth, async (_req, res) => {
    try {
      const dir = await runRealtimeDirectoryScan(currentSocket, 'chat_scanner');
      const chatIds = collectAllScannerChatIds();
      let totalMsgs = 0;
      for (const id of chatIds) {
        const meta = resolveScannerChatMeta(id);
        totalMsgs += collectLocalTurnsForScanner(id, meta.contactJid).length;
      }
      res.json({
        ok: true,
        connected: botStatus === 'connected',
        ...dir,
        scannedChatBoxes: chatIds.length,
        totalMessagesIndexed: totalMsgs,
        anchorsCount: chatScannerAnchors.getCount(),
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message });
    }
  });

  // Bind live scanner adapters for natural-language Autonomous Agent commands
  agentLiveBridge.listAllScannedChats = async () => {
    const ids = collectAllScannerChatIds();
    const rows = ids.map((id) => {
      const meta = resolveScannerChatMeta(id);
      const turns = collectLocalTurnsForScanner(id, meta.contactJid);
      return buildChatSummaryRow({
        ...meta,
        canPullDeeper: false,
        turns,
      });
    });
    rows.sort((a, b) => b.totalMessages - a.totalMessages);
    return {
      totalChats: rows.length,
      privateChats: rows.filter((r) => r.kind === 'private').length,
      groupChats: rows.filter((r) => r.kind === 'group').length,
      totalMessages: rows.reduce((sum, r) => sum + r.totalMessages, 0),
      topChats: rows.slice(0, 15).map((r) => ({
        name: r.name,
        phone: r.phone,
        kind: r.kind,
        totalMessages: r.totalMessages,
      })),
    };
  };

  agentLiveBridge.scanContactOrChat = async ({ query, speakerA, speakerB, searchText }) => {
    const q = query.trim().toLowerCase();
    const qDigits = normalizePhoneForWa(query).slice(-10);
    const ids = collectAllScannerChatIds();
    let bestId: string | null = null;
    let bestMeta: ReturnType<typeof resolveScannerChatMeta> | null = null;
    for (const id of ids) {
      const meta = resolveScannerChatMeta(id);
      const nameLower = meta.name.toLowerCase();
      const phoneTail = normalizePhoneForWa(meta.phone || meta.contactJid).slice(-10);
      if (
        (qDigits && qDigits.length >= 6 && phoneTail && phoneTail === qDigits) ||
        nameLower === q ||
        meta.contactJid.toLowerCase() === q
      ) {
        bestId = id;
        bestMeta = meta;
        break;
      }
      if (!bestId && (nameLower.includes(q) || meta.contactJid.toLowerCase().includes(q))) {
        bestId = id;
        bestMeta = meta;
      }
    }
    if (!bestId || !bestMeta) {
      return {
        found: false,
        reason: `"${query}"-এর সাথে মেলে এমন কোনো চ্যাট বক্স বা কন্টাক্ট পাওয়া যায়নি।`,
      };
    }
    const turns = await loadFullScannerTurns(bestId, bestMeta.contactJid, true);
    const report = buildScannedChatReport({
      ...bestMeta,
      canPullDeeper: false,
      turns,
      filters: {
        q: searchText,
        speakerA,
        speakerB,
        limit: 40,
      },
    });
    return {
      found: true,
      chatId: report.chatId,
      chatName: report.name,
      phone: report.phone,
      kind: report.kind,
      totalMessages: report.totalMessagesRaw,
      ownerMessages: report.ownerMessages,
      otherMessages: report.otherMessages,
      speakers: report.bySpeaker.slice(0, 10).map((s) => ({
        name: s.name,
        count: s.count,
        percentage: s.percentage,
      })),
      sampleMessages: report.messages.slice(-25).map((m) => ({
        speaker: m.speaker,
        text: m.text.slice(0, 220),
        dhakaTime: m.dhakaTime,
      })),
      links: report.extractedLinks.slice(0, 15),
      amounts: report.extractedAmounts.slice(0, 15),
      phones: report.extractedPhones.slice(0, 15),
      pairwiseSummary: report.pairwise
        ? `${report.pairwise.speakerA || 'Any'} (${report.pairwise.speakerACount}) ↔ ${report.pairwise.speakerB || 'Any'} (${report.pairwise.speakerBCount}), back-and-forth: ${report.pairwise.backAndForthTurns}`
        : undefined,
    };
  };

  app.post('/api/notes/:id/toggle', (req, res) => {
    const id = req.params.id;
    inboxNotes = inboxNotes.map((n) => (n.id === id ? { ...n, resolved: !n.resolved } : n));
    persistNotes();
    const updated = inboxNotes.find((n) => n.id === id);
    if (updated) {
      void adminSaveDocument('inbox_notes', id, {
        ownerId: activeCloudOwnerId,
        ...updated,
      });
      void pgSaveNote(activeCloudOwnerId, updated);
    }
    res.json({ notes: inboxNotes });
  });

  app.delete('/api/notes/:id', (req, res) => {
    const id = req.params.id;
    inboxNotes = inboxNotes.filter((n) => n.id !== id);
    persistNotes();
    void adminDeleteDocument('inbox_notes', id);
    void pgDeleteNote(id);
    res.json({ notes: inboxNotes });
  });

  app.post('/api/antilink/test', (req, res) => {
    const text = String(req.body?.text || '');
    const matches = findMatchedLinks(text);
    res.json({
      hasLink: matches.length > 0,
      matches,
    });
  });

  app.get('/api/contacts', (_req, res) => {
    const contacts = collectDirectoryContacts();
    const groups = collectAllKnownGroupSummaries();
    res.json({
      connected: botStatus === 'connected',
      contacts,
      groups,
      lidMappingsCount: lidToPhoneCache.size,
    });
  });

  app.post('/api/directory/scan', async (_req, res) => {
    try {
      const scan = await runRealtimeDirectoryScan(currentSocket, 'dashboard');
      res.json({
        ok: true,
        connected: botStatus === 'connected',
        ...scan,
        contacts: collectDirectoryContacts(),
        groups: collectAllKnownGroupSummaries(),
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message || 'Directory scan failed.' });
    }
  });

  app.post('/api/contacts/save', async (req, res) => {
    try {
      const body = (req.body || {}) as {
        phone?: string;
        name?: string;
        startLongChat?: boolean;
        initialMessage?: string;
        note?: string;
      };
      const result = await saveUnsavedContactAndStartChat({
        phoneOrQuery: String(body.phone || ''),
        name: body.name ? String(body.name) : undefined,
        startLongChat: Boolean(body.startLongChat),
        initialMessage: body.initialMessage ? String(body.initialMessage) : undefined,
        note: body.note ? String(body.note) : undefined,
      });
      res.status(result.ok ? 200 : 400).json({
        ...result,
        contacts: collectDirectoryContacts(),
        config: botConfig,
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message || 'Could not save contact.' });
    }
  });

  app.get('/api/assistant/direct-commands', (_req, res) => {
    res.json({ commands: recentDirectCommands });
  });

  app.post('/api/assistant/direct-command', async (req, res) => {
    try {
      const body = (req.body || {}) as {
        actionType?: 'auto' | 'dm_knock' | 'group_mention';
        targetPhoneOrJid?: string;
        targetContactName?: string;
        groupJid?: string;
        mentionMembers?: Array<{ jid?: string; lid?: string; phone?: string; name?: string }>;
        instruction?: string;
        useAiCraft?: boolean;
        dryRun?: boolean;
      };

      const instruction = String(body.instruction || '').trim();
      if (!instruction) {
        res.status(400).json({ error: 'Command / instruction cannot be empty.' });
        return;
      }

      const useAiCraft = body.useAiCraft !== false;
      const dryRun = Boolean(body.dryRun);
      const directoryContacts = collectDirectoryContacts();

      // Determine Action Type ('dm_knock' vs 'group_mention')
      const requestedType = body.actionType || 'auto';
      const hasGroupCue =
        Boolean(body.groupJid) ||
        (Array.isArray(body.mentionMembers) && body.mentionMembers.length > 0) ||
        /(?:গ্রুপে|গ্রুপ|group|মেনশন|mention|@)/iu.test(instruction);

      let resolvedActionType: 'dm_knock' | 'group_mention' =
        requestedType === 'group_mention'
          ? 'group_mention'
          : requestedType === 'dm_knock'
            ? 'dm_knock'
            : hasGroupCue && !/(?:ইনবক্সে|inbox|dm)/iu.test(instruction)
              ? 'group_mention'
              : 'dm_knock';

      if (resolvedActionType === 'group_mention') {
        // Resolve Group JID & Name
        let resolvedGroupJid = String(body.groupJid || '').trim();
        let resolvedGroupName = '';
        const candidateGroups = collectAllKnownGroupSummaries();

        if (resolvedGroupJid) {
          resolvedGroupName =
            candidateGroups.find((g) => g.jid === resolvedGroupJid)?.name ||
            chatMemories[sanitizeId(resolvedGroupJid)]?.contactName ||
            resolvedGroupJid;
        } else {
          const lowerInst = instruction.toLowerCase();
          const matchedGrp = candidateGroups.find(
            (g) => g.name && g.name.length >= 2 && lowerInst.includes(g.name.toLowerCase())
          );
          if (matchedGrp) {
            resolvedGroupJid = matchedGrp.jid;
            resolvedGroupName = matchedGrp.name;
          }
        }

        if (!resolvedGroupJid) {
          res.status(400).json({
            error: 'কোন গ্রুপে মেনশন দেবেন তা সিলেক্ট করুন অথবা কমান্ডে গ্রুপের নাম লিখুন।',
          });
          return;
        }

        // Resolve Members to @mention
        const groupBucket = Object.values(knownGroupMembers[resolvedGroupJid] || {});
        const mentionTargets: Array<{ mentionJid: string; tagHandle: string; label: string }> = [];
        const addMentionCandidate = (m: { jid?: string; lid?: string; phone?: string; name?: string }) => {
          const normPhone = normalizePhoneForWa(m.phone || (isPhoneJid(m.jid) ? m.jid : ''));
          const matchedCached = groupBucket.find(
            (gm) =>
              (normPhone && normalizePhoneForWa(gm.phone) === normPhone) ||
              (m.jid && gm.jid === m.jid) ||
              (m.lid && gm.lid === m.lid)
          );
          const candidateJid =
            matchedCached?.lid && isLidJid(matchedCached.jid)
              ? matchedCached.lid
              : matchedCached?.jid ||
                m.jid ||
                m.lid ||
                (normPhone ? `${normPhone}@s.whatsapp.net` : '');
          if (!candidateJid) return;
          const tagDigits = candidateJid.split('@')[0].split(':')[0];
          const label = matchedCached?.name || m.name || (normPhone ? `+${normPhone}` : `@${tagDigits}`);
          if (!mentionTargets.some((x) => x.mentionJid === candidateJid)) {
            mentionTargets.push({
              mentionJid: candidateJid,
              tagHandle: `@${tagDigits}`,
              label,
            });
          }
        };

        if (Array.isArray(body.mentionMembers) && body.mentionMembers.length > 0) {
          for (const m of body.mentionMembers) {
            addMentionCandidate(m);
          }
        } else {
          // Auto-extract @mentions or phones or member names from freeform instruction
          const atMatches = [...instruction.matchAll(/@([^\s,!?]+)/g)].map((x) => x[1].toLowerCase());
          const lowerInst = instruction.toLowerCase();
          for (const gm of groupBucket) {
            const nameLower = gm.name.toLowerCase();
            const matchedAt = atMatches.some((tok) => nameLower.includes(tok) || (gm.phone && gm.phone.endsWith(tok)));
            const matchedName = gm.name.length >= 3 && !isDefaultNumericLabel(gm.name) && lowerInst.includes(nameLower);
            const matchedPhone = gm.phone && lowerInst.includes(gm.phone.slice(-10));
            if (matchedAt || matchedName || matchedPhone) {
              addMentionCandidate(gm);
            }
          }
          const phoneInText = instruction.match(/(?:\+?88)?01[3-9]\d{8}/);
          if (mentionTargets.length === 0 && phoneInText) {
            const pn = normalizePhoneForWa(phoneInText[0]);
            addMentionCandidate({ phone: pn, jid: `${pn}@s.whatsapp.net`, name: `+${pn}` });
          }
        }

        // If WhatsApp is live, align each mentionJid to exact group participant JID so WhatsApp blue @tag triggers reliably
        if (currentSocket && botStatus === 'connected' && mentionTargets.length > 0) {
          try {
            const meta = await withTimeout(
              currentSocket.groupMetadata(resolvedGroupJid),
              5_000,
              'Fetch groupMetadata for mention'
            );
            for (const target of mentionTargets) {
              const tPhone = normalizePhoneForWa(target.mentionJid.split('@')[0]);
              const livePart = meta.participants?.find((p) => {
                const pRaw = (p.id || '').split(':')[0];
                const pPn = normalizePhoneForWa((p as { phoneNumber?: string }).phoneNumber || (isPhoneJid(pRaw) ? pRaw : ''));
                return pRaw === target.mentionJid || (tPhone && pPn === tPhone);
              });
              if (livePart?.id) {
                const cleanPartJid = livePart.id.split(':')[0];
                target.mentionJid = cleanPartJid;
                target.tagHandle = `@${cleanPartJid.split('@')[0]}`;
              }
            }
          } catch {
            // proceed with cached JID
          }
        }

        const chatId = sanitizeId(resolvedGroupJid);
        const mem = await ensureChatMemoryHydrated(chatId, resolvedGroupJid, resolvedGroupName);
        const crafted = await generateDirectCommandText({
          keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
          groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
          openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
          huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
          onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
          settings: botConfig,
          actionType: 'group_mention',
          targetName: mentionTargets.map((m) => m.label).join(', ') || resolvedGroupName,
          groupName: resolvedGroupName,
          mentionTags: mentionTargets.map((m) => m.tagHandle),
          instruction,
          memory: mem,
          useAiCraft,
        });

        if (
          crafted.tokenUsage &&
          (crafted.providerUsed === 'gemini' ||
            crafted.providerUsed === 'groq' ||
            crafted.providerUsed === 'openrouter' ||
            crafted.providerUsed === 'huggingface')
        ) {
          tokenTelemetry.recordUsage({
            provider: crafted.providerUsed,
            model: crafted.tokenUsage.model,
            keySlot: crafted.keySlotUsed,
            category: 'command',
            promptTokens: crafted.tokenUsage.promptTokens,
            completionTokens: crafted.tokenUsage.completionTokens,
            totalTokens: crafted.tokenUsage.totalTokens,
          });
        }

        const mentionedJids = mentionTargets.map((m) => m.mentionJid);
        let deliveredLive = false;
        let deliveryNote = dryRun
          ? 'Preview ready (not sent yet).'
          : 'WhatsApp ডিসকানেক্ট অবস্থায় আছে—মেসেজ ড্রাফট তৈরি হয়েছে, কানেক্ট করে পাঠাতে পারবেন।';

        if (!dryRun && currentSocket && botStatus === 'connected') {
          if (botConfig.humanTypingEnabled) {
            void currentSocket.sendPresenceUpdate('composing', resolvedGroupJid).catch(() => {});
            await new Promise((r) => setTimeout(r, 700));
          }
          try {
            const sent = await sendTrackedMessage(
              currentSocket,
              resolvedGroupJid,
              {
                text: crafted.messageText,
                ...(mentionedJids.length > 0 ? { mentions: mentionedJids } : {}),
              },
              { bypassHarnessApproval: true }
            );
            if (sent) {
              deliveredLive = true;
              dailyReplyCount += 1;
              deliveryNote = `গ্রুপে সফলভাবে মেনশন সহ মেসেজ পাঠানো হয়েছে (${resolvedGroupName})।`;
            } else {
              deliveryNote = 'গ্রুপে মেসেজ পাঠানো যায়নি।';
            }

            await recordZeroTokenMediaExchange({
              chatJid: resolvedGroupJid,
              displayName: resolvedGroupName,
              isGroup: true,
              senderNameInGroup: botConfig.ownerName || 'Sir',
              incomingSummary: `[Owner Direct Command -> Group Mention]: ${instruction}`,
              replyText: crafted.messageText,
            });
          } finally {
            if (botConfig.humanTypingEnabled) {
              void currentSocket.sendPresenceUpdate('paused', resolvedGroupJid).catch(() => {});
            }
          }
        }

        const cmdRecord: DirectCommandLogItem = {
          id: `dcmd_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
          timestamp: new Date().toISOString(),
          actionType: 'group_mention',
          targetLabel: `${resolvedGroupName}${mentionTargets.length > 0 ? ` (${mentionTargets.map((m) => m.label).join(', ')})` : ''}`,
          targetJid: resolvedGroupJid,
          mentionedJids,
          instruction,
          messageSent: crafted.messageText,
          deliveredLive,
          usedAi: useAiCraft,
          providerUsed: crafted.providerUsed,
        };
        if (!dryRun) {
          recentDirectCommands.unshift(cmdRecord);
          if (recentDirectCommands.length > 30) recentDirectCommands.length = 30;
          pushLog(
            'autoreply',
            `Command · ${resolvedGroupName}`,
            `Group @Mention (${deliveredLive ? 'Live Sent' : 'Draft'}): ${crafted.messageText.slice(0, 80)}`,
            deliveredLive ? 'success' : 'info'
          );
        }

        res.json({
          ok: true,
          dryRun,
          deliveredLive,
          actionType: 'group_mention',
          targetLabel: cmdRecord.targetLabel,
          targetJid: resolvedGroupJid,
          mentionedJids,
          messageText: crafted.messageText,
          providerUsed: crafted.providerUsed,
          note: deliveryNote,
          commandRecord: cmdRecord,
        });
        return;
      }

      // DM Knock Resolution
      let rawTarget = String(body.targetPhoneOrJid || '').trim();
      let resolvedName = String(body.targetContactName || '').trim();
      let resolvedJid = '';

      if (rawTarget.includes('@')) {
        resolvedJid = rawTarget;
      } else if (rawTarget) {
        const pn = normalizePhoneForWa(rawTarget);
        if (pn.length >= 7) {
          resolvedJid = `${pn}@s.whatsapp.net`;
        } else {
          const matchedByName = directoryContacts.find((c) =>
            c.name.toLowerCase().includes(rawTarget.toLowerCase())
          );
          if (matchedByName) {
            resolvedJid = matchedByName.jid;
            resolvedName = resolvedName || matchedByName.name;
          }
        }
      }

      if (!resolvedJid) {
        const phoneInInst = instruction.match(/(?:\+?88)?01[3-9]\d{8}|\b\d{10,15}\b/);
        if (phoneInInst) {
          const pn = normalizePhoneForWa(phoneInInst[0]);
          resolvedJid = `${pn}@s.whatsapp.net`;
        } else {
          const lowerInst = instruction.toLowerCase();
          const matchedContact = directoryContacts.find(
            (c) => c.name.length >= 3 && !isDefaultNumericLabel(c.name) && lowerInst.includes(c.name.toLowerCase())
          );
          if (matchedContact) {
            resolvedJid = matchedContact.jid;
            resolvedName = resolvedName || matchedContact.name;
          }
        }
      }

      if (!resolvedJid) {
        res.status(400).json({
          error: 'যাকে ইনবক্স করবেন তার হোয়াটসঅ্যাপ নাম্বার সিলেক্ট করুন বা কমান্ডে স্পষ্ট নাম/নাম্বার লিখুন।',
        });
        return;
      }

      const targetDigits = extractPhoneDigitsOnly(resolvedJid);
      const directoryMatch = directoryContacts.find(
        (c) => c.jid === resolvedJid || (targetDigits && normalizePhoneForWa(c.phone) === normalizePhoneForWa(targetDigits))
      );
      if (!resolvedName) {
        resolvedName = directoryMatch?.name || (targetDigits ? `+${targetDigits}` : resolvedJid.split('@')[0]);
      }

      const chatId = sanitizeId(resolvedJid);
      const hist = await loadFullChronologicalHistory(chatId, resolvedJid, resolvedName, 32);
      const mem = hist.memory;
      const crafted = await generateDirectCommandText({
        keyPool: botConfig.aiAssistantEnabled ? geminiPool : null,
        groqReader: botConfig.aiAssistantEnabled ? groqReader : null,
        openRouterReader: botConfig.aiAssistantEnabled ? openRouterReader : null,
        huggingFaceReader: botConfig.aiAssistantEnabled ? huggingFaceReader : null,
        onKeyRotate: (rot) => tokenTelemetry.markGeminiSlotError(rot.fromSlot, rot.reason),
        settings: botConfig,
        actionType: 'dm_knock',
        targetName: resolvedName,
        instruction,
        memory: mem,
        fullChronologicalTurns: hist.turns,
        useAiCraft,
      });

      if (
        crafted.tokenUsage &&
        (crafted.providerUsed === 'gemini' ||
          crafted.providerUsed === 'groq' ||
          crafted.providerUsed === 'openrouter' ||
          crafted.providerUsed === 'huggingface')
      ) {
        tokenTelemetry.recordUsage({
          provider: crafted.providerUsed,
          model: crafted.tokenUsage.model,
          keySlot: crafted.keySlotUsed,
          category: 'command',
          promptTokens: crafted.tokenUsage.promptTokens,
          completionTokens: crafted.tokenUsage.completionTokens,
          totalTokens: crafted.tokenUsage.totalTokens,
        });
      }

      let deliveredLive = false;
      let deliveryNote = dryRun
        ? 'Preview ready (not sent yet).'
        : 'WhatsApp ডিসকানেক্ট অবস্থায় আছে—মেসেজ ড্রাফট তৈরি হয়েছে, কানেক্ট করে পাঠাতে পারবেন।';

      if (!dryRun && currentSocket && botStatus === 'connected') {
        if (botConfig.humanTypingEnabled) {
          void currentSocket.sendPresenceUpdate('composing', resolvedJid).catch(() => {});
          await new Promise((r) => setTimeout(r, 700));
        }
        try {
          const burst = await sendMicroBurstMessage(currentSocket, resolvedJid, crafted.messageText, {
            bypassHarnessApproval: true,
            microBurst: botConfig.microBurstReplyEnabled !== false,
            maxBubbles: 4,
          });
          if (burst.sentCount > 0) {
            deliveredLive = true;
            dailyReplyCount += burst.sentCount;
            deliveryNote = `${resolvedName}-এর ইনবক্সে সফলভাবে নক করা হয়েছে${burst.sentCount > 1 ? ` (${burst.sentCount}টি ছোট বাবল)` : ''}!`;
          } else {
            deliveryNote = `${resolvedName}-এর ইনবক্সে মেসেজ পাঠানো যায়নি।`;
          }

          await recordZeroTokenMediaExchange({
            chatJid: resolvedJid,
            displayName: resolvedName,
            isGroup: false,
            incomingSummary: `[Owner Direct Command -> DM Knock]: ${instruction}`,
            replyText: crafted.messageText,
          });
        } finally {
          if (botConfig.humanTypingEnabled) {
            void currentSocket.sendPresenceUpdate('paused', resolvedJid).catch(() => {});
          }
        }
      }

      const cmdRecord: DirectCommandLogItem = {
        id: `dcmd_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        timestamp: new Date().toISOString(),
        actionType: 'dm_knock',
        targetLabel: resolvedName,
        targetJid: resolvedJid,
        mentionedJids: [],
        instruction,
        messageSent: crafted.messageText,
        deliveredLive,
        usedAi: useAiCraft,
        providerUsed: crafted.providerUsed,
      };
      if (!dryRun) {
        recentDirectCommands.unshift(cmdRecord);
        if (recentDirectCommands.length > 30) recentDirectCommands.length = 30;
        pushLog(
          'autoreply',
          `Command · ${resolvedName}`,
          `DM Knock (${deliveredLive ? 'Live Sent' : 'Draft'}): ${crafted.messageText.slice(0, 80)}`,
          deliveredLive ? 'success' : 'info'
        );
      }

      res.json({
        ok: true,
        dryRun,
        deliveredLive,
        actionType: 'dm_knock',
        targetLabel: resolvedName,
        targetJid: resolvedJid,
        mentionedJids: [],
        messageText: crafted.messageText,
        providerUsed: crafted.providerUsed,
        note: deliveryNote,
        commandRecord: cmdRecord,
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message || 'Direct command execution failed.' });
    }
  });

  app.get('/api/assistant/self-chat', (_req, res) => {
    const rssMb = Math.round(process.memoryUsage().rss / (1024 * 1024));
    res.json({
      enabled: botConfig.selfChatCopilotEnabled !== false,
      zeroTokenOnly: botConfig.selfChatZeroTokenOnly !== false,
      connectedPhone: currentPairingPhone || extractDigits(currentSocket?.user?.id) || '',
      botStatus,
      memoryRssMb: rssMb,
      history: selfChatHistory.slice(-50),
      contactPolicies: botConfig.contactPolicies || [],
    });
  });

  app.post('/api/assistant/self-chat', async (req, res) => {
    try {
      const body = req.body as {
        text?: string;
        clear?: boolean;
        media?: SimulatedMediaInput;
      };
      if (body?.clear) {
        selfChatHistory = [];
        pendingSelfChatDraft = null;
        saveJsonFileAsync(SELF_CHAT_FILE, []);
        void pgDeleteChatMemory('__self_chat__');
        void adminDeleteDocument('bot_settings', 'self_chat_history');
        res.json({ ok: true, history: [], memoryRssMb: Math.round(process.memoryUsage().rss / (1024 * 1024)) });
        return;
      }
      const incomingText = String(body?.text || '').trim();
      const media = body?.media;
      if (!incomingText && !media) {
        res.status(400).json({ error: 'মেসেজ বা ভিডিও/মিডিয়া স্যাম্পল দিন।' });
        return;
      }

      const mediaInsight = media ? await analyzeSimulatedMediaZeroToken(media) : null;
      const result = await executeZeroTokenSelfChatTurn({
        incomingText: incomingText || mediaInsight?.caption || '',
        mediaInsight,
      });

      res.json({
        ok: true,
        replyText: result.replyText,
        actionSummary: result.actionSummary,
        tokensUsed: 0,
        memoryRssMb: Math.round(process.memoryUsage().rss / (1024 * 1024)),
        history: selfChatHistory.slice(-50),
        contactPolicies: botConfig.contactPolicies || [],
        config: botConfig,
      });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message || 'Self-Chat copilot failed.' });
    }
  });

  app.post('/api/assistant/contact-policies', (req, res) => {
    try {
      const body = req.body as { policies?: ContactPolicyEntry[] };
      if (!Array.isArray(body?.policies)) {
        res.status(400).json({ error: 'Invalid contact policies payload.' });
        return;
      }
      botConfig = normalizeConfig({
        ...botConfig,
        contactPolicies: body.policies,
        configUpdatedAt: new Date().toISOString(),
      });
      persistConfig(true);
      res.json({ ok: true, contactPolicies: botConfig.contactPolicies, config: botConfig });
    } catch (err) {
      res.status(500).json({ error: (err as Error).message || 'Failed saving contact policies.' });
    }
  });

  app.get('/api/media/stories', (_req, res) => {
    const dailyStats = getDailyReplyStats();
    const geminiStats = geminiPool.getStats();
    const openRouterStats = openRouterReader.getStats();
    const groqStats = groqReader.getStats();
    const huggingFaceStats = huggingFaceReader.getStats();
    const snap = tokenTelemetry.getSnapshot({
      whatsappUsedToday: dailyStats.count,
      whatsappDailyLimit: dailyStats.limit,
      configuredGeminiKeys: geminiStats.configuredKeysCount,
      geminiSlotCooldowns: geminiPool.getSlotCooldownStats(),
      openRouterConfiguredKeys: openRouterStats.configuredKeysCount,
      openRouterFreeModelsCount: openRouterStats.dynamicPool?.discoveredFreeModelsCount || 0,
      openRouterActiveModel:
        openRouterStats.dynamicPool?.activeFreeModel || openRouterStats.primaryModel,
      groqConfiguredKeys: groqStats.configuredKeysCount,
      groqModelsCount: groqStats.discoveredModelsCount,
      groqActiveModel: groqStats.activeModel,
      hfConfiguredKeys: huggingFaceStats.configuredKeysCount,
      hfModelsCount: huggingFaceStats.discoveredModelsCount,
      hfActiveModel: huggingFaceStats.activeModel,
    });
    res.json({
      stories: recentMediaStories,
      stats: snap.zeroTokenMedia,
    });
  });

  // --------------------------------------------------------------------------
  // Interactive Simulator (Supports Commands + AI Executive Assistant + Takeover + Zero-Token Media)
  // --------------------------------------------------------------------------
  app.post('/api/simulator/message', async (req, res) => {
    try {
      const body = req.body as SimulatorRequest;
      const text = String(body?.text || '').trim();
      const chatType = body?.chatType || 'private';
      const senderIsGroupAdmin = Boolean(body?.senderIsGroupAdmin);
      const groupJid = body?.groupJid || '120363041928374655@g.us';
      const contactJid = body?.contactJid || '8801700000000@s.whatsapp.net';
      const contactName = body?.contactName || 'Simulator Contact';
      const simMedia = body?.media;

      if (!text && !simMedia && chatType !== 'story') {
        res.status(400).json({ error: 'Message text or media sample cannot be empty.' });
        return;
      }

      const isGroup = chatType === 'group_bot_admin' || chatType === 'group_bot_non_admin';
      const botIsAdmin = chatType === 'group_bot_admin';
      const isSelf = chatType === 'self';
      const isStorySim = chatType === 'story' || simMedia?.kind?.startsWith('story_');

      // -1. Simulator Owner Self-Chat ("Message Yourself") with 0-Token Copilot & Video Mistake Diagnostics
      if (isSelf && !text.startsWith(PREFIX) && botConfig.selfChatCopilotEnabled !== false) {
        const mediaInsight = simMedia ? await analyzeSimulatedMediaZeroToken(simMedia) : null;
        const result = await executeZeroTokenSelfChatTurn({
          incomingText: text || mediaInsight?.caption || '',
          mediaInsight,
        });
        res.json({
          deleted: false,
          reply: result.replyText,
          note: `${result.actionSummary} · strictly 0 tokens`,
          mediaInsight: mediaInsight || undefined,
          tokensSpent: 0,
          ruleTriggered: 'OWNER_SELF_CHAT_COPILOT',
          config: botConfig,
        });
        return;
      }

      // 0. Zero-Token Story & Media Evaluation (when media preset / image / story mode is provided)
      if (simMedia || isStorySim) {
        const matchedStoryWhitelist = isStorySim
          ? findMatchingStoryWhitelistContact({
              jids: [contactJid, body?.senderJid],
              phone: extractPhoneDigitsOnly(contactJid || body?.senderJid),
              names: [contactName],
            })
          : null;

        if (isStorySim && botConfig.storyWhitelistMode === 'selected_only' && !matchedStoryWhitelist) {
          res.json({
            deleted: false,
            reply: null,
            note: `Story Skipped: "${contactName}" আপনার Custom Story Whitelist-এ যোগ করা নেই। শুধু সিলেক্টেড কন্টাক্টের স্টোরি দেখা ও ইনবক্সে মেসেজ পাঠানো হবে।`,
            ruleTriggered: 'STORY_WHITELIST_SKIPPED',
            tokensSpent: 0,
            config: botConfig,
          });
          return;
        }

        const mediaPayload: SimulatedMediaInput = simMedia
          ? {
              ...simMedia,
              kind:
                isStorySim && simMedia.kind === 'photo'
                  ? 'story_photo'
                  : isStorySim && simMedia.kind === 'video'
                    ? 'story_video'
                    : simMedia.kind,
              caption: simMedia.caption !== undefined ? simMedia.caption : text,
            }
          : {
              kind: 'story_text',
              caption: text,
            };
        const rawInsight = await analyzeSimulatedMediaZeroToken(mediaPayload);
        const insight = applyCustomPromptHintToInsight(rawInsight, matchedStoryWhitelist?.customPrompt || '');
        const simContext: 'dm' | 'group' | 'story' = isStorySim ? 'story' : isGroup ? 'group' : 'dm';
        const effectiveText = insight.compactContextLine;

        const useHybridAi =
          !botConfig.mediaZeroTokenReplyMode &&
          !isStorySim &&
          insight.caption.trim().length > 15 &&
          botConfig.aiAssistantEnabled &&
          (geminiPool.hasKeys() ||
            groqReader.hasKeys() ||
            openRouterReader.hasKeys() ||
            huggingFaceReader.hasKeys());

        if (isGroup && useHybridAi && botConfig.groupAiEnabled) {
          tokenTelemetry.recordZeroTokenMediaRead({
            kind: insight.kind,
            isStory: false,
            repliedWithZeroTokens: false,
          });
          const simGroupName = chatMemories[sanitizeId(groupJid)]?.contactName || 'Simulator Group';
          const decision = await runGroupCloneTurn({
            groupJid,
            groupName: simGroupName,
            senderName: contactName || 'Friend',
            senderJid: body?.senderJid || contactJid,
            incomingText: effectiveText,
            isDirectlyAddressed: true,
            canTextReply: true,
          });
          recordMediaStoryFeedItem({
            source: 'simulator',
            senderName: contactName,
            senderJid: groupJid,
            kind: insight.kind,
            sentiment: insight.sentiment,
            banglaSceneLabel: insight.banglaSceneLabel,
            compactContextLine: insight.compactContextLine,
            reactionSent: decision.reactionEmoji || insight.recommendedReaction,
            replySent: decision.replyText || '',
            replyMode: decision.providerUsed === 'offline_emotion' ? 'zero_token' : 'hybrid_text_ai',
          });
          res.json({
            deleted: false,
            reply: decision.replyText || null,
            reactionEmoji: decision.reactionEmoji || insight.recommendedReaction,
            mediaInsight: insight,
            providerUsed: decision.providerUsed,
            ruleTriggered: 'HYBRID_MEDIA_GROUP_CLONE',
            config: botConfig,
          });
          return;
        }

        if (!isGroup && !isStorySim && useHybridAi && botConfig.autoreply) {
          tokenTelemetry.recordZeroTokenMediaRead({
            kind: insight.kind,
            isStory: false,
            repliedWithZeroTokens: false,
          });
          const resTurn = await runExecutiveAssistantTurn({
            contactJid,
            contactName,
            incomingText: effectiveText,
          });
          recordMediaStoryFeedItem({
            source: 'simulator',
            senderName: contactName,
            senderJid: contactJid,
            kind: insight.kind,
            sentiment: insight.sentiment,
            banglaSceneLabel: insight.banglaSceneLabel,
            compactContextLine: insight.compactContextLine,
            reactionSent: insight.recommendedReaction,
            replySent: resTurn.replyText,
            replyMode: resTurn.usedFallback ? 'zero_token' : 'hybrid_text_ai',
          });
          res.json({
            deleted: false,
            reply: resTurn.replyText,
            reactionEmoji: insight.recommendedReaction,
            mediaInsight: insight,
            providerUsed: resTurn.providerUsed,
            ruleTriggered: 'HYBRID_MEDIA_DM_ASSISTANT',
            config: botConfig,
          });
          return;
        }

        // Default 100% Zero-Token Media Read + Zero-Token Text-Only SMS Reply
        const generated = generateZeroTokenMediaReply({
          insight,
          context: simContext,
          senderName: contactName,
          tone: botConfig.assistantTone,
          ownerName: botConfig.ownerName,
          previousReplies: getPreviousAssistantRepliesForChat(isGroup ? groupJid : contactJid),
        });
        tokenTelemetry.recordZeroTokenMediaRead({
          kind: insight.kind,
          isStory: isStorySim,
          repliedWithZeroTokens: true,
        });
        await recordZeroTokenMediaExchange({
          chatJid: isGroup ? groupJid : contactJid,
          displayName: contactName,
          isGroup,
          senderNameInGroup: isGroup ? contactName : undefined,
          incomingSummary: insight.compactContextLine,
          replyText: generated.replyText,
        });
        recordMediaStoryFeedItem({
          source: 'simulator',
          senderName: contactName,
          senderJid: isGroup ? groupJid : contactJid,
          kind: insight.kind,
          sentiment: insight.sentiment,
          banglaSceneLabel: insight.banglaSceneLabel,
          compactContextLine: insight.compactContextLine,
          reactionSent: generated.reactionEmoji,
          replySent: generated.replyText,
          replyMode: 'zero_token',
        });
        pushLog(
          'autoreply',
          `Simulator · ${contactName}`,
          `0-Token Media (${insight.banglaSceneLabel}) -> Text SMS Reply (0 Tokens Spent)`,
          'success'
        );
        res.json({
          deleted: false,
          reply: generated.replyText,
          reactionEmoji: generated.reactionEmoji,
          mediaInsight: insight,
          providerUsed: 'zero_token_media',
          tokensSpent: 0,
          ruleTriggered: 'ZERO_TOKEN_MEDIA_INTELLIGENCE',
          config: botConfig,
        });
        return;
      }

      // 1. Group Anti-Link Evaluation
      if (isGroup && botConfig.botGuardEnabled !== false && isGroupAntilinkEnabled(groupJid)) {
        const isAntiLinkCmd = text.toLowerCase().startsWith(`${PREFIX}antilink`);
        if (!isAntiLinkCmd && containsLink(text)) {
          const matches = findMatchedLinks(text);
          if (botIsAdmin && !senderIsGroupAdmin) {
            pushLog('antilink', 'Simulator Group', `Deleted link (${matches[0]})`, 'blocked');
            res.json({
              deleted: true,
              matchedLinks: matches,
              reply:
                botConfig.botModerationReplyEnabled !== false
                  ? '🚫 *Anti-Link Protection*\n@member, links are not allowed in this group. Your message has been deleted.'
                  : null,
              note:
                botConfig.botModerationReplyEnabled === false
                  ? 'Silent Delete Mode active: message deleted without posting a warning reply in group.'
                  : undefined,
              ruleTriggered: 'ANTILINK_DELETE',
              config: botConfig,
            });
            return;
          }
          if (!botIsAdmin) {
            res.json({
              deleted: false,
              matchedLinks: matches,
              reply: null,
              note: 'Link detected, but bot is NOT a group admin so WhatsApp prevents deletion.',
              ruleTriggered: 'ANTILINK_BOT_NOT_ADMIN',
              config: botConfig,
            });
            return;
          }
          if (senderIsGroupAdmin) {
            res.json({
              deleted: false,
              matchedLinks: matches,
              reply: null,
              note: 'Link detected, exempt because sender is a group admin.',
              ruleTriggered: 'ANTILINK_ADMIN_EXEMPT',
              config: botConfig,
            });
            return;
          }
        }
      }

      // 2. Prefix Commands
      if (text.startsWith(PREFIX)) {
        const withoutPrefix = text.slice(PREFIX.length).trim();
        const firstSpace = withoutPrefix.search(/\s+/);
        const command = (firstSpace === -1 ? withoutPrefix : withoutPrefix.slice(0, firstSpace)).toLowerCase();
        const argsText = firstSpace === -1 ? '' : withoutPrefix.slice(firstSpace).trim();

        if (command === 'ai' || command === 'gemini') {
          if (!argsText) {
            res.json({
              deleted: false,
              reply: `Please provide a prompt.\nExample: *${PREFIX}ai Explain quantum computing in 3 sentences*`,
              ruleTriggered: 'GEMINI_EMPTY_QUERY',
              config: botConfig,
            });
            return;
          }

          const aiReply = await askGemini(argsText);
          pushLog('gemini', 'Simulator', `Executed .${command} "${argsText.slice(0, 40)}"`, 'success');
          res.json({
            deleted: false,
            reply: aiReply,
            ruleTriggered: 'GEMINI_AI',
            config: botConfig,
          });
          return;
        }

        if (command === 'antilink') {
          if (!isGroup) {
            res.json({
              deleted: false,
              reply: '⚠️ The *.antilink* command can only be used inside WhatsApp groups.',
              ruleTriggered: 'ANTILINK_PRIVATE_REJECTED',
              config: botConfig,
            });
            return;
          }
          if (!senderIsGroupAdmin && !isSelf) {
            res.json({
              deleted: false,
              reply: '⛔ Only group admins can configure Anti-Link settings.',
              ruleTriggered: 'ANTILINK_UNAUTHORIZED',
              config: botConfig,
            });
            return;
          }
          const subArgs = argsText.toLowerCase().split(/\s+/);
          if (subArgs[0] === 'delete' && subArgs[1] === 'on') {
            botConfig.antilinkGroups[groupJid] = true;
            persistConfig();
            res.json({
              deleted: false,
              reply: '✅ *Anti-Link Delete Mode is now ON* for this group.',
              ruleTriggered: 'ANTILINK_ENABLED',
              config: botConfig,
            });
            return;
          }
          if (subArgs[0] === 'delete' && subArgs[1] === 'off') {
            botConfig.antilinkGroups[groupJid] = false;
            persistConfig();
            res.json({
              deleted: false,
              reply: '🛑 *Anti-Link Delete Mode is now OFF* for this group.',
              ruleTriggered: 'ANTILINK_DISABLED',
              config: botConfig,
            });
            return;
          }
          res.json({
            deleted: false,
            reply: `🛡️ *Anti-Link Status:* ${isGroupAntilinkEnabled(groupJid) ? 'ON' : 'OFF'}`,
            ruleTriggered: 'ANTILINK_STATUS',
            config: botConfig,
          });
          return;
        }

        if (command === 'autoreply') {
          const mode = argsText.toLowerCase();
          if (mode === 'on') {
            botConfig.autoreply = true;
            persistConfig();
            pushLog('autoreply', 'Simulator', 'Executed .autoreply on', 'success');
            res.json({
              deleted: false,
              reply: '✅ *Private Auto-Reply Assistant is now ON.*',
              ruleTriggered: 'AUTOREPLY_ENABLED',
              config: botConfig,
            });
            return;
          }
          if (mode === 'off') {
            botConfig.autoreply = false;
            persistConfig();
            pushLog('autoreply', 'Simulator', 'Executed .autoreply off', 'info');
            res.json({
              deleted: false,
              reply: '🛑 *Private Auto-Reply Assistant is now OFF.*',
              ruleTriggered: 'AUTOREPLY_DISABLED',
              config: botConfig,
            });
            return;
          }
          res.json({
            deleted: false,
            reply: `🤖 *Private Auto-Reply Status:* ${botConfig.autoreply ? 'ON' : 'OFF'}\nUsage: *${PREFIX}autoreply on* | *${PREFIX}autoreply off*`,
            ruleTriggered: 'AUTOREPLY_STATUS',
            config: botConfig,
          });
          return;
        }

        if (command === 'groupai') {
          if (!isGroup) {
            res.json({
              deleted: false,
              reply: '⚠️ The *.groupai* command can only be used inside WhatsApp groups.',
              ruleTriggered: 'GROUP_AI_PRIVATE_REJECTED',
              config: botConfig,
            });
            return;
          }
          const sub = argsText.toLowerCase().trim();
          if (sub === 'on') {
            botConfig.groupAiEnabled = true;
            botConfig.groupAiGroups[groupJid] = true;
            persistConfig();
            res.json({
              deleted: false,
              reply: `✅ *Group AI Clone is now ON* for this group (${botConfig.groupAiMode}).`,
              ruleTriggered: 'GROUP_AI_ENABLED',
              config: botConfig,
            });
            return;
          }
          if (sub === 'off') {
            botConfig.groupAiGroups[groupJid] = false;
            persistConfig();
            res.json({
              deleted: false,
              reply: '🛑 *Group AI Clone is now OFF* for this group.',
              ruleTriggered: 'GROUP_AI_DISABLED',
              config: botConfig,
            });
            return;
          }
          res.json({
            deleted: false,
            reply: `🎭 *Group AI Clone Status:* ${isGroupAiEnabledForGroup(groupJid) ? 'ON' : 'OFF'} (Mode: ${botConfig.groupAiMode})`,
            ruleTriggered: 'GROUP_AI_STATUS',
            config: botConfig,
          });
          return;
        }

        if (command === 'ping') {
          res.json({
            deleted: false,
            reply: '🏓 Pong! Bot is online and active.',
            ruleTriggered: 'PING',
            config: botConfig,
          });
          return;
        }

        if (command === 'help' || command === 'menu') {
          res.json({
            deleted: false,
            reply: [
              '🤖 *WhatsApp Gemini Assistant*',
              '',
              `*${PREFIX}ai <query>* — Ask Gemini AI`,
              `*${PREFIX}gemini <query>* — Ask Gemini AI`,
              `*${PREFIX}antilink delete on* — Enable group link deletion`,
              `*${PREFIX}antilink delete off* — Disable group link deletion`,
              `*${PREFIX}groupai on/off* — Enable Group AI Clone`,
              `*${PREFIX}autoreply on* — Enable private AI assistant`,
              `*${PREFIX}autoreply off* — Disable private AI assistant`,
              `*${PREFIX}ping* — Check bot responsiveness`,
            ].join('\n'),
            ruleTriggered: 'HELP',
            config: botConfig,
          });
          return;
        }

        res.json({
          deleted: false,
          reply: null,
          note: `Unrecognized command ".${command}". Ignored without triggering auto-reply.`,
          ruleTriggered: 'COMMAND_IGNORED',
          config: botConfig,
        });
        return;
      }

      // 3A. Group AI Clone Simulator Evaluation
      if (isGroup && isGroupAiEnabledForGroup(groupJid)) {
        const simSenderJid = body?.senderJid || contactJid;
        const simGroupPolicy = findMatchingContactPolicy({
          jids: [simSenderJid],
          phone: extractPhoneDigitsOnly(simSenderJid),
          names: [contactName],
        });
        if (simGroupPolicy?.mode === 'mute_ai') {
          res.json({
            deleted: false,
            reply: null,
            note: `Group Member Policy Active (Off/Mute): "${contactName}"-কে গ্রুপ AI থেকে মিউট রাখা হয়েছে (০ টোকেন)।`,
            ruleTriggered: 'GROUP_MEMBER_MUTED',
            tokensSpent: 0,
            config: botConfig,
          });
          return;
        }
        const simGroupName = chatMemories[sanitizeId(groupJid)]?.contactName || 'Simulator Group';
        const decision = await runGroupCloneTurn({
          groupJid,
          groupName: simGroupName,
          senderName: contactName || 'Friend',
          senderJid: simSenderJid,
          incomingText: text,
          isDirectlyAddressed: text.includes('@') || text.toLowerCase().includes((botConfig.ownerName || '').toLowerCase()),
          canTextReply: true,
        });
        res.json({
          deleted: false,
          reply: decision.replyText || null,
          reactionEmoji: decision.reactionEmoji || undefined,
          groupAction: decision.action,
          note: `Group Clone Action: ${decision.action}${decision.reactionEmoji ? ` (${decision.reactionEmoji})` : ''}${decision.matchedTargetName ? ` [Target: @${decision.matchedTargetName}]` : ''} — ${decision.reason}`,
          detectedDistrict: decision.detectedDistrict,
          providerUsed: decision.providerUsed,
          ruleTriggered: `GROUP_CLONE_${decision.action.toUpperCase()}`,
          config: botConfig,
        });
        return;
      }

      // 3B. Automated Private Inbox Assistant
      if (botConfig.autoreply) {
        if (chatType === 'private') {
          const simPolicy = findMatchingContactPolicy({
            jids: [contactJid],
            phone: extractPhoneDigitsOnly(contactJid),
            names: [contactName],
          });

          if (simPolicy?.mode === 'mute_ai') {
            recordPassiveIncomingTurn(contactJid, contactName, text, false);
            res.json({
              deleted: false,
              reply: null,
              note: `Contact Policy Active (Mute/Blocked): "${contactName}"-কে মিউট রাখা হয়েছে (০ টোকেন, কোনো রিপ্লাই পাঠানো হয়নি)।`,
              ruleTriggered: 'CONTACT_POLICY_MUTED',
              tokensSpent: 0,
              config: botConfig,
            });
            return;
          }

          if (simPolicy?.mode === 'hold_wait') {
            const mem = await ensureChatMemoryHydrated(sanitizeId(contactJid), contactJid, contactName);
            const prevReplies = (mem?.turns || []).filter((t) => t.role === 'assistant').slice(-5).map((t) => t.text);
            const holdReply = generateZeroTokenHoldReply({
              contactName,
              note: simPolicy.note,
              previousAssistantReplies: prevReplies,
              ownerName: botConfig.ownerName,
            });
            await recordZeroTokenMediaExchange({
              chatJid: contactJid,
              displayName: contactName,
              isGroup: false,
              incomingSummary: text,
              replyText: holdReply,
            });
            res.json({
              deleted: false,
              reply: holdReply,
              note: `Contact Policy Active (Hold/Wait): "${contactName}"-কে ০ টোকেনে ভদ্রভাবে আটকে/অপেক্ষায় রাখা হয়েছে।`,
              providerUsed: 'offline_emotion',
              ruleTriggered: 'CONTACT_POLICY_HOLD_WAIT',
              tokensSpent: 0,
              config: botConfig,
            });
            return;
          }

          const {
            replyText,
            detectedDistrict,
            noteCreated,
            usedFallback,
            providerUsed,
            keySlotUsed,
            fallbackReason,
          } = await runExecutiveAssistantTurn({
            contactJid,
            contactName,
            incomingText: text,
            contactPolicy: simPolicy ? { mode: simPolicy.mode, note: simPolicy.note } : undefined,
          });
          const simSummary =
            providerUsed === 'groq'
              ? `Groq Auto Failover (${detectedDistrict})`
              : providerUsed === 'openrouter'
                ? `OpenRouter Failover (${detectedDistrict})`
                : providerUsed === 'huggingface'
                  ? `HuggingFace Auto Failover (${detectedDistrict})`
                  : usedFallback || providerUsed === 'offline_emotion'
                    ? `Offline Emotion Engine (${fallbackReason || 'Fallback'})`
                    : `Replied (Gemini Key #${keySlotUsed || 1} · ${detectedDistrict})`;
          if ((usedFallback || providerUsed === 'offline_emotion') && botConfig.botStaticFallbackEnabled === false) {
            pushLog('autoreply', 'Simulator DM', `Skipped static/offline fallback (${fallbackReason || 'Static Fallback OFF'})`, 'info');
            res.json({
              deleted: false,
              reply: null,
              note: 'Bot Static/Offline Fallback Reply is OFF: AI was unavailable/disabled so no canned bot reply was sent.',
              detectedDistrict,
              noteCreated,
              usedFallback,
              providerUsed,
              keySlotUsed,
              ruleTriggered: 'STATIC_FALLBACK_SUPPRESSED',
              config: botConfig,
            });
            return;
          }
          pushLog('autoreply', 'Simulator DM', simSummary, usedFallback ? 'info' : 'success');
          res.json({
            deleted: false,
            reply: replyText,
            detectedDistrict,
            noteCreated,
            usedFallback,
            providerUsed,
            keySlotUsed,
            ruleTriggered:
              simPolicy?.mode === 'long_engage'
                ? 'CONTACT_POLICY_LONG_ENGAGE'
                : usedFallback
                  ? 'STATIC_AUTOREPLY'
                  : 'AI_EXECUTIVE_ASSISTANT',
            config: botConfig,
          });
          return;
        }

        if (chatType === 'self') {
          res.json({
            deleted: false,
            reply: null,
            note: 'Self-Chat Copilot is currently disabled in settings.',
            ruleTriggered: 'AUTOREPLY_SKIPPED_SELF',
            config: botConfig,
          });
          return;
        }

        if (isGroup) {
          res.json({
            deleted: false,
            reply: null,
            note: 'Private auto-reply skipped in group. Enable Group AI Clone for this Group JID or run .groupai on to test Group Clone behavior.',
            ruleTriggered: 'AUTOREPLY_SKIPPED_GROUP',
            config: botConfig,
          });
          return;
        }
      }

      res.json({
        deleted: false,
        reply: null,
        note: 'No command, link violation, or active auto-reply rule matched. Enable .autoreply on to test the AI assistant.',
        ruleTriggered: 'NO_OP',
        config: botConfig,
      });
    } catch (err) {
      const message = (err as Error)?.message || 'Simulator error';
      pushLog('simulator', 'Gemini/Router', message, 'error');
      res.status(500).json({ error: message });
    }
  });

  app.get('/api/source-files', (_req, res) => {
    const fileList = ['index.js', 'package.json', 'render.yaml', '.env.example', '.gitignore', 'README.md'];
    const files = fileList
      .filter((name) => fs.existsSync(path.join(BOT_SOURCE_DIR, name)))
      .map((name) => ({
        name,
        content: fs.readFileSync(path.join(BOT_SOURCE_DIR, name), 'utf8'),
      }));
    res.json({ files });
  });

  // Dedicated 24/7 Self-Ping Keep-Alive Engine (prevents Render / Cloud inactivity sleep)
  selfPingEngine = new SelfPingEngine({
    port: PORT,
    enabled: botConfig.selfPingEnabled !== false,
    intervalMs: botConfig.selfPingIntervalMs,
    customUrl: botConfig.selfPingCustomUrl,
    learnedPublicBaseUrl,
    onLog: (outcome, summary) => pushLog('system', 'Self-Ping Engine', summary, outcome),
  });

  getRuntimeSelfPingSnapshot = () => selfPingEngine!.getSnapshot();

  // Ultra-lightweight wake/keep-alive endpoints (<1ms, zero heavy telemetry)
  app.get(['/ping', '/healthz'], (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      engine: 'self-ping',
      uptimeSec: Math.round(process.uptime()),
      memoryMb: Math.round(process.memoryUsage().rss / (1024 * 1024)),
      botStatus,
      ts: new Date().toISOString(),
    });
  });

  app.head(['/ping', '/healthz'], (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.status(200).end();
  });

  app.get('/health', (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      status: 'ok',
      uptimeSec: Math.round(process.uptime()),
      memoryMb: Math.round(process.memoryUsage().rss / (1024 * 1024)),
      botStatus,
      connectedUser: currentSocket?.user?.id || null,
      geminiKeyPool: geminiPool.getStats(),
      groq: groqReader.getStats(),
      openRouter: openRouterReader.getStats(),
      huggingFace: huggingFaceReader.getStats(),
      humanPacing: {
        autoPacingEnabled: botConfig.humanAutoPacingEnabled !== false,
        burstDebounceEnabled: botConfig.burstDebounceEnabled !== false,
        pendingBurstsCount: dmBurstDebouncer.size(),
      },
      antiBanGuards: {
        delayedBlueTickEnabled: true,
        gaussianJitterEnabled: true,
        pendingReadReceipts: pendingReadReceiptTimers.size,
        rateLimiter: outboundRateLimiter.getStats(),
        similarityGuard: outboundSimilarityGuard.getStats(),
        whisperVoice: {
          available: groqReader.hasKeys(),
          model: 'whisper-large-v3',
          transcriptionsCount: whisperTranscriptionsCount,
          lastLatencyMs: whisperLastLatencyMs,
        },
        deafSessionHealth: {
          socketConnectedAtMs,
          lastInboundEventAtMs,
          inboundEventsCount,
        },
      },
      adaptiveLearning: {
        styleLearningEnabled: botConfig.styleLearningEnabled !== false,
        smartEscalationEnabled: botConfig.smartEscalationEnabled !== false,
        ...(() => {
          const st = adaptiveEngine.getStatusSnapshot();
          return {
            observedOwnerMessages: st.globalVoice.observedMessages,
            learnedContactsCount: st.learnedContactsCount,
            correctionsCount: st.correctionsCount,
            avgConfidence: st.metrics.avgConfidence,
            overrideRatePct: st.metrics.overrideRatePct,
            duplicateActionsBlocked: st.metrics.duplicateActionsBlocked,
            escalationsTriggered: st.metrics.escalationsTriggered,
          };
        })(),
      },
      cognitiveMemory: {
        cognitiveReflectionEnabled: botConfig.cognitiveReflectionEnabled !== false,
        ...cognitiveEngine.getStatusSnapshot(),
        conditionalVision: {
          enabled: botConfig.conditionalVisionEnabled !== false,
          maxBytes: CONDITIONAL_VISION_MAX_BYTES,
          analysesCount: visionAnalysesCount,
          lastLatencyMs: visionLastLatencyMs,
        },
      },
      postgres: getPostgresStatus(),
      firestore: getFirestoreAdminDiagnostics(),
      clientBots: clientBotManager.getSummaryCounts(),
      watchdog: selfHealingWatchdog ? selfHealingWatchdog.getStatus() : null,
      mobileOffload: mobileOffloadQueue.getStatusSnapshot(),
      harnesses: harnessSuite.getCompactHealthSummary(),
      realtimeHub: (() => {
        const st = realtimeHub.getStatusSnapshot();
        return {
          channelsCount: st.channelsCount,
          realtimeFeedCount: st.realtimeFeedCount,
          mediaVaultCount: st.mediaVaultCount,
          pendingSchedulesCount: st.pendingSchedulesCount,
          antiBadWordGroupsCount: st.antiBadWordGroupsCount,
          antiStickerGroupsCount: st.antiStickerGroupsCount,
        };
      })(),
      selfPing: selfPingEngine ? selfPingEngine.getSnapshot() : getRuntimeSelfPingSnapshot(),
    });
  });

  app.head('/health', (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.status(200).end();
  });

  const distDir = path.resolve('./dist');
  const hasBuiltDist = fs.existsSync(path.join(distDir, 'index.html'));

  app.all('/api/*', (_req, res) => {
    res.status(404).json({ error: 'API route not found.' });
  });

  if (process.env.NODE_ENV === 'production' && hasBuiltDist) {
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  } else {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  }

  const cleanupTimer = setInterval(pruneRuntimeCaches, 10 * 60 * 1000);
  cleanupTimer.unref?.();

  // Periodic real-time contact/group/LID directory scan every 5 minutes when WhatsApp is connected
  const directoryScanTimer = setInterval(() => {
    if (isShuttingDown || !currentSocket || botStatus !== 'connected') return;
    void runRealtimeDirectoryScan(currentSocket, 'periodic_5m');
  }, 5 * 60 * 1000);
  directoryScanTimer.unref?.();

  // Background cognitive reflection consolidation every 6 hours (0 tokens)
  const cognitiveReflectionTimer = setInterval(() => {
    if (isShuttingDown || botConfig.cognitiveReflectionEnabled === false) return;
    try {
      cognitiveEngine.runReflectionSweep(
        Object.values(chatMemories).map((m) => ({
          contactJid: m.contactJid,
          contactName: m.contactName,
          turns: m.turns || [],
        }))
      );
    } catch {
      // non-fatal
    }
  }, 6 * 60 * 60 * 1000);
  cognitiveReflectionTimer.unref?.();

  let isDispatchingSchedules = false;
  const scheduleDispatcherTimer = setInterval(() => {
    if (isDispatchingSchedules || isShuttingDown || !currentSocket || botStatus !== 'connected') return;

    // Auto Morning (09:00) & Night (22:00) Zero-Token Daily Briefing to Owner Self-Chat
    if (botConfig.dailyBriefingEnabled !== false) {
      const { dateKey, slot } = getDhakaBriefingSlot();
      if (slot) {
        const briefKey = `${dateKey}_${slot}`;
        if (adaptiveEngine.tryAcquireIdempotencyKey('daily_briefing', briefKey, 36 * 60 * 60_000)) {
          const myPn = normalizePhoneForWa(currentSocket.user?.id || currentPairingPhone);
          if (myPn) {
            const selfJid = `${myPn}@s.whatsapp.net`;
            const briefText = buildLiquidBriefingText(slot);
            const fp = `${selfJid}|${briefText.slice(0, 80)}`;
            recentSelfBotTextCache.set(fp, Date.now() + 25_000);
            void sendTrackedMessage(currentSocket, selfJid, { text: briefText })
              .then(() => {
                recordSelfChatTurn({
                  role: 'assistant',
                  text: briefText,
                  actionSummary: `Auto Daily Briefing (${slot})`,
                });
                pushLog('autoreply', 'Daily Briefing', `Sent ${slot} zero-token briefing (${dateKey})`, 'success');
              })
              .catch(() => {
                adaptiveEngine.releaseIdempotencyKey('daily_briefing', briefKey);
              });
          } else {
            adaptiveEngine.releaseIdempotencyKey('daily_briefing', briefKey);
          }
        }
      }
    }

    const due = realtimeHub.getDueScheduledMessages();
    if (due.length === 0) return;
    isDispatchingSchedules = true;
    void (async () => {
      try {
        for (const item of due.slice(0, 5)) {
          if (isShuttingDown || !currentSocket || botStatus !== 'connected') break;
          const idemKey = `${item.id}_${item.scheduledAtMs}`;
          if (!adaptiveEngine.tryAcquireIdempotencyKey('schedule', idemKey, 12 * 60 * 60_000)) {
            adaptiveEngine.recordDecisionAudit({
              channel: 'schedule',
              chatJid: item.targetJid,
              label: item.targetName,
              providerUsed: 'scheduler_idempotency',
              latencyMs: 0,
              stateBefore: 'idle',
              stateAfter: 'idle',
              priorityTier: 'normal',
              slaScore: 40,
              confidenceScore: 100,
              escalationAction: 'send_normally',
              pronounApplied: 'unknown',
              styleHintsCount: 0,
              correctionsAppliedCount: 0,
              decisionReason: `Duplicate schedule blocked (#${item.id})`,
              outcome: 'dedup_blocked',
            });
            continue;
          }
          try {
            const schedStart = Date.now();
            await sendTrackedMessage(
              currentSocket,
              item.targetJid,
              { text: item.messageText },
              { bypassHarnessApproval: true }
            );
            realtimeHub.markScheduledSent(item.id, true);
            dailyReplyCount += 1;
            adaptiveEngine.recordDecisionAudit({
              channel: 'schedule',
              chatJid: item.targetJid,
              label: item.targetName,
              providerUsed: 'scheduler',
              latencyMs: Date.now() - schedStart,
              stateBefore: 'idle',
              stateAfter: 'idle',
              priorityTier: 'normal',
              slaScore: 50,
              confidenceScore: 98,
              escalationAction: 'send_normally',
              pronounApplied: 'unknown',
              styleHintsCount: 0,
              correctionsAppliedCount: 0,
              decisionReason: `Scheduled message sent (#${item.id})`,
              outcome: 'sent',
            });
            pushLog(
              'autoreply',
              `Schedule · ${item.targetName}`,
              `Sent scheduled WA message (#${item.id}): ${item.messageText.slice(0, 60)}`,
              'success'
            );
          } catch (err) {
            adaptiveEngine.releaseIdempotencyKey('schedule', idemKey);
            const errMsg = (err as Error).message || 'send failed';
            realtimeHub.markScheduledSent(item.id, false, errMsg);
            pushLog('autoreply', `Schedule · ${item.targetName}`, `Failed (#${item.id}): ${errMsg}`, 'error');
          }
          await sleep(1200);
        }
      } finally {
        isDispatchingSchedules = false;
      }
    })();
  }, 15_000);
  scheduleDispatcherTimer.unref?.();

  const httpServer = app.listen(PORT, '0.0.0.0', () => {
    console.log(`[WaNexus] Control Plane & Bot Studio running on http://0.0.0.0:${PORT}`);

    // #104 Automated Boot Smoke & Integrity Audit
    const bootAudit = harnessSuite.runSmokeIntegrityCheck();
    console.log(
      `[HarnessSuite104] Boot audit: ${bootAudit.ok ? 'OK' : 'ISSUES'} (${bootAudit.uniqueIds}/${bootAudit.total} harnesses, ${bootAudit.phasesCovered} phases, gaps=${bootAudit.missingNumbers.length})`
    );
    pushLog(
      'system',
      'Harness #104 Boot Audit',
      `Verified ${bootAudit.uniqueIds}/${bootAudit.total} harnesses (${bootAudit.phasesCovered} phases, gaps=${bootAudit.missingNumbers.length}).`,
      bootAudit.ok ? 'success' : 'error'
    );

    // Connect Adaptive Self-Learning Engine to PostgreSQL (optional) & hydrate saved style brain
    adaptiveEngine.setPersistenceHooks({
      saveStateSnapshot: (snap) => pgSaveLearningState(activeCloudOwnerId, snap),
      appendAuditEntry: (entry) => pgAppendDecisionAudit(activeCloudOwnerId, entry),
    });
    if (isPostgresConfigured()) {
      void pgLoadLearningState(activeCloudOwnerId)
        .then((ext) => {
          if (ext) adaptiveEngine.hydrateFromExternalState(ext);
        })
        .catch(() => {});
    }

    // Connect 4-Layer Cognitive Memory Engine to PostgreSQL (optional) & hydrate saved timeline/facts
    cognitiveEngine.setPersistenceHooks({
      saveSnapshot: (snap) => pgSaveCognitiveState(activeCloudOwnerId, snap),
    });
    if (isPostgresConfigured()) {
      void pgLoadCognitiveState(activeCloudOwnerId)
        .then((ext) => {
          if (ext) cognitiveEngine.hydrateFromExternalState(ext);
        })
        .catch(() => {});
    }

    // Connect Conversational Missions Engine to PostgreSQL (optional) & hydrate saved missions
    chatMissionEngine.setExternalPersistHook((snap) => {
      void pgSaveChatMissionsState(activeCloudOwnerId, snap as unknown as Record<string, unknown>);
    });
    if (isPostgresConfigured()) {
      void pgLoadChatMissionsState(activeCloudOwnerId)
        .then((ext) => {
          if (ext) chatMissionEngine.hydrateFromExternalState(ext);
        })
        .catch(() => {});
    }

    // Hydrate Liquid Control Undo snapshots & audit history from Firestore (non-blocking)
    void liquidControlEngine.hydrateFromCloud(true).catch(() => {});

    // Start Self-Ping Keep-Alive Engine so Render / Cloud instance stays awake 24/7
    selfPingEngine?.start();

    const applyHydratedRuntimeAndResume = async () => {
      if (cloudLearnedPublicBaseUrl) {
        selfPingEngine?.setLearnedPublicBaseUrl(cloudLearnedPublicBaseUrl);
      }
      selfPingEngine?.configure({
        enabled: botConfig.selfPingEnabled !== false,
        intervalMs: botConfig.selfPingIntervalMs,
        customUrl: botConfig.selfPingCustomUrl,
      });
      await restoreCredsFromCloudIfMissing();
      if (isShuttingDown || manualDisconnect) return;
      if (botStatus === 'connected' || botStatus === 'connecting' || connectionAttemptInFlight) return;
      const credsPath = path.join(AUTH_DIR, 'creds.json');
      if (fs.existsSync(credsPath)) {
        try {
          const creds = JSON.parse(fs.readFileSync(credsPath, 'utf8'));
          if (creds?.registered) {
            pushLog('pairing', 'Baileys', 'Resuming existing WhatsApp session...', 'info');
            await startBaileysConnection().catch((err) => {
              lastBotError = (err as Error).message;
              connectingStartedAtMs = 0;
              botStatus = 'disconnected';
              pushLog('pairing', 'Baileys', `Auto-resume failed: ${lastBotError}`, 'error');
            });
          }
        } catch {
          // ignore malformed creds.json
        }
      }
    };

    // Wait up to 12s for cloud hydration without blocking HTTP server port binding, then auto-resume WhatsApp
    let hydrationSettled = false;
    void hydrationPromise
      .then(async () => {
        const wasLate = hydrationSettled;
        hydrationSettled = true;
        if (wasLate) {
          await applyHydratedRuntimeAndResume();
        }
      })
      .catch(() => {
        hydrationSettled = true;
      });

    Promise.race([hydrationPromise, sleep(12_000)])
      .then(async () => {
        hydrationSettled = true;
        await applyHydratedRuntimeAndResume();
      })
      .catch(() => {});

    // Initialize Zero-AI Multi-Number Client Bots independently after primary boot
    void clientBotManager.init();
  });

  function gracefulShutdown(signal: string) {
    if (isShuttingDown) return;
    isShuttingDown = true;
    console.log(`[WaNexus] Received ${signal}, shutting down cleanly...`);

    cancelReconnectTimer();
    if (credsBackupTimer) clearTimeout(credsBackupTimer);
    selfPingEngine?.stop();
    autonomousAgentEngine?.stopScheduler();
    selfHealingWatchdog?.stop();
    clearInterval(cleanupTimer);
    clearInterval(directoryScanTimer);
    clearInterval(cognitiveReflectionTimer);
    clearInterval(scheduleDispatcherTimer);
    dmBurstDebouncer.clearAll();
    clearPendingReadReceiptTimers();

    if (currentSocket) {
      try {
        currentSocket.end(undefined);
      } catch {
        // ignore close errors
      }
      currentSocket = null;
    }

    clientBotManager.shutdown();
    harnessSuite.persistNow();
    realtimeHub.persistNow();
    chatScannerAnchors.persistNow();
    chatMissionEngine.persistNow();
    liquidControlEngine.persistNow();
    adaptiveEngine.stop();
    cognitiveEngine.stop();
    void pgClosePool();
    httpServer.close(() => process.exit(0));
    const forceExit = setTimeout(() => process.exit(0), 3000);
    forceExit.unref?.();
  }

  process.on('SIGINT', () => gracefulShutdown('SIGINT'));
  process.on('SIGTERM', () => gracefulShutdown('SIGTERM'));
}

bootstrap().catch((err) => {
  console.error('[WaNexus] Fatal server startup error:', err);
  process.exit(1);
});
