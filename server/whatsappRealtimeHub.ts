import fs from 'node:fs';
import path from 'node:path';

// ============================================================================
// WaNexus WhatsApp Realtime Hub (Channels, Unified Feed, Media Vault,
// BD-Time Scheduler, Group Moderation Store & Smart Reaction Helpers)
// Render / Node.js Production Module (WhatsApp-Only, Atomic Persistence)
// ============================================================================

export type RealtimeSourceType = 'dm' | 'group' | 'story' | 'channel';

export interface RealtimeFeedEvent {
  id: string;
  dedupeKey: string;
  sourceType: RealtimeSourceType;
  chatJid: string;
  sourceTitle: string;
  senderName: string;
  mediaKind: string;
  contentText: string;
  aiSummary: string;
  eventAtMs: number;
}

export interface WhatsAppChannelRecord {
  jid: string;
  name: string;
  lastPostText: string;
  lastMediaKind: string;
  postCount: number;
  updatedAt: string;
}

export interface MediaVaultRecord {
  id: string;
  sourceType: RealtimeSourceType;
  chatJid: string;
  senderName: string;
  mediaKind: string;
  summary: string;
  captionOrTranscript: string;
  mimeType: string;
  durationSec: number;
  createdAt: string;
}

export interface ScheduledWaMessage {
  id: string;
  targetJid: string;
  targetName: string;
  messageText: string;
  scheduledAtMs: number;
  recurrence: 'once' | 'daily';
  status: 'pending' | 'sent' | 'cancelled' | 'failed';
  createdAt: string;
  lastSentAt?: string;
  lastError?: string;
}

export interface GroupFocusRuleRecord {
  targetKey: string;
  targetName: string;
  ruleText: string;
  excludeOthers: boolean;
  updatedAt: string;
}

export interface PersistedRealtimeHubState {
  version: number;
  channels: Record<string, WhatsAppChannelRecord>;
  realtimeFeed: RealtimeFeedEvent[];
  mediaVault: MediaVaultRecord[];
  scheduledMessages: ScheduledWaMessage[];
  antiBadWordGroups: Record<string, boolean>;
  antiStickerGroups: Record<string, boolean>;
  antiBadWordAllGroups: boolean;
  antiStickerAllGroups: boolean;
  groupWarnings: Record<string, Record<string, number>>;
  groupFocusRules: Record<string, GroupFocusRuleRecord>;
  groupCustomRules: Record<string, string>;
  updatedAt: string;
}

const DEFAULT_HUB_PATH = path.resolve('./bot-realtime-hub.json');

const BANGLA_DIGITS: Record<string, string> = {
  '০': '0',
  '১': '1',
  '২': '2',
  '৩': '3',
  '৪': '4',
  '৫': '5',
  '৬': '6',
  '৭': '7',
  '৮': '8',
  '৯': '9',
};

export function banglaDigitsToAscii(input: string): string {
  return String(input || '').replace(/[০-৯]/g, (d) => BANGLA_DIGITS[d] || d);
}

export function formatDhakaDateTime(tsMs: number): string {
  try {
    return new Intl.DateTimeFormat('en-GB', {
      timeZone: 'Asia/Dhaka',
      year: 'numeric',
      month: 'short',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hour12: true,
    }).format(new Date(tsMs));
  } catch {
    return new Date(tsMs).toISOString();
  }
}

export function parseBanglaDurationMs(text: string): number | null {
  const ascii = banglaDigitsToAscii(text).toLowerCase();
  const match = ascii.match(
    /(\d+(?:\.\d+)?)\s*(ms|মিলি\s*সেকেন্ড|সেকেন্ড|সে\.?|sec(?:onds?)?|s\b|মিনিট|মি\.?|min(?:utes?)?|m\b|ঘণ্টা|ঘন্টা|hr|hours?|h\b)/i
  );
  if (!match) return null;
  const num = Number(match[1]);
  if (!Number.isFinite(num) || num < 0) return null;
  const unit = match[2];
  if (/^(?:ms|মিলি)/i.test(unit)) return Math.round(num);
  if (/^(?:সে|sec|s$)/i.test(unit)) return Math.round(num * 1000);
  if (/^(?:মি|min|m$)/i.test(unit)) return Math.round(num * 60_000);
  if (/^(?:ঘ|hr|hour|h$)/i.test(unit)) return Math.round(num * 3_600_000);
  return null;
}

