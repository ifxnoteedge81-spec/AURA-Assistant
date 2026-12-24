// ============================================================================
// WaNexus Adaptive Algorithm Engine (v1.0)
// Combines the highest-value Universal (12-step) + WhatsApp A-to-Z layers
// tailored strictly for personal WhatsApp (Baileys), WITHOUT Cloud API bloat:
//
// 1. Personal Style & Continual Self-Learning Memory (Drift-Guarded!)
//    - Passive observation of Owner's real `fromMe` messages (never bot echoes)
//    - Global Owner Voice Fingerprint + strictly isolated Per-Contact Persona Cards
//    - Pronoun register learning (তুই / তুমি / আপনি) with frequency thresholds
//    - Automatic Takeover Diff & Explicit Self-Chat Do/Don't Correction Learning
//    - Anti-mirroring & secret/PII sanitization filters
//
// 2. Conversation State Machine, Priority/SLA Scoring & Smart Escalation
//    - Per-contact state tracker (idle -> greeting -> gathering -> scheduling/
//      payment/complaint/awaiting_owner_approval -> closing)
//    - Priority & SLA score (0..100: critical / high / normal / low)
//    - Pre-send Confidence Score (0..100) + Escalation Gate:
//      • send_normally
//      • send_safe_holding (no hallucinated promises on money/legal/low conf.)
//      • escalate_to_self_chat (asks owner with context snippet!)
//
// 3. Idempotency Locks, Transaction Guards & Masked Decision Audit Log
//    - TTL-backed persistent idempotency keys (prevents double schedules/actions)
//    - In-flight per-chat lock against concurrent race conditions
//    - Bounded, masked Decision Audit Log (500 ring buffer + optional Postgres)
//    - Calibration & Feedback KPIs (override rate, avg confidence, dupes blocked)
// ============================================================================

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import {
  computeSmartConversationPacing,
  type ConversationDepthMode,
} from './humanPacing.ts';

export type PronounRegister = 'tui' | 'tumi' | 'apni' | 'mixed' | 'unknown';
export type RelationshipTier =
  | 'inner_circle'
  | 'family'
  | 'friend'
  | 'colleague'
  | 'client_vip'
  | 'unknown';
export type ConversationState =
  | 'idle'
  | 'greeting'
  | 'gathering_info'
  | 'scheduling_or_meeting'
  | 'payment_or_money'
  | 'complaint_or_urgent'
  | 'awaiting_owner_approval'
  | 'closing';
export type PriorityTier = 'critical' | 'high' | 'normal' | 'low';
export type EscalationAction =
  | 'send_normally'
  | 'send_safe_holding'
  | 'escalate_to_self_chat';

export interface OwnerVoiceFingerprint {
  observedMessages: number;
  totalWords: number;
  avgWordsPerReply: number;
  banglaScriptCount: number;
  banglishCount: number;
  englishCount: number;
  emojiRepliesCount: number;
  exclamationCount: number;
  questionCount: number;
  dariCount: number;
  emojiCounts: Record<string, number>;
  candidatePhrases: Record<string, number>;
  promotedPhrases: string[];
  preferredAckWords: Record<string, number>;
  lastObservedAt: string | null;
}

export interface ContactPersonaCard {
  chatId: string;
  contactJid: string;
  displayName: string;
  relationshipTier: RelationshipTier;
  pronounCounts: { tui: number; tumi: number; apni: number };
  preferredPronoun: PronounRegister;
  pronounConfidence: number; // 0..100
  observedOwnerReplies: number;
  avgOwnerWords: number;
  emojiRate: number; // 0..1
  topEmojis: Record<string, number>;
  candidatePhrases: Record<string, number>;
  promotedPhrases: string[];
  customOwnerNote: string;
  lastSenderMood: 'calm' | 'happy' | 'joking' | 'hurried' | 'upset';
  lastUpdatedAt: string;
}

