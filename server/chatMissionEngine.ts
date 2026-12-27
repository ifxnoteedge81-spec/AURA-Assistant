import fs from 'node:fs';
import path from 'node:path';
import type { ChatTurn } from './assistantEngine.ts';
import { sampleGaussianJitter } from './humanPacing.ts';

// ============================================================================
// WaNexus Conversational Chat Mission & Human Micro-Burst Style Engine
//
// Capabilities:
// 1. Pre-Knock Deep History Scan summary (minimum prior turns + owner voice)
// 2. First-Person Owner Clone Mission Loop (100% "আমি", NEVER "স্যার/অ্যাসিস্ট্যান্ট")
// 3. Archetype-aware Goal Pursuit:
//    - business_deal | client_handling | channel_growth | girlfriend_care |
//      impress_romance | custom_goal
// 4. Language & Micro-Burst Style:
//    - Opening / Knock: English + Banglish mix ("Ami ja korsi like a joke")
//    - Ongoing: Natural Banglish + English + Bangla mix
//    - Micro-Burst Splitting: short broken-up sentences sent sequentially
//      across 2-4 WhatsApp bubbles (never long essay walls)
// 5. Group Positive-Responder Funnel:
//    - Scores warm group responders and routes them to channel invite / deal DM
// ============================================================================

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
  warmthScore: number; // 0..100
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

export interface PersistedChatMissionsState {
  version: number;
  missions: ChatMissionRecord[];
  updatedAt: string;
}

const DEFAULT_MISSIONS_PATH = path.resolve('./bot-chat-missions.json');

/**
 * Splits a natural reply into 2-4 crisp short WhatsApp bubbles matching the
 * owner's real texting habit: short clauses, split thoughts ("Ami eta korlam" ->
 * "Like a joke chilo" -> "Tomake valobashi"), while protecting URLs, @mentions,
 * phone numbers, and decimals.
 */