export function parseDhakaScheduleTimestamp(input: string, nowMs = Date.now()): { tsMs: number; recurrence: 'once' | 'daily' } | null {
  const ascii = banglaDigitsToAscii(input).toLowerCase().trim();
  const recurrence: 'once' | 'daily' = /(?:প্রতিদিন|daily|every\s*day|রো[জজ])/i.test(ascii) ? 'daily' : 'once';

  // Relative delay: "5 মিনিট পর", "30 সেকেন্ড পরে", "in 2 hours"
  const relMatch = ascii.match(/(?:(\d+)\s*(সেকেন্ড|sec|seconds?|মিনিট|min|minutes?|ঘণ্টা|ঘন্টা|hour|hours?)\s*(?:পর|পরে|later))/i) ||
    ascii.match(/(?:in\s+(\d+)\s*(sec|seconds?|min|minutes?|hour|hours?))/i);
  if (relMatch) {
    const val = Number(relMatch[1]);
    const u = relMatch[2];
    if (Number.isFinite(val) && val > 0) {
      const mult = /সেকেন্ড|sec/i.test(u) ? 1000 : /মিনিট|min/i.test(u) ? 60_000 : 3_600_000;
      return { tsMs: nowMs + val * mult, recurrence };
    }
  }

  // Absolute Dhaka time: "সকাল 9:30", "রাত 10টা", "14:00", "9:00 pm"
  const timeMatch = ascii.match(/(?:(সকাল|দুপুর|বিকাল|বিকেল|সন্ধ্যা|রাত|ভোর)\s*)?(\d{1,2})(?::(\d{2}))?\s*(?:টা|টার)?\s*(am|pm)?/i);
  if (!timeMatch) return null;
  const bnPeriod = timeMatch[1] || '';
  let hour = Number(timeMatch[2]);
  const minute = Number(timeMatch[3] || 0);
  const ampm = (timeMatch[4] || '').toLowerCase();

  if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
  if (ampm === 'pm' && hour < 12) hour += 12;
  if (ampm === 'am' && hour === 12) hour = 0;
  if (!ampm && bnPeriod) {
    if (/(?:দুপুর|বিকাল|বিকেল|সন্ধ্যা)/i.test(bnPeriod) && hour < 12) hour += 12;
    else if (/রাত/i.test(bnPeriod) && hour >= 6 && hour < 12) hour += 12;
    else if (/রাত/i.test(bnPeriod) && hour === 12) hour = 0;
  }

  // Convert Asia/Dhaka (+06:00, no DST) to UTC millis
  const dhakaOffsetMs = 6 * 60 * 60_000;
  const dhakaNow = new Date(nowMs + dhakaOffsetMs);
  let targetUtcMs =
    Date.UTC(dhakaNow.getUTCFullYear(), dhakaNow.getUTCMonth(), dhakaNow.getUTCDate(), hour, minute, 0, 0) -
    dhakaOffsetMs;

  if (/(?:আগামীকাল|কাল|tomorrow)/i.test(ascii)) {
    targetUtcMs += 24 * 3_600_000;
  } else if (/(?:পরশু|day after tomorrow)/i.test(ascii)) {
    targetUtcMs += 48 * 3_600_000;
  } else if (targetUtcMs <= nowMs + 5_000) {
    targetUtcMs += 24 * 3_600_000;
  }
  return { tsMs: targetUtcMs, recurrence };
}

const BAD_WORD_PATTERNS: RegExp[] = [
  /\b(?:fuck(?:ing|er)?|motherfucker|bitch|asshole|bastard|dickhead|slut|whore)\b/i,
  /(?:মাগি|খানকি|চোদ|চোদা|বাল\s*ছাল|মাদারচোদ|বাইনচোদ|শুয়োরের\s*বাচ্চা|কুত্তার\s*বাচ্চা|হারামজাদা)/,
];

export function containsBadWord(text: string): boolean {
  if (!text) return false;
  return BAD_WORD_PATTERNS.some((p) => p.test(text));
}

