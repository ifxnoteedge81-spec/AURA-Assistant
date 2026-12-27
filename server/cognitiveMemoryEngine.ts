// ============================================================================
// WaNexus Cognitive Memory & Reflection Engine (Priority B)
// Inspired by Mem0 / Letta 4-Layer Memory Architecture:
//
// 1. Layer 3 — Episodic Timeline (strictly isolated per contactJid):
//    Tracks dated events (money loans, promises, meetings, complaints, facts)
//    with open/resolved/superseded lifecycle & importance scoring (1..10).
//
// 2. Layer 4 — Temporal Semantic Facts (Conflict Resolution / Bi-Temporal):
//    Stores structured facts (city, job, schedule, preference, relationship).
//    When a fact changes (e.g. Dhaka -> Chattogram), the old fact is marked
//    `invalidatedAt` instead of returning contradictory facts to the LLM.
//
// 3. Background Reflection Loop (Zero reply latency!):
//    Runs deterministically (0 tokens) immediately after turns + optional
//    periodic/manual AI reflection consolidation.
//
// 4. Smart Bangla / Banglish / English Hybrid Recall:
//    Concept & synonym expansion (টাকা ↔ tk ↔ bkash ↔ payment ↔ loan)
//    plus normalized token overlap scoring so older memories are never missed
//    due to spelling/script differences.
// ============================================================================

import fs from 'node:fs';
import path from 'node:path';
import type { ChatTurn } from './assistantEngine.ts';
import { redactForLearningOrAudit, sanitizeChatKey } from './adaptiveAlgorithmEngine.ts';

export type EpisodeCategory =
  | 'money_loan'
  | 'promise_commitment'
  | 'meeting_schedule'
  | 'complaint_issue'
  | 'personal_milestone'
  | 'general_event';

export interface EpisodicEventRecord {
  id: string;
  chatId: string;
  contactJid: string;
  contactName: string;
  category: EpisodeCategory;
  summary: string;
  amountHint?: string;
  status: 'open' | 'resolved' | 'superseded';
  importance: number; // 1..10
  occurredAt: string;
  updatedAt: string;
}

export interface SemanticFactRecord {
  id: string;
  chatId: string;
  contactJid: string;
  factKey: string; // e.g. "city", "job_role", "study", "preferred_time", "birthday"
  factValue: string;
  confidence: number; // 0..100
  validFrom: string;
  invalidatedAt: string | null;
  supersededById?: string;
  source: 'deterministic_reflection' | 'ai_reflection' | 'owner_explicit';
}

interface PersistedCognitiveStore {
  version: number;
  episodes: Record<string, EpisodicEventRecord[]>; // chatId -> list
  facts: Record<string, SemanticFactRecord[]>; // chatId -> list
  reflectionRunsCount: number;
  lastReflectionAt: string | null;
  updatedAt: string;
}

export interface CognitivePersistenceHooks {
  saveSnapshot?: (snapshot: Record<string, unknown>) => Promise<void> | void;
}

const DEFAULT_COGNITIVE_FILE = './bot-cognitive-memory.json';
const MAX_EPISODES_PER_CHAT = 40;
const MAX_FACTS_PER_CHAT = 30;
const MAX_CHATS_TRACKED = 350;