export function splitIntoHumanMicroBubbles(
  rawText: string,
  options?: { enabled?: boolean; maxBubbles?: number; aggressiveShortSplit?: boolean }
): string[] {
  const clean = String(rawText || '').replace(/\r\n/g, '\n').trim();
  if (!clean) return [];
  if (options?.enabled === false) return [clean];

  const maxBubbles = Math.max(1, Math.min(5, Math.round(options?.maxBubbles ?? 4)));
  const aggressive = options?.aggressiveShortSplit !== false;

  // Quick bypass if single ultra-short fragment with no manual linebreaks
  if (clean.length <= 24 && !clean.includes('\n') && !/[।?!.,]\s+\S/.test(clean)) {
    return [clean];
  }

  // Mask URLs, decimals, and phone-like numbers so dots inside them don't split
  const placeholders: string[] = [];
  const maskToken = (tok: string) => {
    const idx = placeholders.length;
    placeholders.push(tok);
    return `__PH_${idx}__`;
  };

  let masked = clean
    .replace(/https?:\/\/[^\s]+/gi, (m) => maskToken(m))
    .replace(/\b\d+\.\d+\b/g, (m) => maskToken(m))
    .replace(/\b(?:www\.)?[a-z0-9-]+\.(?:com|net|org|io|bd|me|co|in|app|ai)\b/gi, (m) => maskToken(m));

  const unmask = (s: string) =>
    s.replace(/__PH_(\d+)__/g, (_all, i) => placeholders[Number(i)] || '');

  // Step 1: Split by explicit lines or explicit double-spaces/delimiters
  const initialLines = masked
    .split(/\n+/)
    .map((l) => l.trim())
    .filter(Boolean);

  // Step 2: Split sentences cleanly at । . ! ?
  const sentenceParts: string[] = [];
  for (const line of initialLines) {
    const splitSentences = line
      .split(/(?<=[।?!])\s+|(?<=\.)\s+(?=[A-Za-z\u0980-\u09FF"'(])/)
      .map((p) => p.trim())
      .filter(Boolean);
    sentenceParts.push(...splitSentences);
  }

  // Step 3: For longer sentences or owner-style multi-clause thoughts, break on natural clause markers
  const clauseParts: string[] = [];
  for (const seg of sentenceParts) {
    if (!aggressive || seg.length <= 34) {
      clauseParts.push(seg);
      continue;
    }

    // Try splitting on comma, em-dash, semicolon, or natural Banglish/Bangla pivot words
    let subParts = seg
      .split(/\s*(?:;|—|--|\|\|)\s*|,\s+(?=.{6,})/)
      .map((p) => p.trim())
      .filter(Boolean);

    if (subParts.length === 1 && seg.length > 42) {
      subParts = seg
        .split(/\s+(?=(?:আর|এরপর|এরপরে|তবে|কিন্তু|তাই|আসলে|যদিও|btw|actually|then|and\s+honestly|plus)\s+)/iu)
        .map((p) => p.trim())
        .filter(Boolean);
    }

    if (subParts.length > 1) {
      clauseParts.push(...subParts);
    } else {
      clauseParts.push(seg);
    }
  }

  // Step 4: Merge tiny orphan fragments (< 4 chars unless meaningful) and cap at maxBubbles
  const restored = clauseParts.map((p) => unmask(p).trim()).filter(Boolean);
  const merged: string[] = [];
  for (const part of restored) {
    const isTinyPunct = part.length <= 3 && !/^(?:hi|ok|no|হ্যাঁ|না|জ্বি|হুম)$/iu.test(part);
    if (isTinyPunct && merged.length > 0) {
      merged[merged.length - 1] = `${merged[merged.length - 1]} ${part}`.trim();
    } else {
      merged.push(part);
    }
  }

  if (merged.length <= maxBubbles) {
    return merged.length > 0 ? merged : [clean];
  }

  // Compress gracefully down to maxBubbles preserving short-first rhythm
  while (merged.length > maxBubbles) {
    // Merge the two shortest adjacent bubbles
    let bestIdx = merged.length - 2;
    let bestCombinedLen = Infinity;
    for (let i = 0; i < merged.length - 1; i++) {
      const comb = merged[i].length + merged[i + 1].length;
      if (comb < bestCombinedLen) {
        bestCombinedLen = comb;
        bestIdx = i;
      }
    }
    const sep = /[।?!]$/.test(merged[bestIdx]) ? ' ' : ', ';
    merged.splice(bestIdx, 2, `${merged[bestIdx]}${sep}${merged[bestIdx + 1]}`.trim());
  }

  return merged;
}

export function detectMissionArchetype(goalText: string, isGroupScope = false): ChatMissionArchetype {
  const lower = String(goalText || '').toLowerCase();
  if (
    /(?:চ্যানেল|সাবস্ক্রাইব|subscribe|follow\s*channel|channel|ফলোয়ার|যাদের\s*রেসপন্স\s*ভালো|ভালো\s*রেসপন্স)/iu.test(lower)
  ) {
    return 'channel_growth';
  }
  if (/(?:বিজনেস|ডিল|business|deal|offer|অফার|সেল|sale|বিক্রি|প্রপোজাল|proposal|প্যাকেজ|ক্র্যাক|crack)/iu.test(lower)) {
    return 'business_deal';
  }
  if (/(?:ক্লায়েন্ট|ক্লায়েন্ট|client|হ্যান্ডেল|handle|কাস্টমার|customer|প্রজেক্ট|project|সার্ভিস|service|বাজেট)/iu.test(lower)) {
    return 'client_handling';
  }
  if (/(?:গার্লফ্রেন্ড|girlfriend|gf|বউ|প্রেমিকা|রিলেশন|অভিমান|রাগ\s*ভাঙা|ভালোবাসা\s*অটুট)/iu.test(lower)) {
    return 'girlfriend_care';
  }
  if (
    /(?:ইমপ্রেস|impress|পটা|পটানো|রাজি\s*করা|ভালোবাসার\s*জন্য|প্রপোজ|ক্রাশ|crush|নতুন\s*মেয়ে|নতুন\s*মেয়ে|ভালো\s*লাগ|মন\s*জয়)/iu.test(
      lower
    )
  ) {
    return 'impress_romance';
  }
  return isGroupScope ? 'channel_growth' : 'custom_goal';
}

export function isTargetAskingToStop(text: string): boolean {
  const lower = String(text || '').toLowerCase().trim();
  if (!lower) return false;
  return /^(?:stop|stop\s+texting|don'?t\s+text|leave\s+me\s+alone|block\s+korbo|বিরক্ত\s*করবেন?\s*না|বিরক্ত\s*করো\s*না|চুপ\s*থাক|বাদ\s*দাও\s*প্লিজ|আমাকে\s*ছেড়ে\s*দাও)$/iu.test(
    lower
  ) || /(?:stop\s+(?:messaging|texting)(?:\s+me)?|don'?t\s+(?:message|text)\s+me|do\s+not\s+contact|leave\s+me\s+alone|আর\s*(?:মেসেজ|নক)\s*(?:দিও|দিবে|দিবেন|দিস)\s*না|মেসেজ\s*দিও\s*না|আর\s*বিরক্ত\s*(?:করো|করবেন|করিস|কইরো)\s*না|বিরক্ত\s*কইরো\s*না|ব্লক\s*করে\s*দিব)/iu.test(lower);
}

export function isGoalLikelyAchieved(archetype: ChatMissionArchetype, targetText: string): boolean {
  const lower = String(targetText || '').toLowerCase();
  if (!lower) return false;
  if (archetype === 'channel_growth') {
    return /(?:done|subscribed|joined|সাবস্ক্রাইব\s*করছি|সাবস্ক্রাইব\s*করেছি|জয়েন\s*করছি|জয়েন\s*হয়েছি|follow\s*disi)/iu.test(lower);
  }
  if (archetype === 'business_deal') {
    return /(?:deal\s*done|ok\s*confirm|কনফার্ম\s*করলাম|অর্ডার\s*নিবো|পেমেন্ট\s*করছি|বিকাশ\s*করছি|ডিল\s*ফাইনাল)/iu.test(lower);
  }
  if (archetype === 'impress_romance') {
    return /(?:i\s*love\s*you\s*too|love\s*u\s*too|ভালোবাসি\s*তোমাকে|আমিও\s*তোমাকে\s*ভালোবাসি|রাজি\s*আছি|হ্যাঁ\s*আমিও)/iu.test(lower);
  }
  return false;
}

export function scoreGroupResponderMessage(text: string, previousScore = 25): {
  nextScore: number;
  isWarmLead: boolean;
  isHostile: boolean;
} {
  const clean = String(text || '').trim();
  const lower = clean.toLowerCase();

  if (
    /(?:spam|বট|bot|ফালতু|বিরক্ত|চুপ|block|scam|ধোঁকা|ভুয়া|fake|মারা\s*খা|ভাগ)/iu.test(lower)
  ) {
    return {
      nextScore: Math.max(0, previousScore - 35),
      isWarmLead: false,
      isHostile: true,
    };
  }

  let delta = 12;
  if (clean.length >= 14) delta += 10;
  if (/[?؟]/.test(clean)) delta += 12; // Curiosity / engagement question!
  if (
    /(?:আগ্রহী|interested|tell\s*me|কিভাবে|কীভাবে|কেমন|ভাই|bro|সত্যি|দারুণ|অস্থির|ভালো|nice|cool|awesome|great|link|দাও|চাই|কথা\s*বলি|হ্যাঁ|জি|জ্বি|sure|okay|haha|hehe|😂|😄|❤️|🔥|🤩|👍)/iu.test(
      lower
    )
  ) {
    delta += 24;
  }

  const nextScore = Math.max(0, Math.min(100, previousScore + delta));
  return {
    nextScore,
    isWarmLead: nextScore >= 58,
    isHostile: false,
  };
}

export function summarizeScannedHistory(params: {
  turns: ChatTurn[];
  sources: string[];
  detectedPronoun?: 'tui' | 'tumi' | 'apni' | 'unknown';
  contactName: string;
}): MissionHistoryScanSummary {
  const turns = params.turns || [];
  const ownerSampleLines = turns
    .filter((t) => t.role === 'assistant' && t.text && !t.text.startsWith('[Owner'))
    .slice(-6)
    .map((t) => t.text.trim().slice(0, 120));

  const recentSnippet = turns
    .slice(-8)
    .map((t) => `${t.role === 'user' ? params.contactName : 'আমি'}: ${t.text.trim().slice(0, 90)}`)
    .join(' | ');

  // Infer pronoun from owner's own prior messages if unknown
  let inferredPronoun = params.detectedPronoun || 'unknown';
  if (inferredPronoun === 'unknown') {
    const joined = ownerSampleLines.join(' ').toLowerCase();
    if (/(?:\btui\b|\btor\b|\btoke\b|তুই|তোর|তোকে)/iu.test(joined)) inferredPronoun = 'tui';
    else if (/(?:\btumi\b|\btomar\b|\btomake\b|তুমি|তোমার|তোমাকে)/iu.test(joined)) inferredPronoun = 'tumi';
    else if (/(?:\bapni\b|\bapnar\b|আপনি|আপনার|আপনাকে)/iu.test(joined)) inferredPronoun = 'apni';
  }

  return {
    scannedTurnsCount: turns.length,
    scannedSources: params.sources,
    lastTopicSummary: recentSnippet
      ? recentSnippet.slice(0, 500)
      : 'আগে কোনো চ্যাট ইতিহাস পাওয়া যায়নি—নতুনভাবে ন্যাচারাল কথোপকথন শুরু হবে।',
    detectedPronoun: inferredPronoun,
    ownerSampleLines,
    scannedAt: new Date().toISOString(),
  };
}

export function computeMicroBubblePauseMs(bubbleText: string): number {
  const len = Math.max(4, Math.min(80, bubbleText.length));
  const jitter = sampleGaussianJitter(0.5, 0.2);
  return Math.round(550 + len * 16 + jitter * 520);
}

export function computeStaggeredMicroBurstPlan(
  bubbles: string[],
  options?: {
    spreadSec?: number;
    randomizeDelays?: boolean;
  }
): number[] {
  if (!Array.isArray(bubbles) || bubbles.length === 0) return [];
  if (bubbles.length === 1) return [0];

  const spreadSecRaw = typeof options?.spreadSec === 'number' && Number.isFinite(options.spreadSec)
    ? options.spreadSec
    : 55;
  const spreadSec = Math.max(0, Math.min(120, spreadSecRaw));
  const randomize = options?.randomizeDelays !== false;
  const gaps = bubbles.length - 1;

  if (spreadSec <= 0) {
    return bubbles.map((b, idx) => (idx === 0 ? 0 : computeMicroBubblePauseMs(b)));
  }

  const maxSpreadMs = spreadSec * 1000;
  // Total pause budget stays comfortably inside the configured spread window (e.g. 42s-58s when spreadSec=55)
  const targetRatio = randomize ? 0.72 + Math.random() * 0.26 : 0.9;
  const minFloorPerGap = Math.min(1800, Math.max(700, Math.floor(maxSpreadMs / (gaps * 2))));
  const totalBudgetMs = Math.max(
    gaps * minFloorPerGap,
    Math.min(maxSpreadMs, Math.round(maxSpreadMs * targetRatio))
  );

  if (!randomize) {
    const evenBase = Math.round(totalBudgetMs / gaps);
    return bubbles.map((_, idx) => (idx === 0 ? 0 : evenBase));
  }

  // Varied human pacing shapes (quick-long-medium, pause-quick-long, etc.) so bubbles never look evenly spaced
  const baseWeightProfiles: number[][] = [
    [0.14, 0.52, 0.34],
    [0.42, 0.16, 0.42],
    [0.24, 0.14, 0.62],
    [0.56, 0.28, 0.16],
    [0.18, 0.35, 0.47],
  ];
  const chosenProfile = baseWeightProfiles[Math.floor(Math.random() * baseWeightProfiles.length)];
  const rawWeights: number[] = [];
  for (let i = 0; i < gaps; i++) {
    const profileWeight = chosenProfile[i % chosenProfile.length];
    const lenFactor = 0.85 + Math.min(0.45, (bubbles[i + 1]?.length || 10) / 80);
    const jitter = 0.65 + Math.random() * 0.75;
    rawWeights.push(Math.max(0.08, profileWeight * lenFactor * jitter));
  }

  const weightSum = rawWeights.reduce((acc, w) => acc + w, 0) || gaps;
  const rawPauses = rawWeights.map((w) => Math.max(minFloorPerGap, Math.round((w / weightSum) * totalBudgetMs)));

  // Guarantee non-uniform varied feel when spread is large enough (>= 10s)
  if (totalBudgetMs >= 10_000 && rawPauses.length >= 2) {
    for (let i = 1; i < rawPauses.length; i++) {
      if (Math.abs(rawPauses[i] - rawPauses[i - 1]) < 1500) {
        const shift = Math.min(2400, Math.max(800, Math.round(rawPauses[i] * 0.22)));
        if (rawPauses[i - 1] - shift >= minFloorPerGap) {
          rawPauses[i - 1] -= shift;
          rawPauses[i] += shift;
        }
      }
    }
  }

  // Re-clamp sum strictly inside maxSpreadMs
  let sum = rawPauses.reduce((acc, p) => acc + p, 0);
  if (sum > maxSpreadMs) {
    const scale = maxSpreadMs / sum;
    for (let i = 0; i < rawPauses.length; i++) {
      rawPauses[i] = Math.max(700, Math.floor(rawPauses[i] * scale));
    }
    sum = rawPauses.reduce((acc, p) => acc + p, 0);
    if (sum > maxSpreadMs && rawPauses.length > 0) {
      rawPauses[0] = Math.max(500, rawPauses[0] - (sum - maxSpreadMs));
    }
  }

  return [0, ...rawPauses];
}

export class ChatMissionEngine {
  private missions = new Map<string, ChatMissionRecord>();
  private readonly persistPath: string;
  private saveTimer: ReturnType<typeof setTimeout> | null = null;
  private onPersistExternal?: (state: PersistedChatMissionsState) => void;

  constructor(options?: {
    persistPath?: string;
    onPersistExternal?: (state: PersistedChatMissionsState) => void;
  }) {
    this.persistPath = options?.persistPath || DEFAULT_MISSIONS_PATH;
    this.onPersistExternal = options?.onPersistExternal;
    this.loadFromDisk();
  }

  public setExternalPersistHook(fn: (state: PersistedChatMissionsState) => void) {
    this.onPersistExternal = fn;
  }

  private loadFromDisk() {
    try {
      if (!fs.existsSync(this.persistPath)) return;
      const raw = JSON.parse(fs.readFileSync(this.persistPath, 'utf8')) as Partial<PersistedChatMissionsState>;
      if (Array.isArray(raw?.missions)) {
        for (const m of raw.missions) {
          if (m && typeof m === 'object' && m.id && m.targetJid) {
            this.missions.set(m.id, {
              ...m,
              warmResponders: m.warmResponders || {},
              historyScan: m.historyScan || null,
            });
          }
        }
      }
    } catch (err) {
      console.warn('[ChatMissionEngine] Disk load skipped:', (err as Error).message);
    }
  }

  public hydrateFromExternalState(rawState: Record<string, unknown> | null | undefined) {
    if (!rawState || !Array.isArray(rawState.missions)) return;
    let changed = false;
    for (const raw of rawState.missions as ChatMissionRecord[]) {
      if (!raw || !raw.id || !raw.targetJid) continue;
      const existing = this.missions.get(raw.id);
      if (!existing || Date.parse(raw.updatedAt || '') > Date.parse(existing.updatedAt || '')) {
        this.missions.set(raw.id, {
          ...raw,
          warmResponders: raw.warmResponders || {},
          historyScan: raw.historyScan || null,
        });
        changed = true;
      }
    }
    if (changed) this.schedulePersist();
  }

  public exportState(): PersistedChatMissionsState {
    return {
      version: 1,
      missions: Array.from(this.missions.values())
        .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
        .slice(0, 60),
      updatedAt: new Date().toISOString(),
    };
  }

  private schedulePersist() {
    if (this.saveTimer) clearTimeout(this.saveTimer);
    this.saveTimer = setTimeout(() => {
      this.saveTimer = null;
      this.persistNow();
    }, 350);
    this.saveTimer.unref?.();
  }

  public persistNow() {
    try {
      const state = this.exportState();
      const tmp = `${this.persistPath}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(state, null, 2), 'utf8');
      fs.renameSync(tmp, this.persistPath);
      this.onPersistExternal?.(state as unknown as PersistedChatMissionsState);
    } catch (err) {
      console.warn('[ChatMissionEngine] Persist failed:', (err as Error).message);
    }
  }

  public createOrReplaceMission(input: {
    scope: ChatMissionScope;
    targetJid: string;
    targetPhone?: string;
    targetName: string;
    goal: string;
    channelUrl?: string;
    languageStyle?: MissionLanguageStyle;
    microBurstEnabled?: boolean;
    autoDmWarmResponders?: boolean;
    historyScan?: MissionHistoryScanSummary | null;
  }): ChatMissionRecord {
    const nowIso = new Date().toISOString();
    const targetTail = String(input.targetPhone || input.targetJid).replace(/\D/g, '').slice(-10);

    // Pause any previous active mission for the exact same target so goals don't conflict
    for (const existing of this.missions.values()) {
      if (existing.status !== 'active') continue;
      const exTail = String(existing.targetPhone || existing.targetJid).replace(/\D/g, '').slice(-10);
      if (
        existing.targetJid === input.targetJid ||
        (existing.scope === 'dm' && input.scope === 'dm' && targetTail.length >= 8 && exTail === targetTail)
      ) {
        existing.status = 'paused';
        existing.outcomeNote = 'Superseded by newer owner mission';
        existing.updatedAt = nowIso;
      }
    }

    const id = `msn_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
    const archetype = detectMissionArchetype(input.goal, input.scope === 'group_funnel');

    const record: ChatMissionRecord = {
      id,
      scope: input.scope,
      archetype,
      targetJid: input.targetJid,
      targetPhone: (input.targetPhone || '').replace(/\D/g, ''),
      targetName: input.targetName || input.targetJid,
      goal: input.goal.trim().slice(0, 800),
      channelUrl: (input.channelUrl || '').trim().slice(0, 300),
      languageStyle: input.languageStyle || 'english_banglish_mix',
      microBurstEnabled: input.microBurstEnabled !== false,
      autoDmWarmResponders: input.autoDmWarmResponders !== false,
      status: 'active',
      knockSentCount: 0,
      targetRepliesCount: 0,
      botTurnsCount: 0,
      lastKnockText: '',
      lastTargetMessage: '',
      lastBotReplyText: '',
      outcomeNote: 'Mission armed after pre-knock history scan.',
      historyScan: input.historyScan || null,
      warmResponders: {},
      createdAt: nowIso,
      updatedAt: nowIso,
    };

    this.missions.set(id, record);
    this.persistNow();
    return record;
  }

  public getMission(id: string): ChatMissionRecord | null {
    return this.missions.get(id) || null;
  }

  public listMissions(statusFilter?: ChatMissionStatus): ChatMissionRecord[] {
    return Array.from(this.missions.values())
      .filter((m) => !statusFilter || m.status === statusFilter)
      .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
  }

  public findActiveMissionForChat(params: {
    jids?: Array<string | undefined | null>;
    phone?: string;
    scope?: ChatMissionScope;
  }): ChatMissionRecord | null {
    const jidSet = new Set(
      (params.jids || [])
        .filter((j): j is string => Boolean(j))
        .map((j) => j.split(':')[0].trim().toLowerCase())
    );
    const phoneTail = String(params.phone || '').replace(/\D/g, '').slice(-10);

    for (const m of this.missions.values()) {
      if (m.status !== 'active') continue;
      if (params.scope && m.scope !== params.scope) continue;
      if (jidSet.has(m.targetJid.split(':')[0].toLowerCase())) {
        return m;
      }
      if (m.scope === 'dm' && phoneTail.length >= 8) {
        const mTail = (m.targetPhone || m.targetJid.split('@')[0]).replace(/\D/g, '').slice(-10);
        if (mTail === phoneTail) return m;
      }
    }
    return null;
  }

  public recordKnockSent(missionId: string, knockText: string) {
    const m = this.missions.get(missionId);
    if (!m) return;
    m.knockSentCount += 1;
    m.botTurnsCount += 1;
    m.lastKnockText = knockText;
    m.lastBotReplyText = knockText;
    m.updatedAt = new Date().toISOString();
    this.schedulePersist();
  }

  public recordTargetTurnAndEvaluate(
    missionId: string,
    params: { senderJid: string; senderPhone?: string; senderName: string; messageText: string }
  ): {
    shouldStop: boolean;
    goalCompleted: boolean;
    responderState?: GroupResponderState;
    newlyWarmLead: boolean;
  } {
    const m = this.missions.get(missionId);
    if (!m) return { shouldStop: false, goalCompleted: false, newlyWarmLead: false };

    const nowIso = new Date().toISOString();
    m.targetRepliesCount += 1;
    m.lastTargetMessage = params.messageText.slice(0, 400);
    m.updatedAt = nowIso;

    if (m.scope === 'dm' && isTargetAskingToStop(params.messageText)) {
      m.status = 'stopped_by_target';
      m.outcomeNote = `Target asked to pause/stop ("${params.messageText.slice(0, 80)}") — stopped respectfully.`;
      this.persistNow();
      return { shouldStop: true, goalCompleted: false, newlyWarmLead: false };
    }

    if (m.scope === 'dm' && isGoalLikelyAchieved(m.archetype, params.messageText)) {
      m.status = 'completed';
      m.outcomeNote = `Mission goal achieved (${m.archetype}) based on target reply!`;
      this.persistNow();
      return { shouldStop: false, goalCompleted: true, newlyWarmLead: false };
    }

    let newlyWarmLead = false;
    let responderState: GroupResponderState | undefined;
    if (m.scope === 'group_funnel') {
      const key = (params.senderPhone || params.senderJid || params.senderName).replace(/[:\s]+/g, '_');
      const prev = m.warmResponders[key];
      const scored = scoreGroupResponderMessage(params.messageText, prev?.warmthScore ?? 25);
      const wasWarm = Boolean(prev?.isWarmLead);
      responderState = {
        senderJid: params.senderJid,
        senderPhone: (params.senderPhone || '').replace(/\D/g, ''),
        senderName: params.senderName || prev?.senderName || 'Member',
        replyCount: (prev?.replyCount || 0) + 1,
        warmthScore: scored.nextScore,
        isWarmLead: scored.isWarmLead,
        lastMessage: params.messageText.slice(0, 220),
        lastRepliedAt: nowIso,
        dmFollowupStatus: prev?.dmFollowupStatus || 'none',
      };
      m.warmResponders[key] = responderState;
      newlyWarmLead = !wasWarm && responderState.isWarmLead && responderState.dmFollowupStatus === 'none';
    }

    this.schedulePersist();
    return { shouldStop: false, goalCompleted: false, responderState, newlyWarmLead };
  }

  public markGroupResponderDmStatus(
    missionId: string,
    senderKeyOrPhoneOrJid: string,
    status: GroupResponderState['dmFollowupStatus']
  ) {
    const m = this.missions.get(missionId);
    if (!m) return;
    const cleanNeedle = senderKeyOrPhoneOrJid.replace(/\D/g, '').slice(-10);
    for (const [k, r] of Object.entries(m.warmResponders)) {
      if (
        k === senderKeyOrPhoneOrJid ||
        r.senderJid === senderKeyOrPhoneOrJid ||
        (cleanNeedle.length >= 8 && r.senderPhone.endsWith(cleanNeedle))
      ) {
        r.dmFollowupStatus = status;
        m.updatedAt = new Date().toISOString();
        this.schedulePersist();
        return;
      }
    }
  }

  public recordBotMissionReply(missionId: string, replyText: string) {
    const m = this.missions.get(missionId);
    if (!m) return;
    m.botTurnsCount += 1;
    m.lastBotReplyText = replyText.slice(0, 500);
    m.updatedAt = new Date().toISOString();
    this.schedulePersist();
  }

  public updateMissionStatus(
    idOrQuery: string,
    status: ChatMissionStatus,
    note?: string
  ): ChatMissionRecord | null {
    const q = (idOrQuery || '').trim().toLowerCase();
    const target =
      this.missions.get(idOrQuery) ||
      Array.from(this.missions.values()).find(
        (m) =>
          m.id.toLowerCase() === q ||
          m.targetName.toLowerCase().includes(q) ||
          (q.replace(/\D/g, '').length >= 7 && m.targetPhone.endsWith(q.replace(/\D/g, '').slice(-10)))
      );
    if (!target) return null;
    target.status = status;
    if (note) target.outcomeNote = note;
    target.updatedAt = new Date().toISOString();
    this.persistNow();
    return target;
  }

  public deleteMission(id: string): boolean {
    const ok = this.missions.delete(id);
    if (ok) this.persistNow();
    return ok;
  }

  public buildMissionSystemDirective(
    mission: ChatMissionRecord,
    opts?: { isOpeningKnock?: boolean; isWarmGroupMember?: GroupResponderState; channelSummaryHint?: string }
  ): string {
    const archetypeGuide: Record<ChatMissionArchetype, string> = {
      business_deal:
        'OBJECTIVE TYPE — BUSINESS DEAL: Build genuine rapport first, understand their pain/need, pitch clear value confidently without sounding pushy, handle objections logically, and guide toward a concrete deal/agreement.',
      client_handling:
        'OBJECTIVE TYPE — CLIENT HANDLING: Act smoothly like the owner managing the client—reassuring, clear, responsive on scope/timeline/quality, making them feel valued and confident.',
      channel_growth:
        'OBJECTIVE TYPE — GROUP FUNNEL & CHANNEL INVITE: Chat naturally and playfully first! When they reply warmly/positively, appreciate their vibe and casually invite them to join/subscribe to the owner’s WhatsApp Channel' +
        (mission.channelUrl ? ` (${mission.channelUrl})` : opts?.channelSummaryHint ? ` (${opts.channelSummaryHint})` : '') +
        ' or explore the offer—zero spammy copy-paste!',
      girlfriend_care:
        'OBJECTIVE TYPE — GIRLFRIEND CARE: Mirror the owner’s exact affectionate, playful, caring relationship history! Notice moods (অভিমান/রাগ/miss), tease softly, reassure lovingly, and stay 100% consistent with previous promises.',
      impress_romance:
        'OBJECTIVE TYPE — IMPRESS & WIN HEART RESPECTFULLY: Be charming, attentive, witty, slightly playful/flirty, and deeply observant of her exact words. Make her smile, feel special, and naturally want to talk more & fall for you—always respectful and graceful, never pushy or repetitive.',
      custom_goal:
        'OBJECTIVE TYPE — OWNER CUSTOM MISSION: Pursue the owner’s exact objective smoothly and naturally in real human dialogue.',
    };

    const isEarlyTurn = Boolean(opts?.isOpeningKnock) || mission.botTurnsCount <= 1;
    const languageRule =
      mission.languageStyle === 'english_banglish_mix' && isEarlyTurn
        ? 'LANGUAGE RULE (FIRST KNOCK / EARLY TURN): Start in a natural **English + Banglish mix**! Include 1 crisp English sentence/phrase + English-infused Banglish (e.g., "Hey, quick kotha chilo", "Ami ja korsi like a joke tbh", "Hope u r doing great"). Mirror gently if they strongly prefer pure Bangla later.'
        : 'LANGUAGE RULE (OWNER VOICE MIX): Write in natural **Banglish (Bangla in English letters) + crisp English phrases + occasional natural Bangla script**, matching the owner’s real texting vibe and previous lines in this chat.';

    const bubbleRule = mission.microBurstEnabled
      ? [
          'MICRO-BUBBLE SHORT SENTENCE RULE (CRITICAL — THIS IS HOW THE OWNER TEXTS!):',
          '- NEVER write long paragraphs or multi-clause essays in one block!',
          '- Write in **2 to 4 ultra-short, natural broken thoughts** separated by newlines (`\\n`), as if sending quick back-to-back WhatsApp messages.',
          '- Example: "Hey wait\\nAmi ja korsi like a joke chilo\\nSeriously rag korso naki?" OR "আচ্ছা শোনো\\nএকটা কথা বলি\\nতোমাকে অনেক মিস করি"।',
        ].join('\n')
      : 'Keep messages short, punchy, and human (1-2 brief lines).';

    const scanInfo = mission.historyScan
      ? [
          `PRE-SCANNED CHAT MEMORY (${mission.historyScan.scannedTurnsCount} prior turns, Pronoun: ${mission.historyScan.detectedPronoun}):`,
          `- Prior Topic Context: ${mission.historyScan.lastTopicSummary}`,
          mission.historyScan.ownerSampleLines.length > 0
            ? `- Owner's REAL past lines in this chat (MIMIC THIS EXACT STYLE): ${mission.historyScan.ownerSampleLines.map((l) => `"${l}"`).join(' | ')}`
            : '',
        ]
          .filter(Boolean)
          .join('\n')
      : '';

    const warmHint = opts?.isWarmGroupMember
      ? `WARM RESPONDER DETECTED (${opts.isWarmGroupMember.senderName}, warmth ${opts.isWarmGroupMember.warmthScore}/100): They are responding positively! Now smoothly weave in the mission invite/offer.`
      : '';

    return [
      `🎭 ACTIVE OWNER CLONE MISSION (#${mission.id} · ${mission.archetype}):`,
      `- CRITICAL FIRST-PERSON CLONE OVERRIDE: You ARE the owner ("আমি") texting personally! NEVER say "স্যার", "বট", "অ্যাসিস্ট্যান্ট", "ব্যস্ত আছেন", or "নোট করে রাখলাম". They MUST believe it is 100% the owner himself chatting live!`,
      `- Owner's Mission Goal: "${mission.goal}"`,
      `- ${archetypeGuide[mission.archetype]}`,
      `- POINT-BY-POINT LISTENING ("প্রতিটা কথা ধরে ধরে"): Carefully address EVERY question, joke, emotion, or detail in their latest message so they feel genuinely heard—never give a generic template!`,
      `- ${languageRule}`,
      `- ${bubbleRule}`,
      scanInfo,
      warmHint,
    ]
      .filter(Boolean)
      .join('\n');
  }
}
