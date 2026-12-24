// ============================================================================
// WaNexus Deep Chat Box Scanner Engine
// - Scans every private DM, group chat, and self-chat box
// - Exact message counts, speaker breakdown, media stats, keyword & link mining
// - Two-person pairwise conversation filter (who talked what inside any group/DM)
// - Lightweight oldest-message anchor persistence for real Baileys fetchMessageHistory
// - Zero-token deterministic analytics + TXT/CSV/JSON exporters
// - Zero telemetry, zero hardcoded secrets
// ============================================================================

import fs from 'node:fs';
import path from 'node:path';
import type { ChatTurn } from './assistantEngine.ts';
import { formatDhakaDateTime } from './whatsappRealtimeHub.ts';

export type ChatBoxKind = 'private' | 'group' | 'self';
export type ScannedMediaKind =
  | 'text'
  | 'photo'
  | 'video'
  | 'voice'
  | 'sticker'
  | 'document'
  | 'link'
  | 'reaction';

export interface ScannedMessageAnchor {
  chatId: string;
  remoteJid: string;
  id: string;
  fromMe: boolean;
  participant?: string;
  timestampMs: number;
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

export interface ScannedDailyPoint {
  date: string;
  count: number;
}

export interface ScannedChatSummary {
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  kind: ChatBoxKind;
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

export interface ScannedPairwiseSummary {
  speakerA: string;
  speakerB: string;
  speakerACount: number;
  speakerBCount: number;
  totalMatched: number;
  backAndForthTurns: number;
}

export interface ScannedChatReport {
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  kind: ChatBoxKind;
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
  dailyActivity: ScannedDailyPoint[];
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
}

export interface GlobalScanSearchHit {
  chatId: string;
  chatName: string;
  kind: ChatBoxKind;
  speaker: string;
  role: ScannedMessageItem['role'];
  text: string;
  timestamp: string;
  dhakaTime: string;
  mediaKind: ScannedMediaKind;
}

const ANCHORS_FILE = path.resolve('./bot-chat-anchors.json');
const MAX_ANCHORS = 500;
const MAX_REPORT_MESSAGES = 2500;

const URL_RE = /(?:https?:\/\/|www\.)[^\s<>"')\]}]+/gi;
const PHONE_RE = /(?:\+?880|0)1[3-9]\d{8}\b|\+\d{9,15}\b/g;
const AMOUNT_RE =
  /(?:৳|BDT|tk\.?|taka|টাকা)\s*[0-9০-৯,]+(?:\.[0-9০-৯]+)?|[0-9০-৯,]+(?:\.[0-9০-৯]+)?\s*(?:৳|BDT|tk\.?|taka|টাকা|k\b|হাজার|লাখ)/gi;

const SCAN_STOPWORDS = new Set([
  'the', 'and', 'for', 'are', 'you', 'your', 'that', 'this', 'with', 'have', 'was', 'not', 'but',
  'what', 'when', 'how', 'why', 'can', 'will', 'from', 'they', 'been', 'just', 'like', 'know',
  'sir', 'bhai', 'bro', 'apu', 'vai', 'ami', 'tumi', 'apni', 'amar', 'tomar', 'apnar', 'kemon',
  'acho', 'achen', 'achi', 'valo', 'bhalo', 'nai', 'nei', 'korbo', 'koro', 'korte', 'bolen',
  'bolo', 'ache', 'ase', 'হ্যাঁ', 'না', 'কি', 'কী', 'তো', 'আর', 'এই', 'সেই', 'আমি', 'তুমি', 'আপনি',
  'আমার', 'তোমার', 'আপনার', 'করে', 'করো', 'বলেন', 'বলো', 'আছে', 'নাই', 'নেই', 'কেমন', 'আছো',
  'আছেন', 'ভালো', 'হয়', 'হয়ে', 'থেকে', 'জন্য', 'নিয়ে', 'দিয়ে', 'সাথে', 'কথা', 'ভাই', 'স্যার',
  'okay', 'yes', 'hmm', 'haa', 'achha', 'accha', 'thik', 'photo', 'video', 'voice', 'sticker',
]);

export function emptyMediaCounts(): Record<ScannedMediaKind, number> {
  return {
    text: 0,
    photo: 0,
    video: 0,
    voice: 0,
    sticker: 0,
    document: 0,
    link: 0,
    reaction: 0,
  };
}

export function detectChatBoxKind(chatId: string, contactJid: string): ChatBoxKind {
  if (chatId === '__self_chat__') return 'self';
  if (contactJid.endsWith('@g.us') || chatId.includes('_g_us') || /@g\.us$/i.test(chatId)) {
    return 'group';
  }
  return 'private';
}

export function detectMediaKindFromText(text: string): ScannedMediaKind {
  const lower = text.toLowerCase();
  if (/^\[(?:photo|image|ছবি)[^\]]*\]/i.test(lower) || /\b(?:sent a photo|shared a photo)\b/i.test(lower)) {
    return 'photo';
  }
  if (/^\[(?:video|gif|ভিডিও)[^\]]*\]/i.test(lower)) return 'video';
  if (/^\[(?:voice|audio|ptt|ভয়েস|ভয়েস)[^\]]*\]/i.test(lower)) return 'voice';
  if (/^\[(?:sticker|স্টিকার)[^\]]*\]/i.test(lower)) return 'sticker';
  if (/^\[(?:document|file|pdf|ডকুমেন্ট)[^\]]*\]/i.test(lower)) return 'document';
  if (/^\[(?:reaction|রিয়্যাক্ট|রিয়্যাক্ট)[^\]]*\]/i.test(lower)) return 'reaction';
  if (URL_RE.test(text)) {
    URL_RE.lastIndex = 0;
    return 'link';
  }
  URL_RE.lastIndex = 0;
  return 'text';
}