// Rich Bangla <-> Banglish <-> English semantic synonym clusters
export const BANGLA_BANGLISH_CONCEPT_CLUSTERS: string[][] = [
  ['টাকা', 'taka', 'tk', 'money', 'cash', 'বিকাশ', 'bkash', 'নগদ', 'nagad', 'রকেট', 'rocket', 'পেমেন্ট', 'payment', 'paid', 'pay', 'বিল', 'bill', 'দাম', 'price', 'amount'],
  ['ধার', 'dhar', 'loan', 'borrow', 'পাওনা', 'paona', 'due', 'বাকি', 'baki', 'ফেরত', 'refund', 'return', 'শোধ', 'shodh'],
  ['মিটিং', 'meeting', 'দেখা', 'dekha', 'meet', 'অ্যাপয়েন্টমেন্ট', 'appointment', 'শিডিউল', 'schedule', 'সময়', 'time', 'somoy', 'কখন', 'kokhon', 'free', 'ফ্রি'],
  ['কল', 'call', 'ফোন', 'phone', 'fon', 'কথা', 'kotha', 'রিং', 'ring', 'missed'],
  ['অভিযোগ', 'complaint', 'সমস্যা', 'problem', 'issue', 'somossa', 'দেরি', 'late', 'delay', 'খারাপ', 'bad', 'broken', 'ভুল', 'wrong', 'error'],
  ['কাজ', 'kaj', 'work', 'job', 'চাকরি', 'chakri', 'অফিস', 'office', 'প্রজেক্ট', 'project', 'বস', 'boss', 'বেতন', 'salary', 'beton'],
  ['বাসা', 'basha', 'home', 'বাড়ি', 'bari', 'থাকি', 'thaki', 'শহর', 'city', 'ঢাকা', 'dhaka', 'চট্টগ্রাম', 'chattogram', 'chittagong', 'সিলেট', 'sylhet', 'ঠিকানা', 'address', 'location', 'থানা'],
  ['অসুস্থ', 'sick', 'ill', 'হাসপাতাল', 'hospital', 'ডাক্তার', 'doctor', 'জ্বর', 'fever', 'jor', 'ব্যথা', 'pain', 'ওষুধ', 'medicine'],
  ['জন্মদিন', 'birthday', 'bday', 'হ্যাপি', 'শুভ', 'বিয়ে', 'marriage', 'wedding', 'অনুষ্ঠান', 'program', 'party', 'দাওয়াত', 'dawat'],
  ['ফাইল', 'file', 'ডকুমেন্ট', 'document', 'pdf', 'ছবি', 'photo', 'pic', 'image', 'স্ক্রিনশট', 'screenshot', 'রসিদ', 'receipt', 'trxid', 'invoice'],
  ['পড়াশোনা', 'study', 'exam', 'পরীক্ষা', 'porikkha', 'কলেজ', 'college', 'ভার্সিটি', 'university', 'varsity', 'ক্লাস', 'class', 'assignment'],
  ['ডেলিভারি', 'delivery', 'অর্ডার', 'order', 'পার্সেল', 'parcel', 'কুরিয়ার', 'courier', 'পাঠিয়েছি', 'পাঠাও', 'send', 'sent'],
  ['ভ্রমণ', 'travel', 'ট্রিপ', 'trip', 'ঘুরতে', 'tour', 'টিকেট', 'ticket', 'বাস', 'bus', 'ট্রেন', 'train', 'ফ্লাইট', 'flight'],
  ['ধন্যবাদ', 'thanks', 'thank', 'tq', 'thx', 'কৃতজ্ঞ', 'shukriya'],
];

const SYNONYM_LOOKUP = new Map<string, string[]>();
for (const cluster of BANGLA_BANGLISH_CONCEPT_CLUSTERS) {
  const lowerCluster = cluster.map((t) => t.toLowerCase());
  for (const term of lowerCluster) {
    SYNONYM_LOOKUP.set(term, lowerCluster);
  }
}

export function tokenizeBanglaBanglish(text: string): string[] {
  return String(text || '')
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}\s]+/gu, ' ')
    .split(/\s+/)
    .map((t) => t.trim())
    .filter((t) => t.length >= 2);
}

const LOW_SIGNAL_FILLER_WORDS = new Set([
  'hi', 'hii', 'hey', 'heyy', 'hello', 'hlw', 'yo', 'sup', 'ok', 'okay', 'kk', 'k',
  'hm', 'hmm', 'hmmm', 'ha', 'haa', 'haan', 'ji', 'jii', 'accha', 'achha', 'acha',
  'thik', 'ase', 'ache', 'lol', 'lmao', 'haha', 'hahaha', 'hehe', 'hehehe', 'nice',
  'good', 'bye', 'gn', 'gm', 'tc', 'oh', 'oo', 'ooo', 'uff', 'uhh', 'hmm+',
  'হাই', 'হ্যালো', 'হেলো', 'হুম', 'হু', 'হ্যাঁ', 'ওকে', 'আচ্ছা', 'ঠিক', 'আছে', 'হাহা', 'ভালো', 'বাই',
]);