export function pickSmartMessageReaction(incomingText: string, mediaKind = 'text'): string {
  const t = (incomingText || '').trim();
  const lower = t.toLowerCase();
  if (!t && mediaKind === 'text') return '';
  if (/(?:আলহামদুলিল্লাহ|মাশাআল্লাহ|অসাধারণ|দারুণ|চমৎকার|জোস|অস্থির|congrats|congratulations|awesome|amazing|nice|great|super|osthir|joss|valo\s*hoise|ভালো\s*হয়েছে|ভালো\s*হয়েছে)/i.test(t)) {
    return '❤️';
  }
  if (/(?:😂|🤣|😅|haha|hehe|lol|lmao|মজা|হাসি|হাহা|জোক|joke)/i.test(lower)) {
    return '😂';
  }
  if (/(?:😢|😭|💔|sad|কষ্ট|মন\s*খারাপ|দুঃখ|sorry|দুঃখিত|ক্ষমা)/i.test(lower)) {
    return '🫂';
  }
  if (/(?:thanks?|thank\s*you|ধন্যবাদ|থ্যাংকস|tq|thx|tnx|শুকরিয়া|জাজাকাল্লাহ)/i.test(lower)) {
    return '🙏';
  }
  if (/(?:🔥|বুম|পাওয়ার|fire|legend|boss|সেরা)/i.test(lower)) {
    return '🔥';
  }
  if (/(?:ok|okay|ঠিক\s*আছে|আচ্ছা|বুঝেছি|done|got\s*it|জি|হ্যাঁ|হুম|hmm|ইনশাআল্লাহ|inshallah)/i.test(lower)) {
    return '👍';
  }
  if (/(?:কেমন\s*আছো|কেমন\s*আছেন|kemon\s*acho|kmn\s*aso|assalamu|আসসালামু|salam|সালাম|hi\b|hello\b|হাই|হ্যালো)/i.test(lower)) {
    return '👋';
  }
  if (/(?:\?|কীভাবে|কেন|কোথায়|কখন|কত)/i.test(t)) {
    return '👀';
  }
  if (mediaKind === 'image' || mediaKind === 'video') return '❤️';
  if (mediaKind === 'audio') return '👍';
  if (mediaKind === 'sticker') return '😄';
  return '👍';
}

function createEmptyState(): PersistedRealtimeHubState {
  return {
    version: 1,
    channels: {},
    realtimeFeed: [],
    mediaVault: [],
    scheduledMessages: [],
    antiBadWordGroups: {},
    antiStickerGroups: {},
    antiBadWordAllGroups: false,
    antiStickerAllGroups: false,
    groupWarnings: {},
    groupFocusRules: {},
    groupCustomRules: {},
    updatedAt: new Date().toISOString(),
  };
}

export class WhatsappRealtimeHub {
  private readonly filePath: string;
  private state: PersistedRealtimeHubState;
  private persistTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly seenDedupeKeys = new Map<string, number>();

  constructor(filePath = DEFAULT_HUB_PATH) {
    this.filePath = filePath;
    this.state = this.loadAtomic();
  }

  private loadAtomic(): PersistedRealtimeHubState {
    for (const candidate of [this.filePath, `${this.filePath}.bak`]) {
      if (!fs.existsSync(candidate)) continue;
      try {
        const raw = fs.readFileSync(candidate, 'utf8').trim();
        if (!raw) continue;
        const parsed = JSON.parse(raw) as Partial<PersistedRealtimeHubState>;
        return {
          ...createEmptyState(),
          ...parsed,
          channels: parsed.channels || {},
          realtimeFeed: Array.isArray(parsed.realtimeFeed) ? parsed.realtimeFeed.slice(0, 180) : [],
          mediaVault: Array.isArray(parsed.mediaVault) ? parsed.mediaVault.slice(0, 150) : [],
          scheduledMessages: Array.isArray(parsed.scheduledMessages) ? parsed.scheduledMessages.slice(0, 120) : [],
          antiBadWordGroups: parsed.antiBadWordGroups || {},
          antiStickerGroups: parsed.antiStickerGroups || {},
          antiBadWordAllGroups: parsed.antiBadWordAllGroups === true,
          antiStickerAllGroups: parsed.antiStickerAllGroups === true,
          groupWarnings: parsed.groupWarnings || {},
          groupFocusRules: parsed.groupFocusRules || {},
          groupCustomRules: parsed.groupCustomRules || {},
        };
      } catch {
        // Fallback to .bak or fresh state
      }
    }
    return createEmptyState();
  }

  private schedulePersist() {
    if (this.persistTimer) return;
    this.persistTimer = setTimeout(() => {
      this.persistTimer = null;
      this.persistNow();
    }, 1200);
    this.persistTimer.unref?.();
  }