export interface CorrectionRuleRecord {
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

export interface ConversationStateRecord {
  chatId: string;
  state: ConversationState;
  lastTransitionAtMs: number;
  turnCountInState: number;
  openTopic: string;
  urgencyScore: number;
}

export interface DecisionAuditEntry {
  id: string;
  timestamp: string;
  channel: 'dm' | 'group' | 'story' | 'self' | 'schedule' | 'action';
  chatHash: string;
  label: string;
  providerUsed: string;
  latencyMs: number;
  stateBefore: ConversationState;
  stateAfter: ConversationState;
  priorityTier: PriorityTier;
  slaScore: number;
  confidenceScore: number;
  escalationAction: EscalationAction;
  pronounApplied: PronounRegister;
  styleHintsCount: number;
  correctionsAppliedCount: number;
  decisionReason: string;
  outcome: 'sent' | 'holding' | 'escalated' | 'dedup_blocked' | 'silent' | 'failed';
}

export interface CalibrationMetrics {
  totalDecisions: number;
  autoRepliesSent: number;
  holdingRepliesSent: number;
  escalationsTriggered: number;
  ownerTakeoverCorrections: number;
  explicitCorrectionsLearned: number;
  duplicateActionsBlocked: number;
  idempotencyHits: number;
  confidenceScoreSum: number;
  latencyMsSum: number;
  lastCalibratedAt: string | null;
}

interface PendingBotReplySnapshot {
  text: string;
  timestampMs: number;
  contactName: string;
}

interface PersistedLearningBrain {
  version: number;
  globalVoice: OwnerVoiceFingerprint;
  contactCards: Record<string, ContactPersonaCard>;
  corrections: CorrectionRuleRecord[];
  states: Record<string, ConversationStateRecord>;
  idempotencyKeys: Record<string, number>; // "scope:key" -> expireAtMs
  auditLogs: DecisionAuditEntry[];
  metrics: CalibrationMetrics;
  updatedAt: string;
}

export interface UnifiedIdentityNode {
  jid: string;
  lid?: string;
  phone: string;
  name: string;
  isGroup?: boolean;
  saved?: boolean;
}

export interface PreSendDecisionEvaluation {
  canonicalJid: string;
  stateBefore: ConversationState;
  stateAfter: ConversationState;
  conversationMode: ConversationDepthMode;
  recommendedCooldownMs: number;
  recommendedDelayMs: number;
  depthPromptGuidance: string;
  priorityTier: PriorityTier;
  slaScore: number;
  confidenceScore: number;
  escalationAction: EscalationAction;
  reasons: string[];
  safeHoldingReply?: string;
  escalationAlertText?: string;
}

export interface StylePromptContext {
  promptBlock: string;
  pronounApplied: PronounRegister;
  relationshipTier: RelationshipTier;
  styleHintsCount: number;
  correctionsAppliedCount: number;
}

export interface AdaptiveEnginePersistenceHooks {
  saveStateSnapshot?: (snapshotJson: Record<string, unknown>) => Promise<void> | void;
  appendAuditEntry?: (entry: DecisionAuditEntry) => Promise<void> | void;
}

const DEFAULT_STORE_PATH = './bot-learning-brain.json';
const MAX_CONTACT_CARDS = 400;
const MAX_CORRECTIONS = 160;
const MAX_AUDIT_LOGS = 500;
const MAX_IDEMPOTENCY_KEYS = 800;
const MAX_CANDIDATE_PHRASES = 60;
const MIN_PHRASE_REPEAT_TO_PROMOTE = 2;
const STATE_IDLE_EXPIRY_MS = 18 * 60 * 60_000; // 18 hours
const TAKEOVER_CORRECTION_WINDOW_MS = 12 * 60_000; // 12 min after bot reply

const SECRET_REDACT_PATTERNS: RegExp[] = [
  /AIza[0-9A-Za-z_-]{20,}/g,
  /sk-[0-9A-Za-z_-]{16,}/g,
  /gsk_[0-9A-Za-z_-]{16,}/g,
  /hf_[0-9A-Za-z_-]{16,}/g,
  /\b\d{4,8}\b(?=\s*(?:is your|হলো তোমার|ওটিপি|otp|pin|code|কোড))/gi,
];

const PROFANITY_BLOCK_REGEX =
  /\b(?:fuck|shit|bitch|asshole|bastard|motherfucker|madarchod|magi|khanki|choda|chod|baler|gandu|harami|bokachoda)\b|(?:মাদারচোদ|খানকি|মাগি|চোদা|বালের|গান্ডু|বোকাচোদা|হারামি)/iu;

const EMOJI_REGEX = /\p{Extended_Pictographic}/gu;

const STOP_PHRASES = new Set([
  'ok', 'okay', 'k', 'hmm', 'hm', 'yes', 'no', 'hi', 'hello', 'hey',
  'হাই', 'হ্যালো', 'ওকে', 'হুম', 'জি', 'জ্বি', 'হ্যাঁ', 'না', 'আচ্ছা',
]);

export function redactForLearningOrAudit(raw: string, maxLen = 220): string {
  let clean = String(raw || '').trim();
  if (!clean) return '';
  for (const pat of SECRET_REDACT_PATTERNS) {
    clean = clean.replace(pat, '[REDACTED]');
  }
  clean = clean.replace(/\+?\d{10,15}/g, (m) => `${m.slice(0, 4)}****${m.slice(-2)}`);
  clean = clean.replace(/\s+/g, ' ');
  return clean.length > maxLen ? `${clean.slice(0, maxLen)}…` : clean;
}

export function hashChatKey(chatId: string): string {
  return crypto.createHash('sha256').update(String(chatId || 'unknown')).digest('hex').slice(0, 12);
}

export function sanitizeChatKey(raw: string): string {
  return String(raw || 'unknown').replace(/[^a-zA-Z0-9._@-]/g, '_').slice(0, 96);
}

export function containsSensitiveOrUnsafeForLearning(text: string): boolean {
  const clean = String(text || '').trim();
  if (!clean || clean.length < 2) return true;
  if (PROFANITY_BLOCK_REGEX.test(clean)) return true;
  if (/AIza|sk-or-|gsk_|hf_|BEGIN\s+PRIVATE|password|পাসওয়ার্ড|otp|ওটিপি/i.test(clean)) return true;
  if (/https?:\/\/\S{20,}/i.test(clean)) return true;
  return false;
}

export function detectPronounRegister(text: string): PronounRegister {
  const clean = String(text || '').toLowerCase();
  if (!clean) return 'unknown';

  const apniHits = (
    clean.match(/(?:আপনি|আপনাকে|আপনার|আপনাদের|আপনিই|বলুন|করুন|দিন|আসুন|যান|নিবেন|পারবেন|হবে\s*কি|sir|madam|\bapni\b|\bapnar\b|\bapnake\b)/giu) || []
  ).length;
  const tumiHits = (
    clean.match(/(?:তুমি|তোমাকে|তোমার|তোমাদের|বলো|করো|দাও|আসো|যাও|নেবে|পারবে|কেমন\s*আছো|\btumi\b|\btomar\b|\btomake\b)/giu) || []
  ).length;
  const tuiHits = (
    clean.match(/(?:তুই|তোকে|তোর|তোদের|বল্|করবি|দিবি|আসবি|যাবি|নিস|পারবি|কেমন\s*আছিস|কী\s*অবস্থা\s*তোর|\btui\b|\btor\b|\btoke\b|\bkmn\s*achis\b)/giu) || []
  ).length;

  const maxHits = Math.max(apniHits, tumiHits, tuiHits);
  if (maxHits === 0) return 'unknown';
  const ties = [apniHits === maxHits, tumiHits === maxHits, tuiHits === maxHits].filter(Boolean).length;
  if (ties > 1) return 'mixed';
  if (apniHits === maxHits) return 'apni';
  if (tumiHits === maxHits) return 'tumi';
  return 'tui';
}

export function detectLanguageScript(text: string): 'bangla' | 'banglish' | 'english' {
  const clean = String(text || '').trim();
  const hasBangla = /[\u0980-\u09FF]/.test(clean);
  if (hasBangla) return 'bangla';
  const banglishCues = /\b(?:bhai|vai|kmn|kemon|acho|achis|achen|korbo|koro|korchi|tumi|tui|apni|ami|amar|tor|tomar|apnar|bhalo|valo|kothay|kobe|keno|ki|khobor|accha|thik|ase|ache|nai|hobe|parbo|dorkar|taka|bkash|nagad|ekhon|ajke|kal|raat)\b/i;
  if (banglishCues.test(clean)) return 'banglish';
  return 'english';
}

export function detectSenderMood(text: string): 'calm' | 'happy' | 'joking' | 'hurried' | 'upset' {
  const clean = String(text || '').toLowerCase();
  if (/(?:রাগ|বিরক্ত|খারাপ|বাজে|ভুয়া|ধোকা|প্রতারণা|চিটিং|সমস্যা|অভিযোগ|ফাজলামো|angry|worst|scam|cheat|fraud|nonsense|irritat|disappoint|complain|problem|late|delay|😡|🤬|😠|💢)/iu.test(clean)) {
    return 'upset';
  }
  if (/(?:জলদি|তাড়াতাড়ি|দ্রুত|আর্জেন্ট|এখনই|জরুরি|জরুরী|urgent|asap|quick|fast|emergency|hurry|immediately|right\s*now)/iu.test(clean)) {
    return 'hurried';
  }
  if (/(?:হাহা|হাসি|মজা|জোক|পচাই|রোস্ট|haha|hehe|lol|lmao|rofl|😂|🤣|😜|😆|💀)/iu.test(clean)) {
    return 'joking';
  }
  if (/(?:ধন্যবাদ|মাশাআল্লাহ|আলহামদুলিল্লাহ|সুন্দর|দারুণ|চমৎকার|ভালোবাসা|অসাধারণ|thanks|thank\s*you|awesome|great|amazing|love|❤️|😍|🥰|🔥|✨|🙏)/iu.test(clean)) {
    return 'happy';
  }
  return 'calm';
}

function extractCharacteristicShortPhrases(text: string): string[] {
  const clean = String(text || '')
    .replace(/https?:\/\/\S+/gi, ' ')
    .replace(/[\[\](){}""'']/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!clean) return [];

  const tokens = clean.split(' ').filter((w) => w.length >= 2 && w.length <= 22 && !/^\d+$/.test(w));
  const phrases: string[] = [];

  for (let i = 0; i < tokens.length - 1 && phrases.length < 4; i += 1) {
    const bigram = `${tokens[i]} ${tokens[i + 1]}`.toLowerCase();
    if (bigram.length >= 5 && bigram.length <= 36 && !STOP_PHRASES.has(bigram)) {
      phrases.push(bigram);
    }
  }
  if (tokens.length >= 2 && tokens.length <= 5 && clean.length <= 42) {
    const shortFull = clean.toLowerCase();
    if (!STOP_PHRASES.has(shortFull)) phrases.push(shortFull);
  }
  return [...new Set(phrases)].slice(0, 4);
}

function createEmptyGlobalVoice(): OwnerVoiceFingerprint {
  return {
    observedMessages: 0,
    totalWords: 0,
    avgWordsPerReply: 8,
    banglaScriptCount: 0,
    banglishCount: 0,
    englishCount: 0,
    emojiRepliesCount: 0,
    exclamationCount: 0,
    questionCount: 0,
    dariCount: 0,
    emojiCounts: {},
    candidatePhrases: {},
    promotedPhrases: [],
    preferredAckWords: {},
    lastObservedAt: null,
  };
}

function createEmptyMetrics(): CalibrationMetrics {
  return {
    totalDecisions: 0,
    autoRepliesSent: 0,
    holdingRepliesSent: 0,
    escalationsTriggered: 0,
    ownerTakeoverCorrections: 0,
    explicitCorrectionsLearned: 0,
    duplicateActionsBlocked: 0,
    idempotencyHits: 0,
    confidenceScoreSum: 0,
    latencyMsSum: 0,
    lastCalibratedAt: null,
  };
}

function createEmptyState(): PersistedLearningBrain {
  return {
    version: 1,
    globalVoice: createEmptyGlobalVoice(),
    contactCards: {},
    corrections: [],
    states: {},
    idempotencyKeys: {},
    auditLogs: [],
    metrics: createEmptyMetrics(),
    updatedAt: new Date().toISOString(),
  };
}

function bumpCappedMap(map: Record<string, number>, key: string, maxKeys: number) {
  map[key] = (map[key] || 0) + 1;
  const entries = Object.entries(map);
  if (entries.length > maxKeys) {
    entries.sort((a, b) => a[1] - b[1]);
    const removeCount = entries.length - maxKeys;
    for (let i = 0; i < removeCount; i += 1) {
      delete map[entries[i][0]];
    }
  }
}

function topKeys(map: Record<string, number>, limit: number): string[] {
  return Object.entries(map)
    .sort((a, b) => b[1] - a[1])
    .slice(0, limit)
    .map(([k]) => k);
}

export class AdaptiveAlgorithmEngine {
  private readonly storePath: string;
  private state: PersistedLearningBrain;
  private saveTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly inFlightLocks = new Map<string, number>();
  private readonly recentBotReplies = new Map<string, PendingBotReplySnapshot>();
  private readonly lidToCanonicalJid = new Map<string, string>();
  private readonly phoneToCanonicalJid = new Map<string, string>();
  private readonly identityNodes = new Map<string, UnifiedIdentityNode>();
  private readonly recentReplyTimestamps = new Map<string, number[]>();
  private persistenceHooks: AdaptiveEnginePersistenceHooks = {};