export function extractLinksFromText(text: string): string[] {
  if (!text) return [];
  const found = text.match(URL_RE) || [];
  const clean = new Set<string>();
  for (const raw of found) {
    const trimmed = raw.replace(/[.,;:!?]+$/, '');
    if (trimmed.length >= 6) clean.add(trimmed);
  }
  return Array.from(clean);
}

/**
 * Parses a raw archived turn into a cleanly attributed speaker + message record.
 */
export function parseRawTurnToScannedMessage(params: {
  turn: ChatTurn;
  contactName: string;
  kind: ChatBoxKind;
  source: ScannedMessageItem['source'];
  index: number;
}): ScannedMessageItem {
  const raw = String(params.turn.text || '').trim();
  const tsIso = params.turn.timestamp || new Date().toISOString();
  const parsedMs = Date.parse(tsIso);
  const timestampMs = Number.isFinite(parsedMs) ? parsedMs : 0;

  let role: ScannedMessageItem['role'] =
    params.turn.role === 'assistant'
      ? 'assistant'
      : params.kind === 'group'
        ? 'member'
        : 'other';
  let speaker =
    params.turn.role === 'assistant'
      ? 'AI Assistant'
      : params.contactName || (params.kind === 'group' ? 'Member' : 'Contact');
  let cleanText = raw;

  if (params.kind === 'self') {
    if (params.turn.role === 'user') {
      role = 'owner';
      speaker = 'Owner (Sir)';
    } else {
      role = 'assistant';
      speaker = 'AI Copilot';
    }
  } else {
    // Check explicit owner echo tag inserted by server.ts: "[Sir (নিজে)]: ..."
    const ownerMatch = raw.match(/^\[(?:Sir\s*\(নিজে\)|Owner|Sir)\]\s*:\s*([\s\S]*)$/i);
    if (ownerMatch) {
      role = 'owner';
      speaker = 'Owner (Sir)';
      cleanText = ownerMatch[1].trim() || raw;
    } else if (params.kind === 'group' && params.turn.role === 'user') {
      // Group sender tag: "[Sender Name]: message"
      const groupMatch = raw.match(/^\[([^\]]{1,60})\]\s*:\s*([\s\S]*)$/);
      if (groupMatch) {
        const tag = groupMatch[1].trim();
        if (!/^(?:photo|image|video|voice|audio|sticker|document|file|reaction|pdf|gif)$/i.test(tag)) {
          speaker = tag;
          cleanText = groupMatch[2].trim() || raw;
          role = 'member';
        }
      }
    } else if (params.turn.role === 'assistant') {
      // If plain assistant turn inside DM/group, check if tagged as AI or Owner
      if (/^\[(?:AI|Assistant|Bot)\]\s*:\s*/i.test(raw)) {
        cleanText = raw.replace(/^\[(?:AI|Assistant|Bot)\]\s*:\s*/i, '').trim() || raw;
        role = 'assistant';
        speaker = 'AI Assistant';
      } else {
        role = 'assistant';
        speaker = 'AI Assistant';
      }
    }
  }

  const links = extractLinksFromText(cleanText);
  const mediaKind = detectMediaKindFromText(cleanText);

  return {
    id: `m_${params.index}_${timestampMs}`,
    role,
    speaker: speaker.slice(0, 64),
    rawText: raw,
    text: cleanText,
    timestamp: tsIso,
    timestampMs,
    dhakaTime: timestampMs > 0 ? formatDhakaDateTime(timestampMs) : tsIso,
    mediaKind,
    hasLink: links.length > 0,
    links,
    source: params.source,
  };
}