  public persistNow() {
    try {
      this.state.updatedAt = new Date().toISOString();
      const tmp = `${this.filePath}.tmp`;
      const bak = `${this.filePath}.bak`;
      fs.writeFileSync(tmp, JSON.stringify(this.state, null, 2), 'utf8');
      if (fs.existsSync(this.filePath)) {
        try {
          fs.copyFileSync(this.filePath, bak);
        } catch {
          // ignore backup failure
        }
      }
      fs.renameSync(tmp, this.filePath);
    } catch {
      // ignore read-only fs errors
    }
  }

  public pruneCaches() {
    const now = Date.now();
    for (const [k, exp] of this.seenDedupeKeys.entries()) {
      if (exp <= now) this.seenDedupeKeys.delete(k);
    }
  }

  public recordRealtimeEvent(input: Omit<RealtimeFeedEvent, 'id'>): boolean {
    const now = Date.now();
    if (input.dedupeKey) {
      const exp = this.seenDedupeKeys.get(input.dedupeKey);
      if (exp && exp > now) return false;
      this.seenDedupeKeys.set(input.dedupeKey, now + 15 * 60_000);
    }
    const ev: RealtimeFeedEvent = {
      id: `rt_${now}_${Math.floor(Math.random() * 10000)}`,
      ...input,
      contentText: String(input.contentText || '').slice(0, 500),
      aiSummary: String(input.aiSummary || '').slice(0, 320),
    };
    this.state.realtimeFeed.unshift(ev);
    if (this.state.realtimeFeed.length > 180) {
      this.state.realtimeFeed.length = 180;
    }
    this.schedulePersist();
    return true;
  }

  public recordChannelPost(params: {
    channelJid: string;
    channelName: string;
    text: string;
    mediaKind: string;
    msgId?: string;
    timestampMs?: number;
  }) {
    const cleanName = params.channelName?.trim() || params.channelJid.split('@')[0];
    const existing = this.state.channels[params.channelJid];
    const updated: WhatsAppChannelRecord = {
      jid: params.channelJid,
      name: cleanName && !/^\d{6,}$/.test(cleanName) ? cleanName : existing?.name || cleanName,
      lastPostText: (params.text || `[${params.mediaKind}]`).slice(0, 360),
      lastMediaKind: params.mediaKind || 'text',
      postCount: (existing?.postCount || 0) + 1,
      updatedAt: new Date(params.timestampMs || Date.now()).toISOString(),
    };
    this.state.channels[params.channelJid] = updated;
    this.recordRealtimeEvent({
      dedupeKey: `channel|${params.channelJid}|${params.msgId || Date.now()}`,
      sourceType: 'channel',
      chatJid: params.channelJid,
      sourceTitle: updated.name,
      senderName: updated.name,
      mediaKind: params.mediaKind || 'text',
      contentText: updated.lastPostText,
      aiSummary: '',
      eventAtMs: params.timestampMs || Date.now(),
    });
    this.schedulePersist();
    return updated;
  }

  public recordMediaVaultItem(item: Omit<MediaVaultRecord, 'id' | 'createdAt'>) {
    const rec: MediaVaultRecord = {
      id: `mv_${Date.now()}_${Math.floor(Math.random() * 10000)}`,
      ...item,
      summary: String(item.summary || '').slice(0, 260),
      captionOrTranscript: String(item.captionOrTranscript || '').slice(0, 500),
      createdAt: new Date().toISOString(),
    };
    this.state.mediaVault.unshift(rec);
    if (this.state.mediaVault.length > 150) {
      this.state.mediaVault.length = 150;
    }
    this.schedulePersist();
    return rec;
  }

  public getChannels(limit = 25): WhatsAppChannelRecord[] {
    return Object.values(this.state.channels)
      .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
      .slice(0, limit);
  }

  public getRealtimeFeed(limit = 30, sourceType?: RealtimeSourceType): RealtimeFeedEvent[] {
    const list = sourceType
      ? this.state.realtimeFeed.filter((e) => e.sourceType === sourceType)
      : this.state.realtimeFeed;
    return list.slice(0, limit);
  }