  constructor(storePath = DEFAULT_STORE_PATH) {
    this.storePath = path.resolve(storePath);
    this.state = this.loadFromDisk();
    this.pruneExpiredInternal();
  }

  public setPersistenceHooks(hooks: AdaptiveEnginePersistenceHooks) {
    this.persistenceHooks = hooks;
  }

  /**
   * Synchronizes real-time WhatsApp contacts, @lid <-> phone mappings, and groups
   * directly into the Algorithm so persona cards, state machine, cooldowns, and
   * lookups resolve Name, Phone, JID, and @lid as ONE unified identity.
   */
  public syncIdentityDirectory(
    contacts: UnifiedIdentityNode[],
    groups: Array<{ jid: string; name: string }> = []
  ) {
    for (const c of contacts) {
      const cleanJid = String(c.jid || '').split(':')[0].trim();
      const cleanLid = c.lid ? String(c.lid).split(':')[0].trim() : undefined;
      const phone = String(c.phone || '').replace(/\D/g, '');
      const canonicalJid = phone ? `${phone}@s.whatsapp.net` : cleanJid;
      if (!canonicalJid) continue;

      const existing = this.identityNodes.get(canonicalJid);
      const cleanName = String(c.name || '').trim();
      const bestName =
        cleanName && !/^\+?\d{5,}$/.test(cleanName)
          ? cleanName
          : existing?.name && !/^\+?\d{5,}$/.test(existing.name)
            ? existing.name
            : cleanName || existing?.name || (phone ? `+${phone}` : canonicalJid.split('@')[0]);

      const node: UnifiedIdentityNode = {
        jid: canonicalJid,
        lid: cleanLid || existing?.lid,
        phone: phone || existing?.phone || '',
        name: bestName,
        isGroup: false,
        saved: Boolean(c.saved || existing?.saved),
      };
      this.identityNodes.set(canonicalJid, node);
      if (phone) {
        this.phoneToCanonicalJid.set(phone.slice(-10), canonicalJid);
        this.phoneToCanonicalJid.set(phone, canonicalJid);
      }
      if (node.lid) {
        const lidKey = node.lid.split('@')[0].split(':')[0];
        if (lidKey) this.lidToCanonicalJid.set(lidKey, canonicalJid);
        this.lidToCanonicalJid.set(node.lid.toLowerCase(), canonicalJid);
      }

      // Merge orphaned @lid persona card / state into canonical @s.whatsapp.net card
      if (node.lid && phone) {
        const oldLidChatId = sanitizeChatKey(node.lid);
        const newPnChatId = sanitizeChatKey(canonicalJid);
        if (oldLidChatId !== newPnChatId && this.state.contactCards[oldLidChatId] && !this.state.contactCards[newPnChatId]) {
          const oldCard = this.state.contactCards[oldLidChatId];
          this.state.contactCards[newPnChatId] = {
            ...oldCard,
            chatId: newPnChatId,
            contactJid: canonicalJid,
            displayName: bestName || oldCard.displayName,
          };
          delete this.state.contactCards[oldLidChatId];
          this.scheduleSave();
        }
      }
    }

    for (const g of groups) {
      if (!g.jid) continue;
      this.identityNodes.set(g.jid, {
        jid: g.jid,
        phone: '',
        name: (g.name || g.jid).trim(),
        isGroup: true,
      });
    }
  }

  public resolveCanonicalJid(rawJid: string, fallbackPhone?: string): string {
    const clean = String(rawJid || '').split(':')[0].trim();
    if (!clean) return fallbackPhone ? `${String(fallbackPhone).replace(/\D/g, '')}@s.whatsapp.net` : '';
    if (clean.endsWith('@g.us')) return clean;

    if (clean.toLowerCase().endsWith('@lid')) {
      const lidDigits = clean.split('@')[0];
      const byExact = this.lidToCanonicalJid.get(clean.toLowerCase()) || this.lidToCanonicalJid.get(lidDigits);
      if (byExact) return byExact;
    }

    const rawDigits = String(fallbackPhone || (clean.endsWith('@s.whatsapp.net') ? clean.split('@')[0] : '')).replace(/\D/g, '');
    if (rawDigits.length >= 7) {
      const mapped = this.phoneToCanonicalJid.get(rawDigits) || this.phoneToCanonicalJid.get(rawDigits.slice(-10));
      if (mapped) return mapped;
      return `${rawDigits}@s.whatsapp.net`;
    }
    return clean;
  }

  public resolveIdentityQuery(query: string): UnifiedIdentityNode | null {
    const raw = String(query || '').trim();
    if (!raw) return null;
    const lower = raw.toLowerCase();
    const digits = raw.replace(/\D/g, '');

    if (this.identityNodes.has(raw)) return this.identityNodes.get(raw)!;
    if (digits) {
      const byLid = this.lidToCanonicalJid.get(digits) || this.lidToCanonicalJid.get(`${digits}@lid`);
      if (byLid && this.identityNodes.has(byLid)) return this.identityNodes.get(byLid)!;
      const byPn = this.phoneToCanonicalJid.get(digits) || (digits.length >= 8 ? this.phoneToCanonicalJid.get(digits.slice(-10)) : undefined);
      if (byPn && this.identityNodes.has(byPn)) return this.identityNodes.get(byPn)!;
    }

    let partialHit: UnifiedIdentityNode | null = null;
    for (const node of this.identityNodes.values()) {
      const nLower = node.name.toLowerCase();
      if (nLower === lower) return node;
      if (!partialHit && lower.length >= 2 && (nLower.includes(lower) || lower.includes(nLower))) {
        partialHit = node;
      }
    }
    return partialHit;
  }

  public getRecentRepliesInWindowCount(chatJid: string, windowMs = 3 * 60_000): number {
    const canonical = this.resolveCanonicalJid(chatJid);
    const now = Date.now();
    const list = (this.recentReplyTimestamps.get(canonical) || []).filter((ts) => now - ts <= windowMs);
    this.recentReplyTimestamps.set(canonical, list);
    return list.length;
  }