export function normalizeSpeakerMatchKey(name: string): string {
  return String(name || '')
    .toLowerCase()
    .replace(/\s+/g, ' ')
    .trim();
}

export interface ChatTurnWithSource {
  role: 'user' | 'assistant';
  text: string;
  timestamp: string;
  source: ScannedMessageItem['source'];
}

export function mergeAndDedupeTurnsWithSource(items: ChatTurnWithSource[]): ChatTurnWithSource[] {
  const seen = new Set<string>();
  const valid = items.filter((item) => item && typeof item.text === 'string' && item.text.trim().length > 0);
  valid.sort((a, b) => (Date.parse(a.timestamp) || 0) - (Date.parse(b.timestamp) || 0));

  const out: ChatTurnWithSource[] = [];
  for (const item of valid) {
    const cleanText = item.text.trim();
    const minBucket = (item.timestamp || '').slice(0, 16);
    const key = `${item.role}|${cleanText}|${minBucket}`;
    if (seen.has(key)) continue;
    seen.add(key);
    out.push({
      role: item.role === 'assistant' ? 'assistant' : 'user',
      text: cleanText,
      timestamp: item.timestamp || new Date().toISOString(),
      source: item.source,
    });
  }
  return out;
}

export interface BuildReportParams {
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  lastSummary: string;
  detectedDistrict: string;
  canPullDeeper: boolean;
  turns: ChatTurnWithSource[];
  filters?: {
    q?: string;
    speakerA?: string;
    speakerB?: string;
    mediaKind?: ScannedMediaKind | 'all';
    fromDate?: string;
    toDate?: string;
    limit?: number;
  };
}