  public searchMediaVault(query = '', limit = 12): MediaVaultRecord[] {
    const q = query.trim().toLowerCase();
    const list = q
      ? this.state.mediaVault.filter(
          (m) =>
            m.senderName.toLowerCase().includes(q) ||
            m.mediaKind.toLowerCase().includes(q) ||
            m.summary.toLowerCase().includes(q) ||
            m.captionOrTranscript.toLowerCase().includes(q)
        )
      : this.state.mediaVault;
    return list.slice(0, limit);
  }

  public buildRealtimeSummaryForAi(query = '', limit = 20): string {
    const q = query.trim().toLowerCase();
    const matched = q
      ? this.state.realtimeFeed.filter(
          (e) =>
            e.sourceTitle.toLowerCase().includes(q) ||
            e.senderName.toLowerCase().includes(q) ||
            e.contentText.toLowerCase().includes(q) ||
            e.sourceType.toLowerCase().includes(q)
        )
      : [];
    const items = (matched.length > 0 ? matched : this.state.realtimeFeed).slice(0, limit);
    if (items.length === 0) return 'No realtime events yet.';
    return items
      .map(
        (e) =>
          `[${e.sourceType.toUpperCase()} · ${formatDhakaDateTime(e.eventAtMs)}] ${e.sourceTitle} (${e.senderName}, ${e.mediaKind}): ${e.contentText.slice(0, 120)}${e.aiSummary ? ` | AI: ${e.aiSummary.slice(0, 80)}` : ''}`
      )
      .join('\n');
  }

  public buildChannelsSummaryForAi(limit = 20): string {
    const list = this.getChannels(limit);
    if (list.length === 0) return 'No WhatsApp channels captured yet.';
    return list
      .map((c) => `${c.name} (${c.postCount} posts, last ${c.lastMediaKind}): ${c.lastPostText.slice(0, 140)}`)
      .join('\n');
  }

  // --- BD-Time Scheduled WhatsApp Messages ---
  public createScheduledMessage(params: {
    targetJid: string;
    targetName: string;
    messageText: string;
    scheduledAtMs: number;
    recurrence?: 'once' | 'daily';
  }): ScheduledWaMessage {
    const item: ScheduledWaMessage = {
      id: `sch_${Date.now().toString(36)}_${Math.floor(Math.random() * 100)}`,
      targetJid: params.targetJid,
      targetName: params.targetName || params.targetJid.split('@')[0],
      messageText: params.messageText.slice(0, 1500),
      scheduledAtMs: params.scheduledAtMs,
      recurrence: params.recurrence === 'daily' ? 'daily' : 'once',
      status: 'pending',
      createdAt: new Date().toISOString(),
    };
    this.state.scheduledMessages.unshift(item);
    if (this.state.scheduledMessages.length > 120) {
      this.state.scheduledMessages.length = 120;
    }
    this.persistNow();
    return item;
  }

  public listScheduledMessages(includeDone = false): ScheduledWaMessage[] {
    return this.state.scheduledMessages
      .filter((s) => includeDone || s.status === 'pending')
      .sort((a, b) => a.scheduledAtMs - b.scheduledAtMs);
  }