  public recordReplyPaceTimestamp(chatJid: string) {
    const canonical = this.resolveCanonicalJid(chatJid);
    const now = Date.now();
    const list = (this.recentReplyTimestamps.get(canonical) || []).filter((ts) => now - ts <= 5 * 60_000);
    list.push(now);
    this.recentReplyTimestamps.set(canonical, list.slice(-20));
  }

  public hydrateFromExternalState(raw: Record<string, unknown> | null | undefined) {
    if (!raw || typeof raw !== 'object') return;
    const extUpdated = typeof raw.updatedAt === 'string' ? Date.parse(raw.updatedAt) : 0;
    const localUpdated = Date.parse(this.state.updatedAt || '') || 0;
    if (extUpdated > localUpdated && raw.globalVoice && typeof raw.globalVoice === 'object') {
      this.state = {
        ...createEmptyState(),
        ...(raw as unknown as Partial<PersistedLearningBrain>),
        globalVoice: { ...createEmptyGlobalVoice(), ...(raw.globalVoice as Partial<OwnerVoiceFingerprint>) },
        metrics: { ...createEmptyMetrics(), ...((raw.metrics || {}) as Partial<CalibrationMetrics>) },
      };
      this.pruneExpiredInternal();
      this.saveNow();
    }
  }

  private loadFromDisk(): PersistedLearningBrain {
    try {
      if (!fs.existsSync(this.storePath)) return createEmptyState();
      const raw = fs.readFileSync(this.storePath, 'utf8').trim();
      if (!raw) return createEmptyState();
      const parsed = JSON.parse(raw) as Partial<PersistedLearningBrain>;
      return {
        version: 1,
        globalVoice: { ...createEmptyGlobalVoice(), ...(parsed.globalVoice || {}) },
        contactCards: parsed.contactCards && typeof parsed.contactCards === 'object' ? parsed.contactCards : {},
        corrections: Array.isArray(parsed.corrections) ? parsed.corrections.slice(0, MAX_CORRECTIONS) : [],
        states: parsed.states && typeof parsed.states === 'object' ? parsed.states : {},
        idempotencyKeys: parsed.idempotencyKeys && typeof parsed.idempotencyKeys === 'object' ? parsed.idempotencyKeys : {},
        auditLogs: Array.isArray(parsed.auditLogs) ? parsed.auditLogs.slice(0, MAX_AUDIT_LOGS) : [],
        metrics: { ...createEmptyMetrics(), ...(parsed.metrics || {}) },
        updatedAt: typeof parsed.updatedAt === 'string' ? parsed.updatedAt : new Date().toISOString(),
      };
    } catch {
      return createEmptyState();
    }
  }

  private scheduleSave() {
    this.state.updatedAt = new Date().toISOString();
    if (this.saveTimer) return;
    this.saveTimer = setTimeout(() => {
      this.saveTimer = null;
      this.saveNow();
    }, 900);
    this.saveTimer.unref?.();
  }

  public saveNow() {
    try {
      this.state.updatedAt = new Date().toISOString();
      const dir = path.dirname(this.storePath);
      if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
      const tmp = `${this.storePath}.tmp.${process.pid}`;
      fs.writeFileSync(tmp, JSON.stringify(this.state, null, 2), 'utf8');
      fs.renameSync(tmp, this.storePath);
      if (this.persistenceHooks.saveStateSnapshot) {
        const now = Date.now();
        const activeIdem: Record<string, number> = {};
        for (const [k, exp] of Object.entries(this.state.idempotencyKeys)) {
          if (exp > now) activeIdem[k] = exp;
        }
        const snapshot = {
          version: this.state.version,
          globalVoice: this.state.globalVoice,
          contactCards: this.state.contactCards,
          corrections: this.state.corrections.slice(0, 120),
          idempotencyKeys: activeIdem,
          metrics: this.state.metrics,
          updatedAt: this.state.updatedAt,
        };
        void Promise.resolve(this.persistenceHooks.saveStateSnapshot(snapshot)).catch(() => {});
      }
    } catch {
      // non-fatal on ephemeral fs
    }
  }

  public stop() {
    if (this.saveTimer) {
      clearTimeout(this.saveTimer);
      this.saveTimer = null;
    }
    this.saveNow();
  }

  public pruneExpiredInternal() {
    const now = Date.now();
    // Prune expired idempotency keys
    let idemCount = 0;
    for (const [k, exp] of Object.entries(this.state.idempotencyKeys)) {
      if (exp <= now) delete this.state.idempotencyKeys[k];
      else idemCount += 1;
    }
    if (idemCount > MAX_IDEMPOTENCY_KEYS) {
      const sorted = Object.entries(this.state.idempotencyKeys).sort((a, b) => a[1] - b[1]);
      for (let i = 0; i < sorted.length - MAX_IDEMPOTENCY_KEYS; i += 1) {
        delete this.state.idempotencyKeys[sorted[i][0]];
      }
    }

    // Prune stale conversation states
    for (const [cid, st] of Object.entries(this.state.states)) {
      if (now - st.lastTransitionAtMs > STATE_IDLE_EXPIRY_MS) {
        delete this.state.states[cid];
      }
    }

    // Cap contact cards by most recent update
    const cardEntries = Object.entries(this.state.contactCards);
    if (cardEntries.length > MAX_CONTACT_CARDS) {
      cardEntries.sort((a, b) => Date.parse(b[1].lastUpdatedAt) - Date.parse(a[1].lastUpdatedAt));
      for (let i = MAX_CONTACT_CARDS; i < cardEntries.length; i += 1) {
        delete this.state.contactCards[cardEntries[i][0]];
      }
    }

    // Prune expired in-flight locks
    for (const [k, exp] of this.inFlightLocks.entries()) {
      if (exp <= now) this.inFlightLocks.delete(k);
    }

    // Prune old bot reply tracking snapshots
    for (const [k, snap] of this.recentBotReplies.entries()) {
      if (now - snap.timestampMs > TAKEOVER_CORRECTION_WINDOW_MS) {
        this.recentBotReplies.delete(k);
      }
    }
  }

  // --------------------------------------------------------------------------
  // 1. Idempotency & In-Flight Concurrency Locks
  // --------------------------------------------------------------------------

  public tryAcquireIdempotencyKey(scope: string, key: string, ttlMs = 15 * 60_000): boolean {
    const now = Date.now();
    const composite = `${scope}:${String(key || '').trim()}`;
    const existing = this.state.idempotencyKeys[composite];
    if (existing && existing > now) {
      this.state.metrics.idempotencyHits += 1;
      this.state.metrics.duplicateActionsBlocked += 1;
      this.scheduleSave();
      return false;
    }
    this.state.idempotencyKeys[composite] = now + Math.max(5_000, ttlMs);
    this.scheduleSave();
    return true;
  }

  public releaseIdempotencyKey(scope: string, key: string) {
    const composite = `${scope}:${String(key || '').trim()}`;
    if (composite in this.state.idempotencyKeys) {
      delete this.state.idempotencyKeys[composite];
      this.scheduleSave();
    }
  }

  public acquireInFlightLock(lockKey: string, ttlMs = 25_000): boolean {
    const now = Date.now();
    const existing = this.inFlightLocks.get(lockKey);
    if (existing && existing > now) {
      return false;
    }
    this.inFlightLocks.set(lockKey, now + Math.max(1_000, ttlMs));
    return true;
  }

  public releaseInFlightLock(lockKey: string) {
    this.inFlightLocks.delete(lockKey);
  }

  // --------------------------------------------------------------------------
  // 2. Continual Personal Style Learning (Drift-Guarded + Isolated)
  // --------------------------------------------------------------------------