export function buildScannedChatReport(params: BuildReportParams): ScannedChatReport {
  const kind = detectChatBoxKind(params.chatId, params.contactJid);
  const merged = mergeAndDedupeTurnsWithSource(params.turns);
  const sourcesSet = new Set<string>();
  const allParsed: ScannedMessageItem[] = merged.map((turn, idx) => {
    sourcesSet.add(turn.source);
    return parseRawTurnToScannedMessage({
      turn,
      contactName: params.name,
      kind,
      source: turn.source,
      index: idx,
    });
  });

  // Compute global chat stats across ALL messages (before view filters)
  const speakerMap = new Map<
    string,
    {
      name: string;
      role: ScannedMessageItem['role'];
      count: number;
      wordCount: number;
      firstSeen: string;
      lastSeen: string;
    }
  >();
  const mediaCounts = emptyMediaCounts();
  const dailyMap = new Map<string, number>();
  const hourMap = new Map<number, number>();
  const linksSet = new Set<string>();
  const phonesSet = new Set<string>();
  const amountsSet = new Set<string>();
  const wordFreq = new Map<string, number>();

  let ownerMessages = 0;
  let otherMessages = 0;
  let assistantMessages = 0;

  for (const m of allParsed) {
    if (m.role === 'owner') ownerMessages += 1;
    else if (m.role === 'assistant') assistantMessages += 1;
    else otherMessages += 1;

    mediaCounts[m.mediaKind] = (mediaCounts[m.mediaKind] || 0) + 1;

    const existingSp = speakerMap.get(m.speaker);
    const words = m.text.split(/\s+/).filter(Boolean);
    if (!existingSp) {
      speakerMap.set(m.speaker, {
        name: m.speaker,
        role: m.role,
        count: 1,
        wordCount: words.length,
        firstSeen: m.timestamp,
        lastSeen: m.timestamp,
      });
    } else {
      existingSp.count += 1;
      existingSp.wordCount += words.length;
      if (m.timestampMs > (Date.parse(existingSp.lastSeen) || 0)) existingSp.lastSeen = m.timestamp;
    }

    if (m.timestampMs > 0) {
      const dhakaDate = new Date(m.timestampMs + 6 * 3600_000);
      const dayKey = dhakaDate.toISOString().slice(0, 10);
      dailyMap.set(dayKey, (dailyMap.get(dayKey) || 0) + 1);
      const hr = dhakaDate.getUTCHours();
      hourMap.set(hr, (hourMap.get(hr) || 0) + 1);
    }

    for (const l of m.links) {
      if (linksSet.size < 100) linksSet.add(l);
    }
    const phones = m.text.match(PHONE_RE) || [];
    for (const p of phones) {
      if (phonesSet.size < 50) phonesSet.add(p.trim());
    }
    const amounts = m.text.match(AMOUNT_RE) || [];
    for (const a of amounts) {
      if (amountsSet.size < 50) amountsSet.add(a.trim());
    }

    for (const wRaw of words) {
      const clean = wRaw
        .toLowerCase()
        .replace(/^[^a-z0-9\u0980-\u09FF]+|[^a-z0-9\u0980-\u09FF]+$/g, '');
      if (clean.length < 3 || /^\d+$/.test(clean) || SCAN_STOPWORDS.has(clean)) continue;
      if (clean.startsWith('http') || clean.startsWith('www.')) continue;
      wordFreq.set(clean, (wordFreq.get(clean) || 0) + 1);
    }
  }

  const totalRaw = allParsed.length;
  const bySpeaker: ScannedSpeakerStat[] = Array.from(speakerMap.values())
    .sort((a, b) => b.count - a.count)
    .map((s) => ({
      ...s,
      percentage: totalRaw > 0 ? Math.round((s.count / totalRaw) * 1000) / 10 : 0,
    }));

  let peakHourDhaka: string | null = null;
  let peakHourMax = 0;
  for (const [hr, cnt] of hourMap.entries()) {
    if (cnt > peakHourMax) {
      peakHourMax = cnt;
      const suffix = hr >= 12 ? 'PM' : 'AM';
      const h12 = hr % 12 === 0 ? 12 : hr % 12;
      peakHourDhaka = `${h12}:00 ${suffix} (${cnt} msgs)`;
    }
  }

  const dailyActivity: ScannedDailyPoint[] = Array.from(dailyMap.entries())
    .sort((a, b) => a[0].localeCompare(b[0]))
    .slice(-14)
    .map(([date, count]) => ({ date, count }));

  const topKeywords = Array.from(wordFreq.entries())
    .sort((a, b) => b[1] - a[1])
    .slice(0, 18)
    .map(([word, count]) => ({ word, count }));

  // Apply interactive view filters (search, mediaKind, date range, two-person pairwise)
  const f = params.filters || {};
  const qLower = (f.q || '').trim().toLowerCase();
  const spAKey = normalizeSpeakerMatchKey(f.speakerA || '');
  const spBKey = normalizeSpeakerMatchKey(f.speakerB || '');
  const fromMs = f.fromDate ? Date.parse(`${f.fromDate}T00:00:00+06:00`) : NaN;
  const toMs = f.toDate ? Date.parse(`${f.toDate}T23:59:59+06:00`) : NaN;
  const mediaFilter = f.mediaKind && f.mediaKind !== 'all' ? f.mediaKind : null;

  let filtered = allParsed;
  let pairwise: ScannedPairwiseSummary | null = null;

  if (spAKey || spBKey) {
    const matchedPair: ScannedMessageItem[] = [];
    let aCount = 0;
    let bCount = 0;
    let backAndForth = 0;
    let lastRoleSide: 'a' | 'b' | null = null;
    for (const m of filtered) {
      const spKey = normalizeSpeakerMatchKey(m.speaker);
      const isA = Boolean(spAKey) && (spKey === spAKey || spKey.includes(spAKey));
      const isB = Boolean(spBKey) && (spKey === spBKey || spKey.includes(spBKey));
      if (!isA && !isB) continue;
      matchedPair.push(m);
      if (isA) {
        aCount += 1;
        if (lastRoleSide === 'b') backAndForth += 1;
        lastRoleSide = 'a';
      } else if (isB) {
        bCount += 1;
        if (lastRoleSide === 'a') backAndForth += 1;
        lastRoleSide = 'b';
      }
    }
    filtered = matchedPair;
    pairwise = {
      speakerA: f.speakerA || '',
      speakerB: f.speakerB || '',
      speakerACount: aCount,
      speakerBCount: bCount,
      totalMatched: matchedPair.length,
      backAndForthTurns: backAndForth,
    };
  }

  if (mediaFilter) {
    filtered = filtered.filter((m) => m.mediaKind === mediaFilter);
  }
  if (Number.isFinite(fromMs)) {
    filtered = filtered.filter((m) => m.timestampMs >= fromMs);
  }
  if (Number.isFinite(toMs)) {
    filtered = filtered.filter((m) => m.timestampMs <= toMs);
  }
  if (qLower) {
    filtered = filtered.filter(
      (m) =>
        m.text.toLowerCase().includes(qLower) ||
        m.speaker.toLowerCase().includes(qLower) ||
        m.mediaKind.toLowerCase().includes(qLower)
    );
  }

  const limit = Math.min(MAX_REPORT_MESSAGES, Math.max(50, f.limit || 1500));
  const truncated = filtered.length > limit;
  const visibleMessages = truncated ? filtered.slice(-limit) : filtered;

  return {
    chatId: params.chatId,
    contactJid: params.contactJid,
    name: params.name,
    phone: params.phone,
    kind,
    totalMessagesRaw: totalRaw,
    totalMessagesFiltered: filtered.length,
    ownerMessages,
    otherMessages,
    assistantMessages,
    mediaCounts,
    firstMessageAt: allParsed[0]?.timestamp || null,
    lastMessageAt: allParsed[allParsed.length - 1]?.timestamp || null,
    activeDaysCount: dailyMap.size,
    peakHourDhaka,
    bySpeaker,
    allSpeakers: bySpeaker.map((s) => s.name),
    dailyActivity,
    extractedLinks: Array.from(linksSet),
    extractedPhones: Array.from(phonesSet),
    extractedAmounts: Array.from(amountsSet),
    topKeywords,
    sourcesUsed: Array.from(sourcesSet),
    canPullDeeper: params.canPullDeeper,
    lastSummary: params.lastSummary || '',
    detectedDistrict: params.detectedDistrict || 'Standard',
    pairwise,
    messages: visibleMessages,
    truncated,
  };
}