  public cancelScheduledMessage(idOrQuery: string): number {
    const q = idOrQuery.trim().toLowerCase().replace(/^#/, '');
    let count = 0;
    for (const s of this.state.scheduledMessages) {
      if (s.status !== 'pending') continue;
      if (
        !q ||
        q === 'all' ||
        s.id.toLowerCase().includes(q) ||
        s.targetName.toLowerCase().includes(q) ||
        s.targetJid.toLowerCase().includes(q)
      ) {
        s.status = 'cancelled';
        count += 1;
      }
    }
    if (count > 0) this.persistNow();
    return count;
  }

  public getDueScheduledMessages(nowMs = Date.now()): ScheduledWaMessage[] {
    return this.state.scheduledMessages.filter((s) => s.status === 'pending' && s.scheduledAtMs <= nowMs);
  }

  public markScheduledSent(id: string, ok: boolean, error?: string) {
    const found = this.state.scheduledMessages.find((s) => s.id === id);
    if (!found) return;
    found.lastSentAt = new Date().toISOString();
    if (ok) {
      if (found.recurrence === 'daily') {
        found.scheduledAtMs += 24 * 3_600_000;
        found.status = 'pending';
      } else {
        found.status = 'sent';
      }
    } else {
      found.status = 'failed';
      found.lastError = (error || 'send failed').slice(0, 180);
    }
    this.persistNow();
  }

  // --- Group Moderation Extensions ---
  public isAntiBadWordEnabled(groupJid: string): boolean {
    if (this.state.antiBadWordGroups[groupJid] === true) return true;
    if (this.state.antiBadWordGroups[groupJid] === false) return false;
    return this.state.antiBadWordAllGroups === true;
  }

  public setAntiBadWord(groupJid: string, enabled: boolean) {
    this.state.antiBadWordGroups[groupJid] = enabled;
    this.persistNow();
  }

  public isAntiBadWordAllEnabled(): boolean {
    return this.state.antiBadWordAllGroups === true;
  }

  public setAntiBadWordAll(enabled: boolean, knownGroupJids: string[] = []) {
    this.state.antiBadWordAllGroups = enabled;
    for (const jid of knownGroupJids) {
      if (jid) this.state.antiBadWordGroups[jid] = enabled;
    }
    if (!enabled) {
      for (const jid of Object.keys(this.state.antiBadWordGroups)) {
        this.state.antiBadWordGroups[jid] = false;
      }
    }
    this.persistNow();
  }

  public isAntiStickerEnabled(groupJid: string): boolean {
    if (this.state.antiStickerGroups[groupJid] === true) return true;
    if (this.state.antiStickerGroups[groupJid] === false) return false;
    return this.state.antiStickerAllGroups === true;
  }

  public setAntiSticker(groupJid: string, enabled: boolean) {
    this.state.antiStickerGroups[groupJid] = enabled;
    this.persistNow();
  }

  public isAntiStickerAllEnabled(): boolean {
    return this.state.antiStickerAllGroups === true;
  }

  public setAntiStickerAll(enabled: boolean, knownGroupJids: string[] = []) {
    this.state.antiStickerAllGroups = enabled;
    for (const jid of knownGroupJids) {
      if (jid) this.state.antiStickerGroups[jid] = enabled;
    }
    if (!enabled) {
      for (const jid of Object.keys(this.state.antiStickerGroups)) {
        this.state.antiStickerGroups[jid] = false;
      }
    }
    this.persistNow();
  }

  public incrementWarning(groupJid: string, memberKey: string): number {
    const grp = this.state.groupWarnings[groupJid] || {};
    const next = (grp[memberKey] || 0) + 1;
    grp[memberKey] = next;
    this.state.groupWarnings[groupJid] = grp;
    this.persistNow();
    return next;
  }

  public resetWarning(groupJid: string, memberKey: string) {
    const grp = this.state.groupWarnings[groupJid];
    if (grp) {
      delete grp[memberKey];
      this.persistNow();
    }
  }

  public setGroupFocus(groupJid: string, rule: GroupFocusRuleRecord | null) {
    if (!rule) {
      delete this.state.groupFocusRules[groupJid];
    } else {
      this.state.groupFocusRules[groupJid] = rule;
    }
    this.persistNow();
  }

  public getGroupFocus(groupJid: string): GroupFocusRuleRecord | null {
    return this.state.groupFocusRules[groupJid] || null;
  }

  public setGroupCustomRule(groupJid: string, ruleText: string) {
    if (!ruleText.trim()) delete this.state.groupCustomRules[groupJid];
    else this.state.groupCustomRules[groupJid] = ruleText.trim().slice(0, 600);
    this.persistNow();
  }

  public getGroupCustomRule(groupJid: string): string {
    return this.state.groupCustomRules[groupJid] || '';
  }

  public getStatusSnapshot() {
    return {
      channelsCount: Object.keys(this.state.channels).length,
      realtimeFeedCount: this.state.realtimeFeed.length,
      mediaVaultCount: this.state.mediaVault.length,
      pendingSchedulesCount: this.listScheduledMessages(false).length,
      antiBadWordAllGroups: this.state.antiBadWordAllGroups === true,
      antiStickerAllGroups: this.state.antiStickerAllGroups === true,
      antiBadWordGroupsCount: Object.values(this.state.antiBadWordGroups).filter(Boolean).length,
      antiStickerGroupsCount: Object.values(this.state.antiStickerGroups).filter(Boolean).length,
      groupFocusRulesCount: Object.keys(this.state.groupFocusRules).length,
      channels: this.getChannels(20),
      recentFeed: this.getRealtimeFeed(30),
      recentVault: this.searchMediaVault('', 20),
      schedules: this.listScheduledMessages(true).slice(0, 30),
    };
  }
}