export function isLowSignalPing(text: string): boolean {
  const cleaned = String(text || '')
    .replace(/[\u{1F000}-\u{1FAFF}\u{2600}-\u{27BF}\uFE00-\uFE0F\u200D]/gu, ' ')
    .replace(/[^\p{L}\p{M}\p{N}\s]/gu, ' ')
    .trim();
  if (!cleaned) return true;
  const tokens = tokenizeBanglaBanglish(cleaned);
  if (tokens.length === 0) return true;
  if (tokens.length <= 2 && tokens.every((t) => LOW_SIGNAL_FILLER_WORDS.has(t))) {
    return true;
  }
  return false;
}

/**
 * Expands Bangla / Banglish / English query terms with concept synonyms so
 * `"tk"` matches `"টাকা"`, `"meeting"` matches `"দেখা"`, `"basha"` matches `"ঢাকা"`, etc.
 */
export function expandBanglaBanglishSynonyms(query: string, maxTerms = 24): string[] {
  const baseTokens = tokenizeBanglaBanglish(query);
  const expanded = new Set<string>();
  for (const tok of baseTokens) {
    expanded.add(tok);
  }
  for (const tok of baseTokens) {
    const cluster = SYNONYM_LOOKUP.get(tok);
    if (cluster) {
      for (const syn of cluster) {
        expanded.add(syn);
        if (expanded.size >= maxTerms) break;
      }
    }
    if (expanded.size >= maxTerms) break;
  }
  return [...expanded].slice(0, maxTerms);
}

export function scoreHybridRecallMatch(query: string, candidateText: string): number {
  const expandedTerms = expandBanglaBanglishSynonyms(query, 32);
  if (expandedTerms.length === 0) return 0;
  const hay = String(candidateText || '').toLowerCase();
  const baseTokens = new Set(tokenizeBanglaBanglish(query));
  let score = 0;

  for (const term of expandedTerms) {
    if (hay.includes(term)) {
      score += baseTokens.has(term) ? 3 : 2;
    }
  }
  return score;
}

function createEmptyCognitiveStore(): PersistedCognitiveStore {
  return {
    version: 1,
    episodes: {},
    facts: {},
    reflectionRunsCount: 0,
    lastReflectionAt: null,
    updatedAt: new Date().toISOString(),
  };
}

function extractAmountHint(text: string): string | undefined {
  const m = String(text || '').match(
    /(?:৳|tk\.?|bdt|টাকা)?\s*([\d০-৯]{2,8}(?:[,\.][\d০-৯]{1,3})*)\s*(?:টাকা|tk|taka|bdt|হাজার|k)?/iu
  );
  if (!m) return undefined;
  const raw = m[0].trim();
  return raw.length >= 2 && raw.length <= 24 ? raw : undefined;
}

export class CognitiveMemoryEngine {
  private readonly storePath: string;
  private state: PersistedCognitiveStore;
  private saveTimer: ReturnType<typeof setTimeout> | null = null;
  private persistenceHooks: CognitivePersistenceHooks = {};

  constructor(storePath = DEFAULT_COGNITIVE_FILE) {
    this.storePath = path.resolve(storePath);
    this.state = this.loadFromDisk();
  }

  public setPersistenceHooks(hooks: CognitivePersistenceHooks) {
    this.persistenceHooks = hooks;
  }

  public hydrateFromExternalState(raw: Record<string, unknown> | null | undefined) {
    if (!raw || typeof raw !== 'object') return;
    const extUpdated = typeof raw.updatedAt === 'string' ? Date.parse(raw.updatedAt) : 0;
    const localUpdated = Date.parse(this.state.updatedAt || '') || 0;
    if (extUpdated > localUpdated && raw.episodes && typeof raw.episodes === 'object') {
      this.state = {
        ...createEmptyCognitiveStore(),
        ...(raw as unknown as Partial<PersistedCognitiveStore>),
      };
      this.saveNow();
    }
  }