export function buildChatSummaryRow(params: {
  chatId: string;
  contactJid: string;
  name: string;
  phone: string;
  lastSummary: string;
  detectedDistrict: string;
  canPullDeeper: boolean;
  turns: ChatTurnWithSource[];
}): ScannedChatSummary {
  const kind = detectChatBoxKind(params.chatId, params.contactJid);
  const merged = mergeAndDedupeTurnsWithSource(params.turns);
  const mediaCounts = emptyMediaCounts();
  const speakerCounts = new Map<string, number>();
  let ownerMessages = 0;
  let otherMessages = 0;
  let assistantMessages = 0;
  let lastMsg: ScannedMessageItem | null = null;
  let firstTs: string | null = null;
  let lastTs: string | null = null;

  for (let i = 0; i < merged.length; i += 1) {
    const parsed = parseRawTurnToScannedMessage({
      turn: merged[i],
      contactName: params.name,
      kind,
      source: merged[i].source,
      index: i,
    });
    if (i === 0) firstTs = parsed.timestamp;
    lastTs = parsed.timestamp;
    lastMsg = parsed;

    if (parsed.role === 'owner') ownerMessages += 1;
    else if (parsed.role === 'assistant') assistantMessages += 1;
    else otherMessages += 1;
    mediaCounts[parsed.mediaKind] = (mediaCounts[parsed.mediaKind] || 0) + 1;
    speakerCounts.set(parsed.speaker, (speakerCounts.get(parsed.speaker) || 0) + 1);
  }

  const topSpeakers = Array.from(speakerCounts.entries())
    .sort((a, b) => b[1] - a[1])
    .slice(0, 4)
    .map(([name, count]) => ({ name, count }));

  return {
    chatId: params.chatId,
    contactJid: params.contactJid,
    name: params.name,
    phone: params.phone,
    kind,
    totalMessages: merged.length,
    ownerMessages,
    otherMessages,
    assistantMessages,
    uniqueSpeakersCount: speakerCounts.size,
    topSpeakers,
    mediaCounts,
    lastMessagePreview: lastMsg ? lastMsg.text.slice(0, 110) : '',
    lastMessageSpeaker: lastMsg ? lastMsg.speaker : '',
    firstMessageAt: firstTs,
    lastMessageAt: lastTs,
    canPullDeeper: params.canPullDeeper,
    hasArchive: merged.length > 0,
    lastSummary: params.lastSummary || '',
    detectedDistrict: params.detectedDistrict || 'Standard',
  };
}