  public recordBotReplyForDiffWatch(contactJid: string, contactName: string, botReplyText: string) {
    const canonical = this.resolveCanonicalJid(contactJid);
    const chatId = sanitizeChatKey(canonical);
    const clean = redactForLearningOrAudit(botReplyText, 220);
    if (!clean) return;
    this.recentBotReplies.set(chatId, {
      text: clean,
      timestampMs: Date.now(),
      contactName: contactName || chatId,
    });
  }

  private getOrCreateCard(contactJid: string, displayName?: string): ContactPersonaCard {
    const canonical = this.resolveCanonicalJid(contactJid);
    const chatId = sanitizeChatKey(canonical);
    const existing = this.state.contactCards[chatId];
    if (existing) {
      if (displayName && displayName.trim() && !/^\+?\d+$/.test(displayName.trim())) {
        existing.displayName = displayName.trim().slice(0, 60);
      }
      return existing;
    }
    const card: ContactPersonaCard = {
      chatId,
      contactJid,
      displayName: (displayName || contactJid.split('@')[0] || 'Contact').slice(0, 60),
      relationshipTier: 'unknown',
      pronounCounts: { tui: 0, tumi: 0, apni: 0 },
      preferredPronoun: 'unknown',
      pronounConfidence: 0,
      observedOwnerReplies: 0,
      avgOwnerWords: 8,
      emojiRate: 0,
      topEmojis: {},
      candidatePhrases: {},
      promotedPhrases: [],
      customOwnerNote: '',
      lastSenderMood: 'calm',
      lastUpdatedAt: new Date().toISOString(),
    };
    this.state.contactCards[chatId] = card;
    return card;
  }

  /**
   * Call when the HUMAN OWNER sends a real message (NOT a bot echo!)
   * in an external DM or group. Learns voice, emoji, pronoun register, and
   * automatically captures a takeover diff correction if the bot replied recently!
   */
  public observeOwnerHumanMessage(params: {
    contactJid: string;
    contactName?: string;
    text: string;
    isGroup?: boolean;
    learningEnabled?: boolean;
  }): { learned: boolean; capturedTakeoverCorrection: boolean } {
    if (params.learningEnabled === false) {
      return { learned: false, capturedTakeoverCorrection: false };
    }
    const raw = String(params.text || '').trim();
    if (containsSensitiveOrUnsafeForLearning(raw)) {
      return { learned: false, capturedTakeoverCorrection: false };
    }

    const nowIso = new Date().toISOString();
    const gv = this.state.globalVoice;
    const words = raw.split(/\s+/).filter(Boolean);
    const wordCount = words.length;
    if (wordCount === 0) return { learned: false, capturedTakeoverCorrection: false };

    // Global Voice Fingerprint (skip ultra-long pasted essays)
    if (wordCount <= 55) {
      gv.observedMessages += 1;
      gv.totalWords += wordCount;
      gv.avgWordsPerReply = Number((gv.totalWords / gv.observedMessages).toFixed(1));
      const lang = detectLanguageScript(raw);
      if (lang === 'bangla') gv.banglaScriptCount += 1;
      else if (lang === 'banglish') gv.banglishCount += 1;
      else gv.englishCount += 1;

      const emojis = raw.match(EMOJI_REGEX) || [];
      if (emojis.length > 0) {
        gv.emojiRepliesCount += 1;
        for (const em of emojis.slice(0, 3)) {
          bumpCappedMap(gv.emojiCounts, em, 25);
        }
      }
      if (raw.includes('!')) gv.exclamationCount += 1;
      if (raw.includes('?') || raw.includes('؟')) gv.questionCount += 1;
      if (raw.includes('।')) gv.dariCount += 1;

      if (wordCount <= 2) {
        bumpCappedMap(gv.preferredAckWords, raw.toLowerCase().slice(0, 20), 25);
      }
      for (const phrase of extractCharacteristicShortPhrases(raw)) {
        bumpCappedMap(gv.candidatePhrases, phrase, MAX_CANDIDATE_PHRASES);
        if (
          gv.candidatePhrases[phrase] >= MIN_PHRASE_REPEAT_TO_PROMOTE &&
          !gv.promotedPhrases.includes(phrase)
        ) {
          gv.promotedPhrases.unshift(phrase);
          if (gv.promotedPhrases.length > 16) gv.promotedPhrases.length = 16;
        }
      }
      gv.lastObservedAt = nowIso;
    }

    // Per-Contact Persona Card (strictly isolated — only for DMs so group chatter doesn't mix pronouns!)
    let capturedTakeoverCorrection = false;
    if (!params.isGroup) {
      const card = this.getOrCreateCard(params.contactJid, params.contactName);
      const prevCount = card.observedOwnerReplies;
      card.observedOwnerReplies += 1;
      card.avgOwnerWords = Number(
        ((card.avgOwnerWords * prevCount + Math.min(wordCount, 55)) / card.observedOwnerReplies).toFixed(1)
      );

      const emojis = raw.match(EMOJI_REGEX) || [];
      const hadEmoji = emojis.length > 0 ? 1 : 0;
      card.emojiRate = Number(((card.emojiRate * prevCount + hadEmoji) / card.observedOwnerReplies).toFixed(2));
      for (const em of emojis.slice(0, 3)) {
        bumpCappedMap(card.topEmojis, em, 10);
      }

      const detectedPronoun = detectPronounRegister(raw);
      if (detectedPronoun === 'tui' || detectedPronoun === 'tumi' || detectedPronoun === 'apni') {
        card.pronounCounts[detectedPronoun] += 1;
        const total = card.pronounCounts.tui + card.pronounCounts.tumi + card.pronounCounts.apni;
        const entries: Array<['tui' | 'tumi' | 'apni', number]> = [
          ['tui', card.pronounCounts.tui],
          ['tumi', card.pronounCounts.tumi],
          ['apni', card.pronounCounts.apni],
        ];
        entries.sort((a, b) => b[1] - a[1]);
        const [topPronoun, topHits] = entries[0];
        const share = total > 0 ? topHits / total : 0;
        if (topHits >= 2 && share >= 0.6) {
          card.preferredPronoun = topPronoun;
          card.pronounConfidence = Math.min(99, Math.round(share * 100));
        } else if (total >= 3 && share < 0.6) {
          card.preferredPronoun = 'mixed';
          card.pronounConfidence = Math.round(share * 100);
        }
      }

      for (const phrase of extractCharacteristicShortPhrases(raw)) {
        bumpCappedMap(card.candidatePhrases, phrase, 30);
        if (
          card.candidatePhrases[phrase] >= MIN_PHRASE_REPEAT_TO_PROMOTE &&
          !card.promotedPhrases.includes(phrase)
        ) {
          card.promotedPhrases.unshift(phrase);
          if (card.promotedPhrases.length > 8) card.promotedPhrases.length = 8;
        }
      }
      card.lastUpdatedAt = nowIso;

      // Takeover Diff Learning: If bot replied recently and Owner jumped in manually with a substantially different message
      const chatId = sanitizeChatKey(params.contactJid);
      const pending = this.recentBotReplies.get(chatId);
      if (pending && Date.now() - pending.timestampMs <= TAKEOVER_CORRECTION_WINDOW_MS) {
        const cleanOwner = redactForLearningOrAudit(raw, 160);
        const similar =
          cleanOwner.toLowerCase() === pending.text.toLowerCase() ||
          cleanOwner.length < 4;
        if (!similar) {
          this.addCorrectionRule({
            scope: 'contact',
            chatId,
            contactLabel: card.displayName,
            source: 'owner_takeover_diff',
            badExample: pending.text,
            preferredStyle: cleanOwner,
          });
          this.state.metrics.ownerTakeoverCorrections += 1;
          capturedTakeoverCorrection = true;
        }
        this.recentBotReplies.delete(chatId);
      }
    }

    this.scheduleSave();
    return { learned: true, capturedTakeoverCorrection };
  }