  private loadFromDisk(): PersistedCognitiveStore {
    try {
      if (!fs.existsSync(this.storePath)) return createEmptyCognitiveStore();
      const raw = fs.readFileSync(this.storePath, 'utf8').trim();
      if (!raw) return createEmptyCognitiveStore();
      const parsed = JSON.parse(raw) as Partial<PersistedCognitiveStore>;
      return {
        version: 1,
        episodes: parsed.episodes && typeof parsed.episodes === 'object' ? parsed.episodes : {},
        facts: parsed.facts && typeof parsed.facts === 'object' ? parsed.facts : {},
        reflectionRunsCount: Number(parsed.reflectionRunsCount || 0),
        lastReflectionAt: typeof parsed.lastReflectionAt === 'string' ? parsed.lastReflectionAt : null,
        updatedAt: typeof parsed.updatedAt === 'string' ? parsed.updatedAt : new Date().toISOString(),
      };
    } catch {
      return createEmptyCognitiveStore();
    }
  }

  private scheduleSave() {
    this.state.updatedAt = new Date().toISOString();
    if (this.saveTimer) return;
    this.saveTimer = setTimeout(() => {
      this.saveTimer = null;
      this.saveNow();
    }, 1_000);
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
      if (this.persistenceHooks.saveSnapshot) {
        void Promise.resolve(this.persistenceHooks.saveSnapshot(this.state as unknown as Record<string, unknown>)).catch(
          () => {}
        );
      }
    } catch {
      // non-fatal
    }
  }

  public stop() {
    if (this.saveTimer) {
      clearTimeout(this.saveTimer);
      this.saveTimer = null;
    }
    this.saveNow();
  }

  public prune() {
    const allIds = [...new Set([...Object.keys(this.state.episodes), ...Object.keys(this.state.facts)])];
    if (allIds.length > MAX_CHATS_TRACKED) {
      const scored = allIds.map((cid) => {
        const lastEp = this.state.episodes[cid]?.[0]?.updatedAt || '';
        const lastFact = this.state.facts[cid]?.[0]?.validFrom || '';
        return { cid, ts: Math.max(Date.parse(lastEp) || 0, Date.parse(lastFact) || 0) };
      });
      scored.sort((a, b) => a.ts - b.ts);
      const drop = scored.length - MAX_CHATS_TRACKED;
      for (let i = 0; i < drop; i += 1) {
        delete this.state.episodes[scored[i].cid];
        delete this.state.facts[scored[i].cid];
      }
    }
  }

  // --------------------------------------------------------------------------
  // Layer 3 & 4: Episodic + Temporal Semantic Fact Upserts (with Conflict Res!)
  // --------------------------------------------------------------------------

  public upsertTemporalFact(params: {
    contactJid: string;
    factKey: string;
    factValue: string;
    confidence?: number;
    source?: SemanticFactRecord['source'];
  }): { fact: SemanticFactRecord; invalidatedOld: boolean } {
    const chatId = sanitizeChatKey(params.contactJid);
    const key = params.factKey.trim().toLowerCase().slice(0, 40);
    const val = redactForLearningOrAudit(params.factValue, 120);
    const nowIso = new Date().toISOString();

    const list = this.state.facts[chatId] || [];
    let invalidatedOld = false;

    // Exact same active fact -> just refresh confidence
    const identical = list.find(
      (f) => !f.invalidatedAt && f.factKey === key && f.factValue.toLowerCase() === val.toLowerCase()
    );
    if (identical) {
      identical.confidence = Math.max(identical.confidence, params.confidence ?? 75);
      this.scheduleSave();
      return { fact: identical, invalidatedOld: false };
    }

    const newFact: SemanticFactRecord = {
      id: `fct_${Date.now()}_${Math.floor(Math.random() * 1000)}`,
      chatId,
      contactJid: params.contactJid,
      factKey: key,
      factValue: val,
      confidence: Math.max(10, Math.min(100, params.confidence ?? 78)),
      validFrom: nowIso,
      invalidatedAt: null,
      source: params.source || 'deterministic_reflection',
    };

    // Bi-temporal conflict resolution: invalidate prior conflicting value for the same key!
    for (const old of list) {
      if (!old.invalidatedAt && old.factKey === key) {
        old.invalidatedAt = nowIso;
        old.supersededById = newFact.id;
        invalidatedOld = true;
      }
    }

    list.unshift(newFact);
    if (list.length > MAX_FACTS_PER_CHAT) list.length = MAX_FACTS_PER_CHAT;
    this.state.facts[chatId] = list;
    this.scheduleSave();
    return { fact: newFact, invalidatedOld };
  }

  public recordEpisode(params: {
    contactJid: string;
    contactName: string;
    category: EpisodeCategory;
    summary: string;
    amountHint?: string;
    importance?: number;
  }): EpisodicEventRecord {
    const chatId = sanitizeChatKey(params.contactJid);
    const cleanSummary = redactForLearningOrAudit(params.summary, 180);
    const nowIso = new Date().toISOString();
    const list = this.state.episodes[chatId] || [];

    // Avoid duplicate episode within 6 hours for identical summary/category
    const dup = list.find(
      (e) =>
        e.category === params.category &&
        e.summary.toLowerCase() === cleanSummary.toLowerCase() &&
        Date.now() - (Date.parse(e.occurredAt) || 0) < 6 * 60 * 60_000
    );
    if (dup) {
      dup.updatedAt = nowIso;
      this.scheduleSave();
      return dup;
    }

    const ep: EpisodicEventRecord = {
      id: `ep_${Date.now()}_${Math.floor(Math.random() * 1000)}`,
      chatId,
      contactJid: params.contactJid,
      contactName: params.contactName || chatId,
      category: params.category,
      summary: cleanSummary,
      amountHint: params.amountHint,
      status: 'open',
      importance: Math.max(1, Math.min(10, params.importance ?? 6)),
      occurredAt: nowIso,
      updatedAt: nowIso,
    };
    list.unshift(ep);
    if (list.length > MAX_EPISODES_PER_CHAT) list.length = MAX_EPISODES_PER_CHAT;
    this.state.episodes[chatId] = list;
    this.scheduleSave();
    return ep;
  }

  public resolveEpisode(episodeId: string): boolean {
    for (const list of Object.values(this.state.episodes)) {
      const target = list.find((e) => e.id === episodeId);
      if (target) {
        target.status = 'resolved';
        target.updatedAt = new Date().toISOString();
        this.scheduleSave();
        return true;
      }
    }
    return false;
  }

  // --------------------------------------------------------------------------
  // Zero-Token Deterministic Reflection Extractor (runs async after every turn)
  // --------------------------------------------------------------------------

  public reflectFromTurnDeterministic(params: {
    contactJid: string;
    contactName: string;
    text: string;
    isGroup?: boolean;
  }): { episodesAdded: number; factsUpdated: number } {
    if (params.isGroup) return { episodesAdded: 0, factsUpdated: 0 };
    const clean = String(params.text || '').trim();
    if (!clean || clean.length < 6) return { episodesAdded: 0, factsUpdated: 0 };

    let episodesAdded = 0;
    let factsUpdated = 0;
    const lower = clean.toLowerCase();

    // 1. Money / loan / repayment episodes
    if (/(?:ধার|loan|পাওনা|due|বাকি\s*আছে|টাকা\s*পাঠাব|ফেরত\s*দিব|শোধ|send\s*money|বিকাশ|নগদ)/iu.test(lower)) {
      const amountHint = extractAmountHint(clean);
      this.recordEpisode({
        contactJid: params.contactJid,
        contactName: params.contactName,
        category: 'money_loan',
        summary: `${params.contactName}: "${clean}"`,
        amountHint,
        importance: 9,
      });
      episodesAdded += 1;
    }

    // 2. Meeting / schedule / callback commitment
    if (/(?:মিটিং|দেখা\s*হবে|কালকে\s*দেখা|কল\s*দিব|ফোন\s*দিব|সন্ধ্যায়|বিকালে\s*কথা|meeting|appointment)/iu.test(lower)) {
      this.recordEpisode({
        contactJid: params.contactJid,
        contactName: params.contactName,
        category: 'meeting_schedule',
        summary: `${params.contactName}: "${clean}"`,
        importance: 7,
      });
      episodesAdded += 1;
    }

    // 3. Complaint / urgent issue
    if (/(?:অভিযোগ|complaint|প্রতারণা|সমস্যা\s*হয়েছে|খারাপ\s*সার্ভিস|দেরি\s*হচ্ছে|নষ্ট|ভুল\s*হয়েছে|refund)/iu.test(lower)) {
      this.recordEpisode({
        contactJid: params.contactJid,
        contactName: params.contactName,
        category: 'complaint_issue',
        summary: `${params.contactName}: "${clean}"`,
        importance: 8,
      });
      episodesAdded += 1;
    }

    // 4. Personal milestones (birthday, wedding, exam, hospital)
    if (/(?:জন্মদিন|birthday|বিয়ে|wedding|পরীক্ষা|exam|হাসপাতাল|hospital|অসুস্থ|sick)/iu.test(lower)) {
      this.recordEpisode({
        contactJid: params.contactJid,
        contactName: params.contactName,
        category: 'personal_milestone',
        summary: `${params.contactName}: "${clean}"`,
        importance: 8,
      });
      episodesAdded += 1;
    }

    // 5. Temporal Semantic Fact extraction with Bi-Temporal Conflict Resolution!
    // City / location update ("আমি এখন চট্টগ্রামে থাকি" / "moved to Dhaka")
    const cityMatch =
      clean.match(/(?:আমি\s*(?:এখন)?|এখন)\s*(ঢাকা|চট্টগ্রাম|সিলেট|রাজশাহী|খুলনা|বরিশাল|রংপুর|ময়মনসিংহ|কুমিল্লা|গাজীপুর|নারায়ণগঞ্জ|বিদেশ|দুবাই|লন্ডন|মালয়েশিয়া)(?:য়|তে|ে)?\s*(?:থাকি|আছি|শিফট|গেছি)/iu) ||
      clean.match(/(?:moved\s*to|living\s*in|shifted\s*to|now\s*in)\s+([A-Za-z][A-Za-z\s]{2,24})/i);
    if (cityMatch?.[1]) {
      this.upsertTemporalFact({
        contactJid: params.contactJid,
        factKey: 'city',
        factValue: cityMatch[1].trim(),
        confidence: 82,
        source: 'deterministic_reflection',
      });
      factsUpdated += 1;
    }

    // Job / workplace update
    const jobMatch =
      clean.match(/(?:আমি\s*(?:এখন)?|নতুন\s*জব)\s*([^\n.,।]{3,40}?)\s*(?:এ|তে|য়ে)?\s*(?:জয়েন\s*করেছি|কাজ\s*করি|চাকরি\s*করি)/iu) ||
      clean.match(/(?:joined|working\s*at|new\s*job\s*at)\s+([A-Za-z0-9&\s]{2,32})/i);
    if (jobMatch?.[1]) {
      this.upsertTemporalFact({
        contactJid: params.contactJid,
        factKey: 'workplace',
        factValue: jobMatch[1].trim(),
        confidence: 80,
        source: 'deterministic_reflection',
      });
      factsUpdated += 1;
    }

    // Preferred contact time
    const prefTimeMatch = clean.match(/(?:আমাকে|কল)\s*(সকালে|দুপুরে|বিকালে|সন্ধ্যায়|রাতে)\s*(?:কল|নক|মেসেজ)/iu);
    if (prefTimeMatch?.[1]) {
      this.upsertTemporalFact({
        contactJid: params.contactJid,
        factKey: 'preferred_time',
        factValue: prefTimeMatch[1].trim(),
        confidence: 76,
        source: 'deterministic_reflection',
      });
      factsUpdated += 1;
    }

    if (episodesAdded > 0 || factsUpdated > 0) {
      this.state.reflectionRunsCount += 1;
      this.state.lastReflectionAt = new Date().toISOString();
      this.scheduleSave();
    }
    return { episodesAdded, factsUpdated };
  }

  /**
   * Runs a full deterministic reflection sweep across recent chat memories.
   * Safe to invoke nightly or manually from Self-Chat ("রিফ্লেকশন চালাও").
   */
  public runReflectionSweep(
    memories: Array<{ contactJid: string; contactName: string; turns: ChatTurn[] }>
  ): { scannedChats: number; episodesAdded: number; factsUpdated: number } {
    let scannedChats = 0;
    let episodesAdded = 0;
    let factsUpdated = 0;
    for (const mem of memories.slice(0, 80)) {
      if (!mem.contactJid || mem.contactJid.endsWith('@g.us')) continue;
      scannedChats += 1;
      for (const turn of (mem.turns || []).slice(-12)) {
        if (turn.role !== 'user') continue;
        const r = this.reflectFromTurnDeterministic({
          contactJid: mem.contactJid,
          contactName: mem.contactName,
          text: turn.text,
          isGroup: false,
        });
        episodesAdded += r.episodesAdded;
        factsUpdated += r.factsUpdated;
      }
    }
    this.state.reflectionRunsCount += 1;
    this.state.lastReflectionAt = new Date().toISOString();
    this.scheduleSave();
    return { scannedChats, episodesAdded, factsUpdated };
  }

  /**
   * Builds a COMPACT (max ~5 lines) Episodic + Temporal Fact recall block
   * tailored to the active message using Bangla/Banglish hybrid scoring!
   */
  public buildCognitiveRecallBlock(contactJid: string, incomingText: string): string {
    const chatId = sanitizeChatKey(contactJid);
    const activeFacts = (this.state.facts[chatId] || []).filter((f) => !f.invalidatedAt);
    const allOpenEpisodes = (this.state.episodes[chatId] || []).filter((e) => e.status === 'open');
    const lowSignal = isLowSignalPing(incomingText);

    const lines: string[] = [];

    if (activeFacts.length > 0) {
      const factStr = activeFacts
        .slice(0, lowSignal ? 3 : 4)
        .map((f) => `${f.factKey}=${f.factValue}`)
        .join(', ');
      lines.push(`- Verified current facts: ${factStr}`);
    }

    if (!lowSignal && allOpenEpisodes.length > 0) {
      const ranked = allOpenEpisodes
        .map((ep) => {
          const matchScore = scoreHybridRecallMatch(
            incomingText,
            `${ep.category} ${ep.summary} ${ep.amountHint || ''}`
          );
          return {
            ep,
            matchScore,
            score: matchScore * 2 + ep.importance,
          };
        })
        .filter((item) => item.matchScore > 0)
        .sort((a, b) => b.score - a.score)
        .slice(0, 3);

      for (const { ep } of ranked) {
        const day = ep.occurredAt.slice(0, 10);
        lines.push(
          `- [${day} · ${ep.category}${ep.amountHint ? ` · ${ep.amountHint}` : ''}] ${ep.summary.slice(0, 120)}`
        );
      }
    }

    if (lines.length === 0) return '';
    return `EPISODIC TIMELINE & TEMPORAL FACTS (Only reference if directly relevant to current message — never force unrelated past jokes/topics):\n${lines.join('\n')}`;
  }

  public getContactMemorySnapshot(contactJid: string) {
    const chatId = sanitizeChatKey(contactJid);
    return {
      chatId,
      activeFacts: (this.state.facts[chatId] || []).filter((f) => !f.invalidatedAt),
      supersededFactsCount: (this.state.facts[chatId] || []).filter((f) => Boolean(f.invalidatedAt)).length,
      episodes: (this.state.episodes[chatId] || []).slice(0, 20),
    };
  }

  public listOpenEpisodesGlobal(limit = 20): EpisodicEventRecord[] {
    const openAll: EpisodicEventRecord[] = [];
    for (const list of Object.values(this.state.episodes)) {
      for (const ep of list) {
        if (ep.status === 'open') openAll.push(ep);
      }
    }
    return openAll
      .sort((a, b) => {
        if (b.importance !== a.importance) return b.importance - a.importance;
        return (Date.parse(b.occurredAt) || 0) - (Date.parse(a.occurredAt) || 0);
      })
      .slice(0, Math.max(1, Math.min(100, limit)));
  }

  public listTrackedContactSnapshots(limit = 30) {
    const allChatIds = new Set([...Object.keys(this.state.episodes), ...Object.keys(this.state.facts)]);
    const items = Array.from(allChatIds).map((chatId) => {
      const eps = this.state.episodes[chatId] || [];
      const facts = this.state.facts[chatId] || [];
      const activeFacts = facts.filter((f) => !f.invalidatedAt);
      const supersededFactsCount = facts.filter((f) => Boolean(f.invalidatedAt)).length;
      const openEpisodesCount = eps.filter((e) => e.status === 'open').length;
      const contactJid = eps[0]?.contactJid || facts[0]?.contactJid || chatId;
      const contactName = eps.find((e) => e.contactName)?.contactName || contactJid.split('@')[0] || chatId;
      const lastUpdatedAt =
        Math.max(
          Date.parse(eps[0]?.updatedAt || '') || 0,
          Date.parse(facts[0]?.validFrom || '') || 0
        ) || 0;
      return {
        chatId,
        contactJid,
        contactName,
        activeFacts,
        supersededFactsCount,
        openEpisodesCount,
        episodes: eps.slice(0, 12),
        lastUpdatedAt,
      };
    });

    return items
      .sort((a, b) => b.lastUpdatedAt - a.lastUpdatedAt)
      .slice(0, Math.max(1, Math.min(100, limit)))
      .map(({ lastUpdatedAt: _ignored, ...rest }) => rest);
  }

  public resolveEpisodesForQuery(queryOrId: string): { resolvedCount: number; matchedLabels: string[] } {
    const clean = String(queryOrId || '').trim();
    if (!clean) return { resolvedCount: 0, matchedLabels: [] };

    if (this.resolveEpisode(clean)) {
      return { resolvedCount: 1, matchedLabels: [clean] };
    }

    const qLower = clean.toLowerCase();
    const qDigits = clean.replace(/\D/g, '');
    let resolvedCount = 0;
    const matchedSet = new Set<string>();
    const nowIso = new Date().toISOString();

    for (const list of Object.values(this.state.episodes)) {
      for (const ep of list) {
        if (ep.status !== 'open') continue;
        const hitName = ep.contactName.toLowerCase().includes(qLower) || qLower.includes(ep.contactName.toLowerCase());
        const hitSummary = ep.summary.toLowerCase().includes(qLower);
        const hitDigits = qDigits.length >= 4 && ep.contactJid.replace(/\D/g, '').includes(qDigits);
        if (hitName || hitSummary || hitDigits) {
          ep.status = 'resolved';
          ep.updatedAt = nowIso;
          resolvedCount += 1;
          matchedSet.add(ep.contactName || ep.chatId);
        }
      }
    }

    if (resolvedCount > 0) {
      this.scheduleSave();
    }
    return { resolvedCount, matchedLabels: Array.from(matchedSet) };
  }

  public getStatusSnapshot() {
    let totalEpisodes = 0;
    let openEpisodes = 0;
    let activeFacts = 0;
    let supersededFacts = 0;

    for (const list of Object.values(this.state.episodes)) {
      totalEpisodes += list.length;
      openEpisodes += list.filter((e) => e.status === 'open').length;
    }
    for (const list of Object.values(this.state.facts)) {
      for (const f of list) {
        if (f.invalidatedAt) supersededFacts += 1;
        else activeFacts += 1;
      }
    }

    return {
      trackedContactsCount: new Set([...Object.keys(this.state.episodes), ...Object.keys(this.state.facts)]).size,
      totalEpisodes,
      openEpisodes,
      activeFacts,
      supersededFacts,
      reflectionRunsCount: this.state.reflectionRunsCount,
      lastReflectionAt: this.state.lastReflectionAt,
      synonymClustersCount: BANGLA_BANGLISH_CONCEPT_CLUSTERS.length,
    };
  }

  public buildCompactStatusSummaryForSelfChat(): string {
    const s = this.getStatusSnapshot();
    return [
      '🧬 *WaNexus Cognitive Memory (4-Layer) Status*',
      `• ট্র্যাকড কন্টাক্ট: *${s.trackedContactsCount}জন* | সিনোনিম ক্লাস্টার: *${s.synonymClustersCount}টি* (বাংলা↔বাংলিশ↔EN)`,
      `• এপিসোডিক মেমোরি: *${s.totalEpisodes}টি* (ওপেন: *${s.openEpisodes}টি*)`,
      `• টেম্পোরাল ফ্যাক্টস: *${s.activeFacts}টি* সক্রিয় | *${s.supersededFacts}টি* পুরোনো আপডেটেড`,
      `• রিফ্লেকশন রান: *${s.reflectionRunsCount}বার*${s.lastReflectionAt ? ` (সর্বশেষ: ${s.lastReflectionAt.slice(0, 16).replace('T', ' ')})` : ''}`,
    ].join('\n');
  }
}