export function formatReportAsTxt(report: ScannedChatReport): string {
  const lines: string[] = [
    `=== WaNexus Chat Box Scan Export ===`,
    `Chat: ${report.name} (${report.kind.toUpperCase()})`,
    `JID/Phone: ${report.phone || report.contactJid}`,
    `Total Messages in Chat: ${report.totalMessagesRaw}`,
    `Exported Messages: ${report.messages.length}`,
  ];
  if (report.pairwise) {
    lines.push(
      `Pairwise Filter: ${report.pairwise.speakerA || 'Any'} ↔ ${report.pairwise.speakerB || 'Any'} (${report.pairwise.totalMatched} turns, ${report.pairwise.backAndForthTurns} back-and-forth)`
    );
  }
  lines.push(
    `Speakers: ${report.bySpeaker.map((s) => `${s.name} (${s.count})`).join(', ') || 'None'}`,
    `Exported At: ${formatDhakaDateTime(Date.now())} (Asia/Dhaka)`,
    `--------------------------------------------------`,
    ''
  );
  for (const m of report.messages) {
    lines.push(`[${m.dhakaTime}] ${m.speaker}: ${m.text}`);
  }
  return lines.join('\n');
}

function csvCell(val: string): string {
  const s = String(val ?? '').replace(/\r?\n/g, ' ');
  if (/[",]/.test(s)) return `"${s.replace(/"/g, '""')}"`;
  return s;
}

export function formatReportAsCsv(report: ScannedChatReport): string {
  const header = ['timestamp_dhaka', 'iso_timestamp', 'chat_name', 'chat_kind', 'speaker', 'role', 'media_kind', 'message'];
  const rows = [header.join(',')];
  for (const m of report.messages) {
    rows.push(
      [
        csvCell(m.dhakaTime),
        csvCell(m.timestamp),
        csvCell(report.name),
        csvCell(report.kind),
        csvCell(m.speaker),
        csvCell(m.role),
        csvCell(m.mediaKind),
        csvCell(m.text),
      ].join(',')
    );
  }
  return rows.join('\n');
}

export class ChatScannerAnchorStore {
  private anchors: Record<string, ScannedMessageAnchor> = {};
  private saveTimer: ReturnType<typeof setTimeout> | null = null;
  private lastPullAttemptAt = new Map<string, number>();

  constructor() {
    this.load();
  }

  private load() {
    try {
      if (fs.existsSync(ANCHORS_FILE)) {
        const parsed = JSON.parse(fs.readFileSync(ANCHORS_FILE, 'utf8')) as Record<string, ScannedMessageAnchor>;
        if (parsed && typeof parsed === 'object') {
          this.anchors = parsed;
        }
      }
    } catch {
      this.anchors = {};
    }
  }

  private scheduleSave() {
    if (this.saveTimer) return;
    this.saveTimer = setTimeout(() => {
      this.saveTimer = null;
      this.persistNow();
    }, 1500);
    this.saveTimer.unref?.();
  }

  public persistNow() {
    try {
      const entries = Object.entries(this.anchors);
      if (entries.length > MAX_ANCHORS) {
        entries.sort((a, b) => b[1].timestampMs - a[1].timestampMs);
        this.anchors = Object.fromEntries(entries.slice(0, MAX_ANCHORS));
      }
      const tmp = `${ANCHORS_FILE}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(this.anchors), 'utf8');
      fs.renameSync(tmp, ANCHORS_FILE);
    } catch {
      // ignore read-only fs errors
    }
  }

  public recordOldestAnchor(params: {
    chatId: string;
    remoteJid: string;
    id?: string | null;
    fromMe?: boolean | null;
    participant?: string | null;
    timestampMs: number;
  }) {
    if (!params.chatId || !params.remoteJid || !params.id) return;
    const ts = Number(params.timestampMs || 0);
    if (!Number.isFinite(ts) || ts <= 0) return;

    const existing = this.anchors[params.chatId];
    if (!existing || ts < existing.timestampMs) {
      this.anchors[params.chatId] = {
        chatId: params.chatId,
        remoteJid: params.remoteJid,
        id: params.id,
        fromMe: Boolean(params.fromMe),
        participant: params.participant || undefined,
        timestampMs: ts,
      };
      this.scheduleSave();
    }
  }

  public getAnchor(chatId: string): ScannedMessageAnchor | null {
    return this.anchors[chatId] || null;
  }

  public getCount(): number {
    return Object.keys(this.anchors).length;
  }

  public checkAndMarkPullCooldown(chatId: string, cooldownMs = 10_000): { allowed: boolean; waitSec: number } {
    const now = Date.now();
    const last = this.lastPullAttemptAt.get(chatId) || 0;
    const diff = now - last;
    if (diff < cooldownMs) {
      return { allowed: false, waitSec: Math.ceil((cooldownMs - diff) / 1000) };
    }
    this.lastPullAttemptAt.set(chatId, now);
    return { allowed: true, waitSec: 0 };
  }
}