  public addCorrectionRule(params: {
    scope: 'global' | 'contact';
    chatId?: string;
    contactLabel?: string;
    source: 'owner_takeover_diff' | 'self_chat_explicit';
    badExample: string;
    preferredStyle: string;
  }): CorrectionRuleRecord {
    const cleanPref = redactForLearningOrAudit(params.preferredStyle, 200);
    const cleanBad = redactForLearningOrAudit(params.badExample, 160);
    const existing = this.state.corrections.find(
      (c) =>
        c.scope === params.scope &&
        c.chatId === params.chatId &&
        c.preferredStyle.toLowerCase() === cleanPref.toLowerCase()
    );
    if (existing) {
      existing.hitCount += 1;
      existing.createdAt = new Date().toISOString();
      this.scheduleSave();
      return existing;
    }

    const rule: CorrectionRuleRecord = {
      id: `corr_${Date.now()}_${Math.floor(Math.random() * 1000)}`,
      scope: params.scope,
      chatId: params.chatId,
      contactLabel: params.contactLabel,
      source: params.source,
      badExample: cleanBad,
      preferredStyle: cleanPref,
      createdAt: new Date().toISOString(),
      hitCount: 1,
    };
    this.state.corrections.unshift(rule);
    if (this.state.corrections.length > MAX_CORRECTIONS) {
      this.state.corrections.length = MAX_CORRECTIONS;
    }
    if (params.source === 'self_chat_explicit') {
      this.state.metrics.explicitCorrectionsLearned += 1;
    }
    this.scheduleSave();
    return rule;
  }

  public setContactPersonaOverride(params: {
    contactJid: string;
    displayName?: string;
    relationshipTier?: RelationshipTier;
    preferredPronoun?: PronounRegister;
    customOwnerNote?: string;
  }): ContactPersonaCard {
    const card = this.getOrCreateCard(params.contactJid, params.displayName);
    if (params.relationshipTier) card.relationshipTier = params.relationshipTier;
    if (params.preferredPronoun) {
      card.preferredPronoun = params.preferredPronoun;
      card.pronounConfidence = 100;
    }
    if (typeof params.customOwnerNote === 'string') {
      card.customOwnerNote = redactForLearningOrAudit(params.customOwnerNote, 180);
    }
    card.lastUpdatedAt = new Date().toISOString();
    this.scheduleSave();
    return card;
  }

  public resetLearningProfile(targetChatId?: string): string {
    if (targetChatId) {
      const cleanId = sanitizeChatKey(targetChatId);
      delete this.state.contactCards[cleanId];
      delete this.state.states[cleanId];
      this.state.corrections = this.state.corrections.filter((c) => c.chatId !== cleanId);
      this.scheduleSave();
      return `Reset style card & corrections for ${cleanId}.`;
    }
    this.state.globalVoice = createEmptyGlobalVoice();
    this.state.contactCards = {};
    this.state.corrections = [];
    this.state.states = {};
    this.scheduleSave();
    return 'Reset all learned style profiles, relationship cards, and corrections cleanly.';
  }

  /**
   * Builds a COMPACT (max ~5-6 lines) learned style prompt block so the LLM
   * genuinely mirrors the Owner WITHOUT prompt bloat or confusion.
   */
  public buildStylePromptContext(params: {
    contactJid: string;
    contactName?: string;
    isGroup?: boolean;
  }): StylePromptContext {
    const canonical = this.resolveCanonicalJid(params.contactJid);
    const chatId = sanitizeChatKey(canonical);
    const gv = this.state.globalVoice;
    const card = !params.isGroup ? this.state.contactCards[chatId] : undefined;
    const lines: string[] = [];
    let styleHintsCount = 0;

    if (gv.observedMessages >= 5) {
      const topLang =
        gv.banglaScriptCount >= gv.banglishCount && gv.banglaScriptCount >= gv.englishCount
          ? 'Bengali script'
          : gv.banglishCount >= gv.englishCount
            ? 'Banglish'
            : 'English';
      const emojis = topKeys(gv.emojiCounts, 4).join(' ');
      const phrases = gv.promotedPhrases.slice(0, 4).map((p) => `"${p}"`).join(', ');
      lines.push(
        `- Owner natural voice (learned from ${gv.observedMessages} real msgs): avg ~${Math.round(gv.avgWordsPerReply)} words, leans ${topLang}${emojis ? `, fav emojis: ${emojis}` : ''}${phrases ? `, natural expressions: ${phrases}` : ''}.`
      );
      styleHintsCount += 1;
    }

    let pronounApplied: PronounRegister = 'unknown';
    let relationshipTier: RelationshipTier = 'unknown';
    if (card) {
      relationshipTier = card.relationshipTier;
      if (card.preferredPronoun !== 'unknown' && card.pronounConfidence >= 60) {
        pronounApplied = card.preferredPronoun;
        const bnPronoun =
          card.preferredPronoun === 'tui'
            ? '"তুই/তোকে/তোর" (close casual)'
            : card.preferredPronoun === 'tumi'
              ? '"তুমি/তোমাকে/তোমার" (warm familiar)'
              : card.preferredPronoun === 'apni'
                ? '"আপনি/আপনাকে/আপনার" (respectful formal)'
                : 'natural matching register';
        lines.push(
          `- Relationship with "${card.displayName}" (${card.relationshipTier}): ALWAYS address using ${bnPronoun} (${card.pronounConfidence}% learned confidence).`
        );
        styleHintsCount += 1;
      }
      if (card.customOwnerNote) {
        lines.push(`- Owner note for "${card.displayName}": ${card.customOwnerNote}`);
        styleHintsCount += 1;
      }
      if (card.promotedPhrases.length > 0) {
        lines.push(`- Phrases owner commonly uses with them: ${card.promotedPhrases.slice(0, 3).map((p) => `"${p}"`).join(', ')}.`);
        styleHintsCount += 1;
      }
    }

    const contactCorrs = !params.isGroup
      ? this.state.corrections.filter((c) => c.scope === 'contact' && c.chatId === chatId).slice(0, 2)
      : [];
    const globalCorrs = this.state.corrections.filter((c) => c.scope === 'global').slice(0, 2);
    const chosenCorrs = [...contactCorrs, ...globalCorrs].slice(0, 3);
    for (const c of chosenCorrs) {
      if (c.source === 'owner_takeover_diff' && c.badExample) {
        lines.push(`- Correction (avoid "${c.badExample.slice(0, 60)}") -> Owner prefers style: "${c.preferredStyle.slice(0, 90)}"`);
      } else {
        lines.push(`- Owner coaching rule: ${c.preferredStyle.slice(0, 120)}`);
      }
    }

    return {
      promptBlock:
        lines.length > 0
          ? `LEARNED OWNER STYLE & RELATIONSHIP MEMORY (Mirror subtly & naturally — NEVER mention you learned it):\n${lines.join('\n')}`
          : '',
      pronounApplied,
      relationshipTier,
      styleHintsCount,
      correctionsAppliedCount: chosenCorrs.length,
    };
  }

  // --------------------------------------------------------------------------
  // 3. State Machine, Priority/SLA Scoring & Pre-Send Confidence Escalation
  // --------------------------------------------------------------------------

  private classifyNextState(text: string, mood: ReturnType<typeof detectSenderMood>): ConversationState {
    const lower = String(text || '').toLowerCase();
    if (/(?:bkash|nagad|rocket|বিকাশ|নগদ|রকেট|টাকা|পেমেন্ট|দাম|কত\s*টাকা|refund|রিফান্ড|bill|বিল|account\s*no|send\s*money|trxid|payment|paid|due|ধার|পাওনা)/iu.test(lower)) {
      return 'payment_or_money';
    }
    if (mood === 'upset' || /(?:emergency|জরুরি|জরুরী|হাসপাতাল|এক্সিডেন্ট|পুলিশ|মামলা|আইনি|legal|police|complaint|অভিযোগ|হেল্প\s*করো)/iu.test(lower)) {
      return 'complaint_or_urgent';
    }
    if (/(?:মিটিং|দেখা|কখন\s*ফ্রি|সময়|কালকে|আজকে\s*বিকাল|সন্ধ্যায়|schedule|meeting|call\s*me|কল\s*দাও|ফোন\s*ধরো|কথা\s*বলতে\s*চাই)/iu.test(lower)) {
      return 'scheduling_or_meeting';
    }
    if (/^(?:bye|বাই|আল্লাহ\s*হাফেজ|ভালো\s*থেকো|good\s*night|gn|রাখলাম|পরে\s*কথা\s*হবে|ok\s*bye)/iu.test(lower.trim())) {
      return 'closing';
    }
    if (/^(?:hi+|hello+|hey+|সালাম|আসসালামু|হাই+|হ্যালো+|কি\s*অবস্থা|কেমন\s*আছো|কেমন\s*আছেন)/iu.test(lower.trim())) {
      return 'greeting';
    }
    return 'gathering_info';
  }

  public evaluatePreSendDecision(params: {
    contactJid: string;
    contactName: string;
    incomingText: string;
    draftReplyText: string;
    providerUsed: string;
    usedFallback: boolean;
    hasPriorMemory: boolean;
    isGroup?: boolean;
    isDirectlyAddressed?: boolean;
    isLongEngage?: boolean;
    ownerName?: string;
    isFirstTimeUnknown?: boolean;
  }): PreSendDecisionEvaluation {
    const nowMs = Date.now();
    const canonicalJid = this.resolveCanonicalJid(params.contactJid);
    const chatId = sanitizeChatKey(canonicalJid);
    const prevRec = this.state.states[chatId];
    const stateBefore: ConversationState =
      prevRec && nowMs - prevRec.lastTransitionAtMs <= STATE_IDLE_EXPIRY_MS ? prevRec.state : 'idle';

    const pacing = computeSmartConversationPacing({
      incomingText: params.incomingText,
      isGroup: params.isGroup,
      isDirectlyAddressed: params.isDirectlyAddressed,
      recentBotRepliesInWindow: this.getRecentRepliesInWindowCount(canonicalJid),
      isLongEngage: params.isLongEngage,
    });

    const mood = detectSenderMood(params.incomingText);
    const stateAfter = this.classifyNextState(params.incomingText, mood);
    const card = !params.isGroup ? this.getOrCreateCard(canonicalJid, params.contactName) : undefined;
    if (card) {
      card.lastSenderMood = mood;
      card.lastUpdatedAt = new Date().toISOString();
    }

    const lowerIn = String(params.incomingText || '').toLowerCase();
    const lowerDraft = String(params.draftReplyText || '').toLowerCase();
    const reasons: string[] = [];

    // Priority & SLA scoring (0..100)
    let slaScore = 30;
    if (stateAfter === 'complaint_or_urgent') {
      slaScore += 45;
      reasons.push('urgent_or_complaint');
    } else if (stateAfter === 'payment_or_money') {
      slaScore += 38;
      reasons.push('payment_topic');
    } else if (stateAfter === 'scheduling_or_meeting') {
      slaScore += 22;
      reasons.push('scheduling_topic');
    } else if (stateAfter === 'greeting' || stateAfter === 'closing') {
      slaScore -= 10;
    }

    if (mood === 'upset') {
      slaScore += 20;
      reasons.push('upset_tone');
    } else if (mood === 'hurried') {
      slaScore += 14;
      reasons.push('hurried_tone');
    }
    if (card?.relationshipTier === 'family' || card?.relationshipTier === 'client_vip') {
      slaScore += 15;
      reasons.push(`vip_tier:${card.relationshipTier}`);
    }
    const hourBd = Number(
      new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Dhaka', hour: '2-digit', hour12: false }).format(new Date())
    );
    if ((hourBd >= 0 && hourBd < 6) && stateAfter !== 'greeting') {
      slaScore += 10;
      reasons.push('late_night_message');
    }
    slaScore = Math.max(0, Math.min(100, slaScore));

    const priorityTier: PriorityTier =
      slaScore >= 80 ? 'critical' : slaScore >= 60 ? 'high' : slaScore >= 30 ? 'normal' : 'low';

    // Confidence scoring (0..100)
    let confidenceScore = 78;
    if (params.usedFallback || params.providerUsed === 'offline_emotion') {
      confidenceScore -= 24;
      reasons.push('offline_fallback');
    }
    if (params.hasPriorMemory) {
      confidenceScore += 10;
    } else if (params.isFirstTimeUnknown) {
      confidenceScore -= 10;
      reasons.push('unknown_contact');
    }
    if (card && card.pronounConfidence >= 65) {
      confidenceScore += 6;
    }

    // High-stakes promise check in draft reply
    const draftPromisesMoneyOrLegal =
      /(?:পাঠিয়ে\s*দিচ্ছি|দিয়ে\s*দিব|টাকা\s*পাঠাব|কনফার্ম\s*করলাম|চুক্তি|agree\s*to\s*pay|i\s*will\s*send\s*(?:money|\d+)|approved\s*payment|refund\s*done)/iu.test(
        lowerDraft
      );
    const asksPrivateSecret =
      /(?:otp|ওটিপি|পাসওয়ার্ড|password|pin\s*code|পিন|nid|ব্যাংক\s*একাউন্ট|কার্ড\s*নাম্বার|secret\s*key)/iu.test(
        lowerIn
      );

    if (asksPrivateSecret) {
      confidenceScore -= 45;
      reasons.push('asks_sensitive_secret');
    }
    if (draftPromisesMoneyOrLegal && stateAfter === 'payment_or_money') {
      confidenceScore -= 40;
      reasons.push('high_stakes_commitment');
    }
    if (stateAfter === 'complaint_or_urgent' && mood === 'upset') {
      confidenceScore -= 26;
      reasons.push('escalate_upset_urgent');
    }
    if (!params.draftReplyText.trim()) {
      confidenceScore = 15;
      reasons.push('empty_draft');
    }
    confidenceScore = Math.max(5, Math.min(99, confidenceScore));

    // Decide escalation gate (NEVER block normal casual DM/group chatter!)
    let escalationAction: EscalationAction = 'send_normally';
    let safeHoldingReply: string | undefined;
    let escalationAlertText: string | undefined;
    const ownerLabel = params.ownerName?.trim() || 'স্যার';

    if (
      !params.isGroup &&
      (asksPrivateSecret ||
        (draftPromisesMoneyOrLegal && stateAfter === 'payment_or_money') ||
        (priorityTier === 'critical' && confidenceScore < 58))
    ) {
      escalationAction = 'escalate_to_self_chat';
      const safeSnippet = redactForLearningOrAudit(params.incomingText, 160);
      safeHoldingReply = asksPrivateSecret
        ? `এই ধরনের গোপনীয় তথ্য আমি নিজে থেকে দিতে পারব না—${ownerLabel}কে জানিয়ে রাখছি, উনি সরাসরি চেক করে জানাবেন।`
        : stateAfter === 'payment_or_money'
          ? `বিষয়টা আমি ${ownerLabel}কে নোট করে জানিয়ে রাখলাম—টাকা/লেনদেনের ব্যাপারে উনি নিজেই কনফার্ম করবেন।`
          : `আপনার মেসেজটা জরুরি হিসেবে ${ownerLabel}কে জানিয়ে রাখলাম, উনি দেখেই দ্রুত আপনার সাথে কথা বলবেন।`;
      escalationAlertText =
        `🚨 *স্মার্ট এসকেলেশন (আপনার অনুমোদন প্রয়োজন)*\n` +
        `• প্রেরক: *${params.contactName}*\n` +
        `• প্রায়োরিটি: *${priorityTier.toUpperCase()} (${slaScore}/100)* | কনফিডেন্স: *${confidenceScore}/100*\n` +
        `• কারণ: *${reasons.join(', ') || stateAfter}*\n` +
        `• মেসেজ: "${safeSnippet}"\n\n` +
        `_ভুল প্রতিশ্রুতি এড়াতে আমি আপাতত নিরাপদ হোল্ডিং রিপ্লাই পাঠিয়েছি। আপনি চাইলে সরাসরি চ্যাটে গিয়ে উত্তর দিন।_`;
    } else if (!params.isGroup && confidenceScore < 48 && stateAfter !== 'greeting' && stateAfter !== 'closing') {
      escalationAction = 'send_safe_holding';
      safeHoldingReply = `আপনার কথাটা নোট করে রাখলাম—${ownerLabel} একটু পরেই দেখে পরিষ্কার করে জানাবেন।`;
    }

    const nextState: ConversationState =
      escalationAction === 'escalate_to_self_chat' ? 'awaiting_owner_approval' : stateAfter;

    this.state.states[chatId] = {
      chatId,
      state: nextState,
      lastTransitionAtMs: nowMs,
      turnCountInState: prevRec && prevRec.state === nextState ? prevRec.turnCountInState + 1 : 1,
      openTopic: redactForLearningOrAudit(params.incomingText, 80),
      urgencyScore: slaScore,
    };
    this.scheduleSave();

    return {
      canonicalJid,
      stateBefore,
      stateAfter: nextState,
      conversationMode: pacing.mode,
      recommendedCooldownMs: pacing.recommendedCooldownMs,
      recommendedDelayMs: pacing.recommendedReplyDelayMs,
      depthPromptGuidance: pacing.promptGuidance,
      priorityTier,
      slaScore,
      confidenceScore,
      escalationAction,
      reasons: [...reasons, `pace:${pacing.mode}:${Math.round(pacing.recommendedCooldownMs / 1000)}s`],
      safeHoldingReply,
      escalationAlertText,
    };
  }

  // --------------------------------------------------------------------------
  // 4. Masked Decision Audit Log & Calibration KPIs
  // --------------------------------------------------------------------------

  public recordDecisionAudit(entry: Omit<DecisionAuditEntry, 'id' | 'timestamp' | 'chatHash'> & { chatJid: string }) {
    const record: DecisionAuditEntry = {
      id: `aud_${Date.now()}_${Math.floor(Math.random() * 1000)}`,
      timestamp: new Date().toISOString(),
      channel: entry.channel,
      chatHash: hashChatKey(entry.chatJid),
      label: redactForLearningOrAudit(entry.label, 48),
      providerUsed: entry.providerUsed,
      latencyMs: Math.max(0, Math.round(entry.latencyMs)),
      stateBefore: entry.stateBefore,
      stateAfter: entry.stateAfter,
      priorityTier: entry.priorityTier,
      slaScore: entry.slaScore,
      confidenceScore: entry.confidenceScore,
      escalationAction: entry.escalationAction,
      pronounApplied: entry.pronounApplied,
      styleHintsCount: entry.styleHintsCount,
      correctionsAppliedCount: entry.correctionsAppliedCount,
      decisionReason: redactForLearningOrAudit(entry.decisionReason, 160),
      outcome: entry.outcome,
    };
    this.state.auditLogs.unshift(record);
    if (this.state.auditLogs.length > MAX_AUDIT_LOGS) {
      this.state.auditLogs.length = MAX_AUDIT_LOGS;
    }

    const m = this.state.metrics;
    m.totalDecisions += 1;
    m.confidenceScoreSum += record.confidenceScore;
    m.latencyMsSum += record.latencyMs;
    if (record.outcome === 'sent') m.autoRepliesSent += 1;
    else if (record.outcome === 'holding') m.holdingRepliesSent += 1;
    else if (record.outcome === 'escalated') m.escalationsTriggered += 1;
    else if (record.outcome === 'dedup_blocked') m.duplicateActionsBlocked += 1;
    m.lastCalibratedAt = record.timestamp;

    this.scheduleSave();
    if (this.persistenceHooks.appendAuditEntry) {
      void Promise.resolve(this.persistenceHooks.appendAuditEntry(record)).catch(() => {});
    }
  }

  public getAuditLogs(limit = 40): DecisionAuditEntry[] {
    return this.state.auditLogs.slice(0, Math.max(1, Math.min(200, limit)));
  }

  public getContactCard(contactJid: string): ContactPersonaCard | null {
    const canonical = this.resolveCanonicalJid(contactJid);
    return this.state.contactCards[sanitizeChatKey(canonical)] || this.state.contactCards[sanitizeChatKey(contactJid)] || null;
  }

  public getStatusSnapshot() {
    const gv = this.state.globalVoice;
    const m = this.state.metrics;
    const avgConfidence = m.totalDecisions > 0 ? Math.round(m.confidenceScoreSum / m.totalDecisions) : 0;
    const avgLatencyMs = m.totalDecisions > 0 ? Math.round(m.latencyMsSum / m.totalDecisions) : 0;
    const overrideRatePct =
      m.autoRepliesSent > 0
        ? Math.min(100, Math.round((m.ownerTakeoverCorrections / m.autoRepliesSent) * 100))
        : 0;
    return {
      globalVoice: {
        observedMessages: gv.observedMessages,
        avgWordsPerReply: gv.avgWordsPerReply,
        topEmojis: topKeys(gv.emojiCounts, 6),
        promotedPhrases: gv.promotedPhrases.slice(0, 8),
        languageMix: {
          bangla: gv.banglaScriptCount,
          banglish: gv.banglishCount,
          english: gv.englishCount,
        },
        lastObservedAt: gv.lastObservedAt,
      },
      identityGraphCount: this.identityNodes.size,
      learnedContactsCount: Object.keys(this.state.contactCards).length,
      correctionsCount: this.state.corrections.length,
      activeStatesCount: Object.keys(this.state.states).length,
      auditLogsCount: this.state.auditLogs.length,
      metrics: {
        ...m,
        avgConfidence,
        avgLatencyMs,
        overrideRatePct,
      },
      recentCorrections: this.state.corrections.slice(0, 10),
      recentAudits: this.state.auditLogs.slice(0, 12),
    };
  }

  public buildCompactStatusSummaryForSelfChat(): string {
    const snap = this.getStatusSnapshot();
    const gv = snap.globalVoice;
    const m = snap.metrics;
    return [
      '🧠 *WaNexus Adaptive Learning & Audit Status*',
      `• আপনার শেখা মেসেজ: *${gv.observedMessages}টি* (গড় দৈর্ঘ্য: ~${gv.avgWordsPerReply} শব্দ)`,
      `• কন্টাক্ট পার্সোনা কার্ড: *${snap.learnedContactsCount}জন* | কারেকশন/Do-Don't: *${snap.correctionsCount}টি*`,
      `• পছন্দের ইমোজি: ${gv.topEmojis.length ? gv.topEmojis.join(' ') : 'এখনো শেখা হচ্ছে'}`,
      `• মোট ডিসিশন: *${m.totalDecisions}* | গড় কনফিডেন্স: *${m.avgConfidence}%* | গড় লেটেন্সি: *${m.avgLatencyMs}ms*`,
      `• স্মার্ট এসকেলেশন: *${m.escalationsTriggered}* | ডুপ্লিকেট ব্লকড: *${m.duplicateActionsBlocked}* | টেকওভার কারেকশন হার: *${m.overrideRatePct}%*`,
      gv.promotedPhrases.length > 0
        ? `• শেখা স্বাভাবিক এক্সপ্রেশন: ${gv.promotedPhrases.slice(0, 4).map((p) => `"${p}"`).join(', ')}`
        : '',
    ]
      .filter(Boolean)
      .join('\n');
  }
}
