import type {
  AssistantConfigFields,
  AssistantTone,
  ChatMemoryRecord,
  ContactPolicyEntry,
  ContactPolicyMode,
  GroupAiMode,
  InboxNoteRecord,
} from './assistantEngine.ts';
import type { MediaInsight } from './mediaReader.ts';
import type { WebOutreachController } from './webResearchOutreach.ts';
import {
  banglaDigitsToAscii,
  formatDhakaDateTime,
  parseBanglaDurationMs,
  parseDhakaScheduleTimestamp,
  type WhatsappRealtimeHub,
} from './whatsappRealtimeHub.ts';
import type { AdaptiveAlgorithmEngine } from './adaptiveAlgorithmEngine.ts';
import type { CognitiveMemoryEngine } from './cognitiveMemoryEngine.ts';
import type {
  ChatMissionArchetype,
  ChatMissionScope,
  ChatMissionStatus,
} from './chatMissionEngine.ts';

// ============================================================================
// WaNexus AI-First WhatsApp-Only Self-Chat Copilot (Render / Node.js)
// - Natural Bangla/Banglish Q&A via AI Engine (no static help-menu trap!)
// - Full natural-language control (timers/delay, reactions, toggles, tone,
//   group moderation, schedules, contact policies, safe-mode, quiet hours)
// - Clean WhatsApp-Only scope (no web search / lead vault / SMTP clutter)
// - Confirmation guard for high-stakes or ambiguous actions
// ============================================================================

export interface SelfChatTurnItem {
  id: string;
  role: 'owner' | 'assistant';
  text: string;
  mediaKind?: string;
  actionSummary?: string;
  timestamp: string;
}

export type GroupModActionType =
  | 'kick'
  | 'add'
  | 'promote'
  | 'demote'
  | 'warn'
  | 'resetwarn'
  | 'mute_lock'
  | 'unmute_unlock'
  | 'antilink_on'
  | 'antilink_off'
  | 'antisticker_on'
  | 'antisticker_off'
  | 'antibad_on'
  | 'antibad_off'
  | 'groupai_on'
  | 'groupai_off'
  | 'tagall'
  | 'hidetag'
  | 'group_rule'
  | 'group_summary';

export interface SelfChatPendingDraft {
  kind: 'dm_knock' | 'group_mention' | 'ready_draft' | 'dm_excluding' | 'confirm_action';
  targets: Array<{ jid: string; phone: string; name: string }>;
  excludePhones?: string[];
  groupJid?: string;
  groupName?: string;
  draftChannel?: 'email' | 'whatsapp';
  draftSubject?: string;
  draftBody?: string;
  confirmAction?: {
    actionType:
      | 'send_dm'
      | 'send_group'
      | 'group_mod'
      | 'schedule_wa'
      | 'cancel_schedule'
      | 'client_bot'
      | 'start_chat_mission'
      | 'resume_and_reply';
    payload: Record<string, unknown>;
    description: string;
  };
  expiresAt: number;
}

export interface SelfChatDirectoryContact {
  jid: string;
  phone: string;
  name: string;
  lid?: string;
  saved?: boolean;
}

export interface SelfChatKnownGroup {
  jid: string;
  name: string;
  members?: Array<{ jid: string; phone: string; name: string }>;
}

export interface SelfChatRecentLog {
  timestamp: string;
  category: string;
  actor: string;
  summary: string;
  outcome: string;
}

export interface ExtendedSelfChatConfig extends AssistantConfigFields {
  replyDelayMs?: number;
  dmReactionEnabled?: boolean;
  dmCooldownAuto?: boolean;
  groupCooldownAuto?: boolean;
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
  dailyBriefingEnabled?: boolean;
  microBurstReplyEnabled?: boolean;
  microBurstSpreadSec?: number;
  microBurstRandomizeDelays?: boolean;
}

export interface SelfChatCopilotContext {
  incomingText: string;
  mediaInsight?: MediaInsight | null;
  botConfig: ExtendedSelfChatConfig;
  botStatus: string;
  connectedPhone: string;
  dailyStats: { count: number; limit: number };
  memoryRssMb: number;
  directoryContacts: SelfChatDirectoryContact[];
  knownGroups: SelfChatKnownGroup[];
  recentLogs: SelfChatRecentLog[];
  recentMemories: ChatMemoryRecord[];
  unreadNotes: InboxNoteRecord[];
  activeTakeovers: Array<{ jid: string; phone: string; remainingMs: number }>;
  selfChatHistory: SelfChatTurnItem[];
  pendingDraft: SelfChatPendingDraft | null;
  outreach?: WebOutreachController;
  realtimeHub?: WhatsappRealtimeHub;
  adaptiveEngine?: AdaptiveAlgorithmEngine;
  cognitiveEngine?: CognitiveMemoryEngine;
  runReflectionSweepNow?: () => { scannedChats: number; episodesAdded: number; factsUpdated: number };
  getDailyBriefing?: () => string;
  // Action callbacks wired by server.ts
  dispatchDirectDm: (params: {
    targets: Array<{ jid: string; phone: string; name: string }>;
    messageText: string;
    originalInstruction: string;
    autoContextCraft?: boolean;
    strictLiteral?: boolean;
  }) => Promise<{ deliveredCount: number; draftCount: number; targetLabels: string[] }>;
  dispatchGroupMention: (params: {
    groupJid: string;
    groupName: string;
    members: Array<{ jid: string; phone: string; name: string }>;
    messageText: string;
    originalInstruction: string;
  }) => Promise<{ deliveredLive: boolean; groupName: string; mentionedCount: number }>;
  kickGroupMember: (params: {
    groupJid: string;
    groupName: string;
    targetPhoneOrName: string;
  }) => Promise<{ ok: boolean; kickedLabel?: string; reason: string }>;
  groupModerationAction?: (params: {
    action: GroupModActionType;
    groupJid: string;
    groupName: string;
    targetPhoneOrName?: string;
    extraText?: string;
  }) => Promise<{ ok: boolean; message: string }>;
  upsertContactPolicies: (
    entries: Array<{ jid: string; phone: string; name: string; mode: ContactPolicyMode; note?: string }>
  ) => Promise<ContactPolicyEntry[]>;
  updateSystemSettings: (patch: Partial<ExtendedSelfChatConfig>) => Promise<void>;
  clearTakeovers: (targetJid?: string) => number;
  resumeAndReplyChat?: (params: {
    targetPhoneOrName?: string;
    instruction?: string;
    replyToLastSms?: boolean;
    dryRun?: boolean;
    bypassApproval?: boolean;
  }) => Promise<{
    ok: boolean;
    resumedCount: number;
    targetLabel: string;
    targetJid?: string;
    lastIncomingSms?: string;
    replyPreview?: string;
    sentCount?: number;
    message: string;
  }>;
  runSelfHealNow?: () => Promise<{ rssBeforeMb: number; rssAfterMb: number; actionsTaken: string[]; botStatus: string }>;
  getHarnessDigest?: () => string;
  getHarnessSafeMode?: () => boolean;
  setHarnessSafeMode?: (enabled: boolean) => boolean;
  setHarnessQuietHours?: (enabled: boolean) => void;
  getGroupSummary?: (groupJid: string) => string;
  getSystemDiagnostics?: () => {
    selfPing: { enabled: boolean; targetUrl: string; lastPingAt: string | null; lastPingOk: boolean | null };
    watchdog: { enabled: boolean; cycleCount: number; totalHealsApplied: number; processErrorsIntercepted: number } | null;
    mobileWorkers: Array<{ deviceLabel: string; deviceMemoryGb: number | null; networkType: string; jobsCompleted: number }>;
    firestore: { configuredProjectId: string; serviceAccountProjectId: string | null; projectMatch: boolean | null; mode: string };
    schedulesCount: number;
  };
  runAutonomousMission?: (
    goal: string,
    options?: { dryRun?: boolean }
  ) => Promise<{
    finalReport: string;
    tokensUsed: number;
    providerUsed: string;
    stepsCount: number;
  }>;
  getPendingApprovals?: () => Array<{
    id: string;
    contactName: string;
    draftText: string;
    reason: string;
    status: string;
  }>;
  resolveApproval?: (
    id: string,
    approve: boolean
  ) => Promise<{ ok: boolean; message: string }>;
  sendApprovalCard?: (params: {
    approvalId?: string;
    targetLabel: string;
    draftText: string;
    reason: string;
    actionPayload?: { toolName: string; args: Record<string, unknown> };
  }) => Promise<{ ok: boolean; approvalId?: string; message: string }>;
  clientBotsSummary?: Array<{
    botId: string;
    clientName: string;
    phoneNumber: string;
    status: string;
    active: boolean;
    ownerLocked: boolean;
    deviceMemoryOnly: boolean;
  }>;
  manageClientBot?: (params: {
    action: 'add_pair' | 'list' | 'remove' | 'suspend' | 'resume';
    phone?: string;
    name?: string;
  }) => Promise<{ ok: boolean; message: string }>;
  searchPhoneRealtime?: (params: {
    query: string;
    phoneOrName?: string;
  }) => Promise<{ ok: boolean; summaryText: string }>;
  scanDirectoryNow?: () => Promise<{
    contactsCount: number;
    groupsCount: number;
    lidMappingsCount: number;
  }>;
  saveAndStartContact?: (params: {
    phoneOrQuery: string;
    name?: string;
    startLongChat?: boolean;
    initialMessage?: string;
    note?: string;
  }) => Promise<{
    ok: boolean;
    name: string;
    phone: string;
    jid: string;
    lid?: string;
    verifiedOnWa: boolean;
    sentInitial: boolean;
    startedLongChat: boolean;
    message: string;
  }>;
  chatMissionsSummary?: Array<{
    id: string;
    scope: ChatMissionScope;
    archetype: ChatMissionArchetype;
    targetName: string;
    targetPhone: string;
    status: ChatMissionStatus;
    goal: string;
    targetRepliesCount: number;
    botTurnsCount: number;
    warmLeadsCount: number;
  }>;
  startChatMission?: (params: {
    targetPhoneOrNameOrGroup: string;
    goal: string;
    scope?: 'auto' | 'dm' | 'group_funnel';
    channelUrl?: string;
    archetype?: ChatMissionArchetype;
    autoDmWarmResponders?: boolean;
  }) => Promise<{
    ok: boolean;
    missionId?: string;
    message: string;
    knockPreview?: string;
    scannedTurns?: number;
  }>;
  manageChatMissions?: (params: {
    action: 'list' | 'pause' | 'resume' | 'complete' | 'delete';
    missionIdOrTarget?: string;
  }) => Promise<{ ok: boolean; message: string }>;
  aiInvoke?: (params: {
    systemInstruction: string;
    promptContent: string;
  }) => Promise<{
    rawText: string;
    providerUsed: string;
    tokensUsed: number;
    errorReason?: string;
  }>;
}

export interface SelfChatCopilotResult {
  replyText: string;
  actionSummary: string;
  tokensUsed: number;
  nextPendingDraft: SelfChatPendingDraft | null;
}

export function redactSecretsInText(input: string): string {
  let masked = input;
  masked = masked.replace(
    /(পাসওয়ার্ড|পাসওয়ার্ড|অ্যাপ\s*পাসওয়ার্ড|app\s*password|password|pass|secret|key)\s*[:=\-]?\s*(?:["'“]?([a-zA-Z0-9!@#$%^&*_.\-]{4,}(?:\s+[a-zA-Z0-9]{4}){0,3})["'”]?)/giu,
    (_m, label: string) => `${label}: [REDACTED]`
  );
  masked = masked.replace(/\b[a-z]{4}\s+[a-z]{4}\s+[a-z]{4}\s+[a-z]{4}\b/g, '[REDACTED_APP_PASSWORD]');
  return masked;
}

function normalizePhoneForWa(raw: string | undefined | null): string {
  const digits = String(raw || '').replace(/\D/g, '');
  if (!digits) return '';
  if (digits.startsWith('01') && digits.length === 11) return `88${digits}`;
  if (digits.startsWith('1') && digits.length === 10) return `880${digits}`;
  return digits;
}

function isGenericLabel(name: string | undefined | null): boolean {
  if (!name) return true;
  const trimmed = name.trim();
  return !trimmed || /^\+?\d{5,}$/.test(trimmed) || /^Member(?:\s|\(|•)/i.test(trimmed);
}

function extractTargetsFromText(
  text: string,
  directoryContacts: SelfChatDirectoryContact[],
  knownGroups: SelfChatKnownGroup[] = []
): Array<{ jid: string; phone: string; name: string; lid?: string }> {
  const seen = new Set<string>();
  const targets: Array<{ jid: string; phone: string; name: string; lid?: string }> = [];
  const ascii = banglaDigitsToAscii(text);
  const lower = text.toLowerCase();

  const findDirectoryMatch = (pnDigits: string, rawToken = ''): SelfChatDirectoryContact | undefined => {
    const pnKey = pnDigits.slice(-10);
    const tokLower = rawToken.toLowerCase();
    return directoryContacts.find((c) => {
      const cPhone = normalizePhoneForWa(c.phone || c.jid);
      const cLid = (c.lid || '').toLowerCase();
      const cLidDigits = cLid.split('@')[0].split(':')[0];
      return (
        (pnKey.length >= 7 && cPhone.slice(-10) === pnKey) ||
        (tokLower && (c.jid.toLowerCase() === tokLower || cLid === tokLower || (cLidDigits && cLidDigits === pnDigits)))
      );
    });
  };

  // Match explicit @lid / @s.whatsapp.net JIDs
  const jidRegex = /\b\d{6,20}@(?:lid|s\.whatsapp\.net)\b/gi;
  for (const m of ascii.matchAll(jidRegex)) {
    const rawJid = m[0].toLowerCase();
    const digits = rawJid.split('@')[0];
    const existing = findDirectoryMatch(digits, rawJid);
    const pn = existing ? normalizePhoneForWa(existing.phone || existing.jid) : rawJid.endsWith('@s.whatsapp.net') ? normalizePhoneForWa(digits) : '';
    const key = pn ? pn.slice(-10) : rawJid;
    if (seen.has(key)) continue;
    seen.add(key);
    targets.push({
      jid: existing?.jid || rawJid,
      phone: pn,
      lid: existing?.lid || (rawJid.endsWith('@lid') ? rawJid : undefined),
      name: existing?.name && !isGenericLabel(existing.name) ? existing.name : pn ? `+${pn}` : rawJid,
    });
  }

  const phoneRegex = /(?:\+?88)?01[3-9]\d{8}|\b8801[3-9]\d{8}\b|\b\d{10,16}\b/g;
  for (const match of ascii.matchAll(phoneRegex)) {
    const rawDigits = match[0].replace(/\D/g, '');
    const pn = normalizePhoneForWa(rawDigits);
    if (pn.length < 7) continue;
    const existing = findDirectoryMatch(rawDigits) || findDirectoryMatch(pn);
    const resolvedPn = existing ? normalizePhoneForWa(existing.phone || existing.jid) || pn : pn;
    const key = resolvedPn.slice(-10);
    if (seen.has(key)) continue;
    seen.add(key);
    targets.push({
      jid: existing?.jid || `${resolvedPn}@s.whatsapp.net`,
      phone: resolvedPn,
      lid: existing?.lid,
      name: existing?.name && !isGenericLabel(existing.name) ? existing.name : `+${resolvedPn}`,
    });
  }

  const sortedContacts = [...directoryContacts]
    .filter((c) => c.name && !isGenericLabel(c.name) && c.name.trim().length >= 2)
    .sort((a, b) => b.name.length - a.name.length);
  for (const contact of sortedContacts) {
    const cName = contact.name.trim().toLowerCase();
    if (lower.includes(cName)) {
      const pn = normalizePhoneForWa(contact.phone || contact.jid);
      const key = pn ? pn.slice(-10) : contact.jid.toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      targets.push({
        jid: contact.jid || `${pn}@s.whatsapp.net`,
        phone: pn,
        lid: contact.lid,
        name: contact.name,
      });
    }
  }

  // Fallback: check known group members if directory missed someone
  if (targets.length === 0 && knownGroups.length > 0) {
    for (const grp of knownGroups) {
      for (const m of grp.members || []) {
        const mName = (m.name || '').trim().toLowerCase();
        const mPhone = normalizePhoneForWa(m.phone || m.jid);
        if ((mName.length >= 2 && lower.includes(mName)) || (mPhone.length >= 8 && ascii.includes(mPhone.slice(-8)))) {
          const key = mPhone ? mPhone.slice(-10) : m.jid.toLowerCase();
          if (seen.has(key)) continue;
          seen.add(key);
          targets.push({
            jid: m.jid || `${mPhone}@s.whatsapp.net`,
            phone: mPhone,
            name: m.name && !isGenericLabel(m.name) ? m.name : `+${mPhone}`,
          });
        }
      }
    }
  }

  return targets.slice(0, 15);
}

function normalizeBanglaFuzzy(input: string): string {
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

function isAllGroupsTarget(text: string): boolean {
  const norm = normalizeBanglaFuzzy(text);
  return (
    norm === 'all' ||
    norm === 'all groups' ||
    /(?:সব\s*(?:গুলো)?\s*(?:গ্রুপ|গুরুপ|গুরূপ)|সকল\s*(?:গ্রুপ|গুরুপ|গুরূপ)|অল\s*(?:গ্রুপ|গুরুপ|গুরূপ)|প্রতিটি\s*(?:গ্রুপ|গুরুপ)|every\s*group|all\s*groups?)/iu.test(
      norm
    )
  );
}

function findMatchedGroup(text: string, knownGroups: SelfChatKnownGroup[]): SelfChatKnownGroup | undefined {
  const lower = (text || '').trim().toLowerCase();
  if (!lower) return undefined;
  const byJid = knownGroups.find((g) => g.jid && lower.includes(g.jid.toLowerCase()));
  if (byJid) return byJid;

  const sorted = [...knownGroups].sort((a, b) => (b.name?.length || 0) - (a.name?.length || 0));
  const exactSubstring =
    sorted.find((g) => g.name && g.name.trim().length >= 2 && lower.includes(g.name.toLowerCase())) ||
    sorted.find((g) => g.name && g.name.trim().length >= 2 && g.name.toLowerCase().includes(lower));
  if (exactSubstring) return exactSubstring;

  const qFuzzy = normalizeBanglaFuzzy(text);
  if (!qFuzzy) return undefined;

  // Strip generic filler words before fuzzy comparison
  const stripGroupStopWords = (s: string) =>
    s
      .split(/\s+/)
      .filter(
        (w) =>
          w.length >= 2 &&
          !/^(?:গ্রুপ|গ্রুপে|গ্রুপের|গুরুপ|গুরূপ|গুরূপে|গুরুপে|নাম|এই|ওই|একটা|লিখে|পাঠাও|পাঠিয়ে|দাও|করো|group|groups|in|to|the|and|hi|হাই|হ্যালো)$/iu.test(
            w
          )
      );

  const qTokens = stripGroupStopWords(qFuzzy);
  const qClean = qTokens.join(' ');

  for (const g of sorted) {
    const gFuzzy = normalizeBanglaFuzzy(g.name || '');
    if (gFuzzy.length < 2) continue;
    if (qFuzzy.includes(gFuzzy) || gFuzzy.includes(qFuzzy)) return g;
    if (qClean.length >= 2 && (gFuzzy.includes(qClean) || qClean.includes(gFuzzy))) return g;
  }

  let bestGroup: SelfChatKnownGroup | undefined;
  let bestScore = 0;
  for (const g of sorted) {
    const gTokens = stripGroupStopWords(normalizeBanglaFuzzy(g.name || ''));
    if (gTokens.length === 0 || qTokens.length === 0) continue;
    let matched = 0;
    for (const gt of gTokens) {
      if (qTokens.some((qt) => qt === gt || (qt.length >= 3 && gt.includes(qt)) || (gt.length >= 3 && qt.includes(gt)))) {
        matched += 1;
      }
    }
    const score = matched / Math.max(1, gTokens.length);
    if (matched >= 1 && score >= 0.5 && score > bestScore) {
      bestScore = score;
      bestGroup = g;
    }
  }
  return bestGroup;
}

function extractJsonObject(raw: string): string {
  const trimmed = (raw || '').trim();
  const fenced = trimmed.match(/```(?:json)?\s*([\s\S]*?)```/i);
  const candidate = fenced ? fenced[1].trim() : trimmed;
  const start = candidate.indexOf('{');
  const end = candidate.lastIndexOf('}');
  if (start !== -1 && end !== -1 && end > start) {
    return candidate.slice(start, end + 1);
  }
  return candidate;
}

function buildWhatsAppOnlyHelpReply(ctx: SelfChatCopilotContext): SelfChatCopilotResult {
  const cfg = ctx.botConfig;
  const delaySec = Math.round((cfg.replyDelayMs || 0) / 1000);
  return {
    replyText: [
      `🤖 *WaNexus WhatsApp AI এজেন্ট — সেলফ-চ্যাট কন্ট্রোল*`,
      `যেকোনো স্বাভাবিক বাংলা/বাংলিশে কথা বলুন বা নির্দেশ দিন!`,
      '',
      `1️⃣ *কনফিগারেশন ও টাইমার (কথা বলেই):*`,
      `• *"৩ সেকেন্ড / ২০ সেকেন্ড পরে রিপ্লাই দিবা"* (বর্তমান: *${delaySec}s*)`,
      `• *"অটোরিপ্লাই অন/অফ"* · *"রিঅ্যাক্ট অন/অফ"* · *"স্টোরি অন/অফ"*`,
      `• *"টোন ফর্মাল/পোলাইট/ফ্লার্টি/কড়া করো"* · *"ডেইলি লিমিট ১৫০ করো"*`,
      `• *"safemode on/off"* · *"quiethours on/off"* · *"টেকওভার ক্লিয়ার করো"*`,
      '',
      `2️⃣ *গ্রুপ ফুল কন্ট্রোল (বট):*`,
      `• *"[গ্রুপ] গ্রুপের ০১৭... / রহিমকে কিক / অ্যাড / প্রমোট / ডিমোট / ওয়ার্ন করো"*`,
      `• *"[গ্রুপ] গ্রুপ লক/আনলক করো"* · *"অ্যান্টি-লিংক / অ্যান্টি-স্টিকার / অ্যান্টি-ব্যাডওয়ার্ড অন করো"*`,
      `• *"[গ্রুপ] গ্রুপের সামারি দাও"*`,
      '',
      `3️⃣ *রিয়েল-টাইম চ্যানেল, স্টোরি ও শিডিউল:*`,
      `• *"কোন চ্যানেলে নতুন কী পোস্ট এসেছে?"* · *"রহিম কী বলেছিল?"*`,
      `• *"আগামীকাল সকাল ৯টায় ০১৭... কে গুড মর্নিং পাঠাও"*`,
      `• *"শিডিউল দেখাও"* · *"শিডিউল বাতিল করো"*`,
      '',
      `4️⃣ *স্ট্যাটাস ও ডায়াগনস্টিকস:*`,
      `• *"status"* · *"ব্রিফিং"* (আজকের রিপোর্ট ও পেন্ডিং) · *"harness"* (১০৪/১০৪ অডিট) · *"সেলফ হিল চালাও"*`,
      `• *"মেমোরি স্ট্যাটাস"* · *"মেমোরি দেখাও: [নাম]"* · *"হিসাব ক্লিয়ার: [নাম/আইডি]"* · *"রিফ্লেকশন চালাও"*`,
      `• *"ভিশন অন/অফ"* · *"রিফ্লেকশন অন/অফ"* · *"মাইক্রো বার্স্ট অন/অফ"* · *"অডিট লগ"*`,
      '',
      `5️⃣ *কনভার্সেশনাল নক ও গোল-পারসুইট মিশন:*`,
      `• *"[নাম/নাম্বার/গ্রুপ] কে আগে নক দিয়ে [ডিল/গল্প/চ্যানেল ইনভাইট] মিশন শুরু করো"*`,
      `• *"মিশন লিস্ট"* · *"মিশন পজ/রিজিউম/বন্ধ: [নাম বা ID]"*`,
    ].join('\n'),
    actionSummary: 'Displayed WhatsApp-Only Self-Chat Guide',
    tokensUsed: 0,
    nextPendingDraft: null,
  };
}

function buildCompactStatusReply(ctx: SelfChatCopilotContext): SelfChatCopilotResult {
  const cfg = ctx.botConfig;
  const hub = ctx.realtimeHub?.getStatusSnapshot();
  const delaySec = Math.round((cfg.replyDelayMs || 0) / 1000);
  const coolSec = Math.round((cfg.cooldownMs || 0) / 1000);
  const grpCoolSec = Math.round((cfg.groupCooldownMs || 6000) / 1000);
  const dmCoolLabel = cfg.dmCooldownAuto ? 'AUTO (1–120s)' : `${coolSec}s`;
  const grpCoolLabel = cfg.groupCooldownAuto ? 'AUTO (1–120s)' : `${grpCoolSec}s`;
  const safeMode = ctx.getHarnessSafeMode ? ctx.getHarnessSafeMode() : false;
  const activeMissionsCount = (ctx.chatMissionsSummary || []).filter((m) => m.status === 'active').length;
  const spreadLabel = `${cfg.microBurstSpreadSec ?? 55}s (${cfg.microBurstRandomizeDelays !== false ? 'Random' : 'Even'})`;

  return {
    replyText: [
      `📊 *WaNexus WhatsApp লাইভ স্ট্যাটাস*`,
      `• WhatsApp: *${ctx.botStatus}* | RAM: *${ctx.memoryRssMb} MB*`,
      `• অটোরিপ্লাই (DM): *${cfg.autoreply ? 'ON' : 'OFF'}* | AI ব্রেইন: *${cfg.aiAssistantEnabled ? 'ON' : 'OFF'}* | Safe-Mode: *${safeMode ? 'ON' : 'OFF'}*`,
      `• রিপ্লাই ডিলে টাইমার: *${delaySec}s* | অটো হিউম্যান স্পিড: *${cfg.humanAutoPacingEnabled !== false ? 'ON' : 'OFF'}* | মাইক্রো বার্স্ট: *${cfg.microBurstReplyEnabled !== false ? `ON · ${spreadLabel}` : 'OFF'}*`,
      `• স্টাইল লার্নিং: *${cfg.styleLearningEnabled !== false ? 'ON' : 'OFF'}* | স্মার্ট এসকেলেশন: *${cfg.smartEscalationEnabled !== false ? 'ON' : 'OFF'}* | অ্যাক্টিভ মিশন: *${activeMissionsCount}টি*`,
      `• কগনিটিভ রিফ্লেকশন: *${cfg.cognitiveReflectionEnabled !== false ? 'ON' : 'OFF'}* | কন্ডিশনাল ভিশন: *${cfg.conditionalVisionEnabled !== false ? 'ON' : 'OFF'}*`,
      `• কুলডাউন: DM *${dmCoolLabel}* · গ্রুপ *${grpCoolLabel}*`,
      `• ডিরেক্টরি: কন্টাক্ট *${ctx.directoryContacts.length}টি* · গ্রুপ *${ctx.knownGroups.length}টি*`,
      `• রিঅ্যাক্ট: DM *${cfg.dmReactionEnabled !== false ? 'ON' : 'OFF'}* · Group *${cfg.groupReactionEnabled !== false ? 'ON' : 'OFF'}* · Story *${cfg.storyAutoReactEnabled !== false ? 'ON' : 'OFF'}*`,
      `• গ্রুপ AI: *${cfg.groupAiEnabled ? 'ON' : 'OFF'}* (${cfg.groupAiMode || 'smart_blend'}) | টোন: *${cfg.assistantTone}*`,
      `• আজকের রিপ্লাই: *${ctx.dailyStats.count}/${ctx.dailyStats.limit}* | টেকওভার পজ: *${ctx.activeTakeovers.length}টি*`,
      hub
        ? `• রিয়েল-টাইম হাব: চ্যানেল *${hub.channelsCount}* · লাইভ ফিড *${hub.realtimeFeedCount}* · ভল্ট *${hub.mediaVaultCount}* · পেন্ডিং শিডিউল *${hub.pendingSchedulesCount}*`
        : '',
    ]
      .filter(Boolean)
      .join('\n'),
    actionSummary: 'Displayed Compact WhatsApp Status',
    tokensUsed: 0,
    nextPendingDraft: null,
  };
}

async function applySettingsPatchFromAiOrShortcut(
  ctx: SelfChatCopilotContext,
  patch: Record<string, unknown>
): Promise<string[]> {
  const cfgPatch: Partial<ExtendedSelfChatConfig> = {};
  const changed: string[] = [];

  if (typeof patch.autoreply === 'boolean') {
    cfgPatch.autoreply = patch.autoreply;
    changed.push(`DM অটোরিপ্লাই → *${patch.autoreply ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.aiAssistantEnabled === 'boolean') {
    cfgPatch.aiAssistantEnabled = patch.aiAssistantEnabled;
    changed.push(`AI ব্রেইন → *${patch.aiAssistantEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.groupAiEnabled === 'boolean') {
    cfgPatch.groupAiEnabled = patch.groupAiEnabled;
    changed.push(`গ্রুপ AI → *${patch.groupAiEnabled ? 'ON' : 'OFF'}*`);
  }
  if (patch.groupAiMode === 'smart_blend' || patch.groupAiMode === 'mention_only' || patch.groupAiMode === 'active_chat') {
    cfgPatch.groupAiMode = patch.groupAiMode as GroupAiMode;
    changed.push(`গ্রুপ AI মোড → *${patch.groupAiMode}*`);
  }
  if (typeof patch.dmReactionEnabled === 'boolean') {
    cfgPatch.dmReactionEnabled = patch.dmReactionEnabled;
    changed.push(`DM রিঅ্যাক্ট → *${patch.dmReactionEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.groupReactionEnabled === 'boolean') {
    cfgPatch.groupReactionEnabled = patch.groupReactionEnabled;
    changed.push(`গ্রুপ রিঅ্যাক্ট → *${patch.groupReactionEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.storyAutoReactEnabled === 'boolean') {
    cfgPatch.storyAutoReactEnabled = patch.storyAutoReactEnabled;
    changed.push(`স্টোরি রিঅ্যাক্ট → *${patch.storyAutoReactEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.storyAutoReplyEnabled === 'boolean') {
    cfgPatch.storyAutoReplyEnabled = patch.storyAutoReplyEnabled;
    changed.push(`স্টোরি রিপ্লাই → *${patch.storyAutoReplyEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.storyAutoReadEnabled === 'boolean') {
    cfgPatch.storyAutoReadEnabled = patch.storyAutoReadEnabled;
    changed.push(`স্টোরি রিড → *${patch.storyAutoReadEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.humanTypingEnabled === 'boolean') {
    cfgPatch.humanTypingEnabled = patch.humanTypingEnabled;
    changed.push(`হিউম্যান টাইপিং → *${patch.humanTypingEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.humanAutoPacingEnabled === 'boolean') {
    cfgPatch.humanAutoPacingEnabled = patch.humanAutoPacingEnabled;
    changed.push(`অটো হিউম্যান স্পিড → *${patch.humanAutoPacingEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.burstDebounceEnabled === 'boolean') {
    cfgPatch.burstDebounceEnabled = patch.burstDebounceEnabled;
    changed.push(`বার্স্ট মেসেজ ব্যাচিং → *${patch.burstDebounceEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.styleLearningEnabled === 'boolean') {
    cfgPatch.styleLearningEnabled = patch.styleLearningEnabled;
    changed.push(`স্টাইল লার্নিং → *${patch.styleLearningEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.smartEscalationEnabled === 'boolean') {
    cfgPatch.smartEscalationEnabled = patch.smartEscalationEnabled;
    changed.push(`স্মার্ট এসকেলেশন → *${patch.smartEscalationEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.conditionalVisionEnabled === 'boolean') {
    cfgPatch.conditionalVisionEnabled = patch.conditionalVisionEnabled;
    changed.push(`কন্ডিশনাল ভিশন → *${patch.conditionalVisionEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.cognitiveReflectionEnabled === 'boolean') {
    cfgPatch.cognitiveReflectionEnabled = patch.cognitiveReflectionEnabled;
    changed.push(`কগনিটিভ রিফ্লেকশন → *${patch.cognitiveReflectionEnabled ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.microBurstReplyEnabled === 'boolean') {
    cfgPatch.microBurstReplyEnabled = patch.microBurstReplyEnabled;
    changed.push(`মাইক্রো-বার্স্ট ভাঙা বাবল → *${patch.microBurstReplyEnabled ? 'ON' : 'OFF'}*`);
  }
  const rawSpreadSec =
    typeof patch.microBurstSpreadSec === 'number' && Number.isFinite(patch.microBurstSpreadSec)
      ? patch.microBurstSpreadSec
      : typeof patch.microBurstSpreadMs === 'number' && Number.isFinite(patch.microBurstSpreadMs)
        ? patch.microBurstSpreadMs / 1000
        : null;
  if (rawSpreadSec !== null) {
    const clampedSec = Math.max(0, Math.min(120, Math.round(rawSpreadSec)));
    cfgPatch.microBurstSpreadSec = clampedSec;
    if (clampedSec > 0 && typeof patch.microBurstReplyEnabled !== 'boolean') {
      cfgPatch.microBurstReplyEnabled = true;
    }
    changed.push(`মাইক্রো-বার্স্ট স্প্রেড উইন্ডো → *${clampedSec} সেকেন্ড*`);
  }
  if (typeof patch.microBurstRandomizeDelays === 'boolean') {
    cfgPatch.microBurstRandomizeDelays = patch.microBurstRandomizeDelays;
    changed.push(`র‍্যান্ডম হিউম্যান বাবল ডিলে → *${patch.microBurstRandomizeDelays ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.replyDelayMs === 'number' && Number.isFinite(patch.replyDelayMs)) {
    const clamped = Math.max(0, Math.min(120_000, Math.round(patch.replyDelayMs)));
    cfgPatch.replyDelayMs = clamped;
    changed.push(`রিপ্লাই ডিলে টাইমার → *${Math.round(clamped / 1000)} সেকেন্ড*`);
  }
  if (typeof patch.dmCooldownAuto === 'boolean') {
    cfgPatch.dmCooldownAuto = patch.dmCooldownAuto;
    changed.push(`DM কুলডাউন মোড → *${patch.dmCooldownAuto ? 'Auto (Smart 1–120s)' : 'Manual Numeric'}*`);
  }
  if (typeof patch.groupCooldownAuto === 'boolean') {
    cfgPatch.groupCooldownAuto = patch.groupCooldownAuto;
    changed.push(`গ্রুপ কুলডাউন মোড → *${patch.groupCooldownAuto ? 'Auto (Smart 1–120s)' : 'Manual Numeric'}*`);
  }
  if (typeof patch.cooldownMs === 'number' && Number.isFinite(patch.cooldownMs)) {
    const clamped = Math.max(0, Math.min(3_600_000, Math.round(patch.cooldownMs)));
    cfgPatch.cooldownMs = clamped;
    if (typeof patch.dmCooldownAuto !== 'boolean') {
      cfgPatch.dmCooldownAuto = false;
    }
    changed.push(`DM কুলডাউন → *${Math.round(clamped / 1000)} সেকেন্ড*`);
  }
  if (typeof patch.groupCooldownMs === 'number' && Number.isFinite(patch.groupCooldownMs)) {
    const clamped = Math.max(0, Math.min(3_600_000, Math.round(patch.groupCooldownMs)));
    cfgPatch.groupCooldownMs = clamped;
    if (typeof patch.groupCooldownAuto !== 'boolean') {
      cfgPatch.groupCooldownAuto = false;
    }
    changed.push(`গ্রুপ কুলডাউন → *${Math.round(clamped / 1000)} সেকেন্ড*`);
  }
  if (typeof patch.dailyReplyLimit === 'number' && Number.isFinite(patch.dailyReplyLimit)) {
    const clamped = Math.max(1, Math.min(5000, Math.round(patch.dailyReplyLimit)));
    cfgPatch.dailyReplyLimit = clamped;
    changed.push(`ডেইলি রিপ্লাই লিমিট → *${clamped}*`);
  }
  if (
    patch.assistantTone === 'witty_flirty' ||
    patch.assistantTone === 'warm_polite' ||
    patch.assistantTone === 'executive_formal' ||
    patch.assistantTone === 'sharp_shut_down'
  ) {
    cfgPatch.assistantTone = patch.assistantTone as AssistantTone;
    changed.push(`টোন → *${patch.assistantTone}*`);
  }
  if (typeof patch.ownerName === 'string' && patch.ownerName.trim()) {
    cfgPatch.ownerName = patch.ownerName.trim().slice(0, 60);
    changed.push(`ওনার নাম → *${cfgPatch.ownerName}*`);
  }
  if (typeof patch.safeMode === 'boolean' && ctx.setHarnessSafeMode) {
    ctx.setHarnessSafeMode(patch.safeMode);
    changed.push(`Safe-Mode → *${patch.safeMode ? 'ON' : 'OFF'}*`);
  }
  if (typeof patch.quietHours === 'boolean' && ctx.setHarnessQuietHours) {
    ctx.setHarnessQuietHours(patch.quietHours);
    changed.push(`Quiet Hours → *${patch.quietHours ? 'ON' : 'OFF'}*`);
  }

  if (Object.keys(cfgPatch).length > 0) {
    await ctx.updateSystemSettings(cfgPatch);
  }
  return changed;
}

async function executeConfirmedOrPlannedAction(
  ctx: SelfChatCopilotContext,
  actionType: string,
  payload: Record<string, unknown>,
  rawInstruction: string
): Promise<{ message: string; ok: boolean }> {
  if (actionType === 'send_dm' || actionType === 'send_group') {
    const targetRef = String(payload.target || payload.groupName || '').trim();
    const messageText = String(payload.message || '').trim();
    if (!messageText) {
      return { ok: false, message: '⚠️ কী মেসেজ পাঠাতে হবে তা স্পষ্ট করে লিখুন।' };
    }

    const prefersGroup =
      actionType === 'send_group' ||
      targetRef.endsWith('@g.us') ||
      /(?:গ্রুপ|গুরুপ|গুরূপ|group)/iu.test(targetRef);
    const prioritizedGroup = prefersGroup ? findMatchedGroup(targetRef || rawInstruction, ctx.knownGroups) : undefined;
    const contactTargets =
      !prioritizedGroup && actionType === 'send_dm'
        ? extractTargetsFromText(targetRef, ctx.directoryContacts, ctx.knownGroups)
        : [];
    const matchedGrp =
      prioritizedGroup ||
      (contactTargets.length === 0 ? findMatchedGroup(targetRef || rawInstruction, ctx.knownGroups) : undefined);

    if (contactTargets.length > 0) {
      const res = await ctx.dispatchDirectDm({
        targets: contactTargets,
        messageText,
        originalInstruction: rawInstruction,
        autoContextCraft: Boolean(payload.autoContextCraft),
        strictLiteral: payload.strictLiteral === true,
      });
      return {
        ok: true,
        message: `✅ *${res.targetLabels.join(', ')}*-কে মেসেজ ${res.deliveredCount > 0 ? 'পাঠানো হয়েছে' : 'ড্রাফট হয়েছে'}:\n"${messageText}"`,
      };
    }

    if (matchedGrp) {
      const res = await ctx.dispatchDirectDm({
        targets: [{ jid: matchedGrp.jid, phone: '', name: matchedGrp.name }],
        messageText,
        originalInstruction: rawInstruction,
        autoContextCraft: Boolean(payload.autoContextCraft),
        strictLiteral: payload.strictLiteral === true,
      });
      return {
        ok: true,
        message: `✅ *${matchedGrp.name}* গ্রুপে মেসেজ ${res.deliveredCount > 0 ? 'পাঠানো হয়েছে' : 'ড্রাফট হয়েছে'}:\n"${messageText}"`,
      };
    }

    const sampleGroups = ctx.knownGroups.slice(0, 4).map((g) => `"${g.name}"`).join(', ');
    return {
      ok: false,
      message: `⚠️ "${targetRef || 'অনির্দিষ্ট'}" প্রাপক বা গ্রুপ খুঁজে পাওয়া যায়নি।${sampleGroups ? ` (পরিচিত গ্রুপ: ${sampleGroups})` : ''}`,
    };
  }

  if (actionType === 'group_mod') {
    const grpName = String(payload.groupName || '').trim();
    const modAction = String(payload.groupAction || '') as GroupModActionType;
    const targetMember = String(payload.targetMember || '').trim();
    const extraText = String(payload.extraText || '').trim();

    const applyAllRequested = isAllGroupsTarget(grpName) || (!grpName && isAllGroupsTarget(rawInstruction));
    if (applyAllRequested && ctx.groupModerationAction) {
      const globalSupported = new Set<GroupModActionType>([
        'antilink_on',
        'antilink_off',
        'antisticker_on',
        'antisticker_off',
        'antibad_on',
        'antibad_off',
        'groupai_on',
        'groupai_off',
        'mute_lock',
        'unmute_unlock',
      ]);
      if (globalSupported.has(modAction)) {
        const res = await ctx.groupModerationAction({
          action: modAction,
          groupJid: '__all__',
          groupName: 'সব গ্রুপ (All Groups)',
          targetPhoneOrName: targetMember,
          extraText,
        });
        return { ok: res.ok, message: res.message };
      }
    }

    const matchedGrp = findMatchedGroup(grpName || rawInstruction, ctx.knownGroups);
    if (!matchedGrp) {
      const sample = ctx.knownGroups.slice(0, 5).map((g) => `"${g.name}"`).join(', ');
      return { ok: false, message: `⚠️ কোন গ্রুপের কথা বলছেন বুঝতে পারিনি।${sample ? ` (পরিচিত গ্রুপ: ${sample})` : ''}` };
    }
    if (modAction === 'group_summary') {
      const summary = ctx.getGroupSummary ? ctx.getGroupSummary(matchedGrp.jid) : 'এই গ্রুপে কোনো সামারি বাফার নেই।';
      return { ok: true, message: summary };
    }
    if (ctx.groupModerationAction) {
      const r = await ctx.groupModerationAction({
        action: modAction,
        groupJid: matchedGrp.jid,
        groupName: matchedGrp.name,
        targetPhoneOrName: targetMember,
        extraText,
      });
      return { ok: r.ok, message: r.message };
    }
    if (modAction === 'kick') {
      const k = await ctx.kickGroupMember({ groupJid: matchedGrp.jid, groupName: matchedGrp.name, targetPhoneOrName: targetMember });
      return { ok: k.ok, message: k.ok ? `✅ *${matchedGrp.name}* থেকে *${k.kickedLabel}* কে কিক করা হয়েছে।` : `⚠️ ${k.reason}` };
    }
  }

  if (actionType === 'schedule_wa' && ctx.realtimeHub) {
    const targetRef = String(payload.target || '').trim();
    const msgText = String(payload.message || '').trim();
    const timeText = String(payload.timeText || '').trim();
    const targets = extractTargetsFromText(targetRef, ctx.directoryContacts, ctx.knownGroups);
    const grp = targets.length === 0 ? findMatchedGroup(targetRef, ctx.knownGroups) : undefined;
    const parsedTime = parseDhakaScheduleTimestamp(timeText);
    if ((!targets[0] && !grp) || !msgText || !parsedTime) {
      return { ok: false, message: '⚠️ শিডিউল করতে প্রাপক (নাম্বার/নাম/গ্রুপ), সময় ও মেসেজ স্পষ্টভাবে বলুন।' };
    }
    const item = ctx.realtimeHub.createScheduledMessage({
      targetJid: grp ? grp.jid : targets[0].jid,
      targetName: grp ? grp.name : targets[0].name,
      messageText: msgText,
      scheduledAtMs: parsedTime.tsMs,
      recurrence: parsedTime.recurrence,
    });
    return {
      ok: true,
      message: `⏰ *শিডিউল সেভ হয়েছে (#${item.id})*\n• প্রাপক: *${item.targetName}*\n• সময় (ঢাকা): *${formatDhakaDateTime(item.scheduledAtMs)}* (${item.recurrence})\n• মেসেজ: "${item.messageText}"`,
    };
  }

  if (actionType === 'cancel_schedule' && ctx.realtimeHub) {
    const q = String(payload.query || 'all');
    const n = ctx.realtimeHub.cancelScheduledMessage(q);
    return { ok: true, message: n > 0 ? `🚫 *${n}টি* পেন্ডিং শিডিউল বাতিল করা হয়েছে।` : 'ℹ️ কোনো পেন্ডিং শিডিউল পাওয়া যায়নি।' };
  }

  if (actionType === 'client_bot' && ctx.manageClientBot) {
    const act = String(payload.clientAction || 'list') as 'add_pair' | 'list' | 'remove' | 'suspend' | 'resume';
    const res = await ctx.manageClientBot({
      action: act,
      phone: payload.phone ? String(payload.phone) : undefined,
      name: payload.name ? String(payload.name) : undefined,
    });
    return { ok: res.ok, message: res.message };
  }

  if (actionType === 'start_chat_mission' && ctx.startChatMission) {
    const res = await ctx.startChatMission({
      targetPhoneOrNameOrGroup: String(payload.targetPhoneOrNameOrGroup || ''),
      goal: String(payload.goal || rawInstruction || ''),
      scope:
        payload.scope === 'dm' || payload.scope === 'group_funnel'
          ? payload.scope
          : 'auto',
      channelUrl: payload.channelUrl ? String(payload.channelUrl) : undefined,
      autoDmWarmResponders: payload.autoDmWarmResponders !== false,
    });
    return { ok: res.ok, message: res.message };
  }

  if (actionType === 'resume_and_reply' && ctx.resumeAndReplyChat) {
    const res = await ctx.resumeAndReplyChat({
      targetPhoneOrName: payload.targetPhoneOrName ? String(payload.targetPhoneOrName) : undefined,
      instruction: payload.instruction ? String(payload.instruction) : undefined,
      replyToLastSms: payload.replyToLastSms !== false,
      bypassApproval: true,
    });
    return { ok: res.ok, message: res.message };
  }

  return { ok: false, message: '⚠️ এই অ্যাকশনটি সাপোর্ট করা যায়নি।' };
}

interface AiPlannedResponse {
  replyText?: string;
  actionType?:
    | 'chat'
    | 'update_settings'
    | 'send_dm'
    | 'send_group'
    | 'group_mod'
    | 'schedule_wa'
    | 'list_schedules'
    | 'cancel_schedule'
    | 'contact_policy'
    | 'save_contact'
    | 'scan_directory'
    | 'realtime_search'
    | 'client_bot'
    | 'clear_takeovers'
    | 'resume_and_reply'
    | 'run_self_heal'
    | 'delegate_liquid_engine'
    | 'start_chat_mission'
    | 'manage_chat_missions';
  missionGoal?: string;
  missionTarget?: string;
  missionScope?: 'auto' | 'dm' | 'group_funnel';
  missionChannelUrl?: string;
  missionAction?: 'list' | 'pause' | 'resume' | 'complete' | 'delete';
  missionIdOrTarget?: string;
  needsConfirmation?: boolean;
  confirmQuestion?: string;
  settingsPatch?: Record<string, unknown>;
  dmTarget?: string;
  dmMessage?: string;
  autoContextCraft?: boolean;
  replyToLastSms?: boolean;
  resumeInstruction?: string;
  groupName?: string;
  groupAction?: GroupModActionType;
  targetMember?: string;
  extraText?: string;
  scheduleTarget?: string;
  scheduleTimeText?: string;
  scheduleMessage?: string;
  cancelScheduleQuery?: string;
  contactPolicyTarget?: string;
  contactPolicyMode?: ContactPolicyMode;
  contactPolicyNote?: string;
  savePhone?: string;
  saveName?: string;
  startLongChat?: boolean;
  initialMessage?: string;
  searchQuery?: string;
  searchPhoneOrName?: string;
  clientAction?: 'add_pair' | 'list' | 'remove' | 'suspend' | 'resume';
  clientPhone?: string;
  clientName?: string;
}

export async function runZeroTokenSelfChatCopilot(
  ctx: SelfChatCopilotContext
): Promise<SelfChatCopilotResult> {
  const rawText = (ctx.incomingText || '').trim();
  const safeDisplayText = redactSecretsInText(rawText);
  const lower = rawText.toLowerCase();
  const asciiLower = banglaDigitsToAscii(lower);

  // 1. Cancel any active pending confirmation/draft
  if (ctx.pendingDraft && /^(?:বাতিল|cancel|না|no|থাক|বাদ দাও|ক্যান্সেল|দরকার\s*নেই)$/iu.test(lower)) {
    return {
      replyText: '✅ আগের পেন্ডিং অ্যাকশন/কনফার্মেশন বাতিল করা হয়েছে।',
      actionSummary: 'Cancelled Pending Action',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 2. Confirm pending destructive/high-stakes action (natural Bangla phrases like "হ্যাঁ দাও", "পাঠিয়ে দাও", "করে দাও")
  if (
    ctx.pendingDraft?.kind === 'confirm_action' &&
    ctx.pendingDraft.confirmAction &&
    ctx.pendingDraft.expiresAt > Date.now() &&
    /^(?:হ্যাঁ|হ্যা|হা|জি|জ্বি|yes|ok|okay|confirm|কনফার্ম|দাও|পাঠাও|পাঠা|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|করো|করে\s*দাও|ঠিক\s*আছে|চালু\s*করো|হ্যাঁ\s*(?:দাও|করো|করে\s*দাও|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|ঠিক\s*আছে))$/iu.test(
      lower
    )
  ) {
    const ca = ctx.pendingDraft.confirmAction;
    const res = await executeConfirmedOrPlannedAction(ctx, ca.actionType, ca.payload, safeDisplayText);
    return {
      replyText: res.message,
      actionSummary: `Confirmed Action (${ca.actionType})`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 3. Explicit WhatsApp-Only Help / Commands
  if (/^(?:help|commands?|কমান্ড|কমান্ড লিস্ট|হেল্প|মেনু|menu|\?)$/iu.test(lower)) {
    return buildWhatsAppOnlyHelpReply(ctx);
  }

  // 4. Instant 104-Harness / Safe-Mode / Quiet-Hours / Status / Schedules shortcuts
  if (/^(?:harness|harnesses|হারনেস|audit|104\s*audit|digest|ডাইজেস্ট)$/iu.test(lower) && ctx.getHarnessDigest) {
    return {
      replyText: ctx.getHarnessDigest(),
      actionSummary: 'Displayed 104-Harness Digest',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:safe\s*mode|safemode|সেফ\s*মোড)\s*(?:on|enable|অন|চালু)$/iu.test(lower) && ctx.setHarnessSafeMode) {
    ctx.setHarnessSafeMode(true);
    return {
      replyText: '🛑 *Safe-Mode (#096) ON!* এখন সব অটো-রিপ্লাই পজ থাকবে; নীরব রিডিং ও সেলফ-চ্যাট কন্ট্রোল সচল থাকবে।',
      actionSummary: 'Enabled Safe-Mode (#096)',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:safe\s*mode|safemode|সেফ\s*মোড)\s*(?:off|disable|অফ|বন্ধ)$/iu.test(lower) && ctx.setHarnessSafeMode) {
    ctx.setHarnessSafeMode(false);
    return {
      replyText: '✅ *Safe-Mode (#096) OFF!* অটো-রিপ্লাই ও AI ইঞ্জিন আবার সচল হয়েছে।',
      actionSummary: 'Disabled Safe-Mode (#096)',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:quiet\s*hours|quiethours|কোয়ায়েট\s*আওয়ার্স)\s*(?:on|enable|অন|চালু)$/iu.test(lower) && ctx.setHarnessQuietHours) {
    ctx.setHarnessQuietHours(true);
    return {
      replyText: '🌙 *Quiet Hours (#102) ON!* (ঢাকা সময় 01:00–07:00 অটো বিশ্রাম মোড চালু)।',
      actionSummary: 'Enabled Quiet Hours (#102)',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:quiet\s*hours|quiethours|কোয়ায়েট\s*আওয়ার্স)\s*(?:off|disable|অফ|বন্ধ)$/iu.test(lower) && ctx.setHarnessQuietHours) {
    ctx.setHarnessQuietHours(false);
    return {
      replyText: '☀️ *Quiet Hours (#102) OFF!*',
      actionSummary: 'Disabled Quiet Hours (#102)',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:status|স্ট্যাটাস|র‍্যাম|ram)$/iu.test(lower)) {
    return buildCompactStatusReply(ctx);
  }
  if (/^(?:schedules?|শিডিউল|রিমাইন্ডার|শিডিউল দেখাও)$/iu.test(lower) && ctx.realtimeHub) {
    const list = ctx.realtimeHub.listScheduledMessages(false);
    return {
      replyText:
        list.length === 0
          ? '⏰ কোনো পেন্ডিং শিডিউলড WhatsApp মেসেজ নেই।'
          : `⏰ *পেন্ডিং শিডিউল (${list.length}টি):*\n` +
            list
              .slice(0, 12)
              .map(
                (s) =>
                  `• #${s.id} → *${s.targetName}* (${formatDhakaDateTime(s.scheduledAtMs)}, ${s.recurrence}): "${s.messageText.slice(0, 60)}"`
              )
              .join('\n'),
      actionSummary: `Listed ${list.length} Scheduled WA Messages`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/(?:সেলফ\s*হিল|self[\s\-]*heal)/iu.test(lower) && ctx.runSelfHealNow) {
    const ev = await ctx.runSelfHealNow();
    return {
      replyText: `🛠️ *সেলফ-হিলিং সম্পন্ন*\n• RAM: *${ev.rssBeforeMb} MB → ${ev.rssAfterMb} MB*\n• WhatsApp: *${ev.botStatus}*\n${ev.actionsTaken.map((a) => `• ${a}`).join('\n')}`,
      actionSummary: 'Executed Self-Heal Cycle',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:টেকওভার\s*ক্লিয়ার|clear\s*takeover)/iu.test(lower)) {
    const n = ctx.clearTakeovers();
    return {
      replyText: `✅ *${n}টি* ম্যানুয়াল টেকওভার পজ ক্লিয়ার করা হয়েছে।`,
      actionSummary: `Cleared ${n} takeovers`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (
    ctx.resumeAndReplyChat &&
    !/(?:মিশন|mission|ক্লায়েন্ট|client)/iu.test(lower) &&
    /(?:^(?:রিজিউম|আনপজ|unpause|resume\s*(?:&|and)?\s*reply|resume\s*chat|takeover\s*resume)|পজ\s*খুলে\s*(?:রিপ্লাই|উত্তর|দাও)|শেষ\s*(?:মেসেজ|এসএমএস)(?:ের)?\s*(?:উত্তর|রিপ্লাই)\s*দাও)/iu.test(
      lower
    )
  ) {
    const targetCleaned = rawText
      .replace(
        /^(?:রিজিউম\s*(?:করে|ও)?|আনপজ\s*(?:করে|ও)?|পজ\s*খুলে|unpause|resume\s*(?:&|and)?\s*reply|resume\s*chat|takeover\s*resume)\s*[:\-–]?\s*/iu,
        ''
      )
      .replace(/(?:শেষ\s*(?:মেসেজ|এসএমএস)(?:ের)?\s*(?:উত্তর|রিপ্লাই)\s*দাও|রিপ্লাই\s*দাও|উত্তর\s*দাও)/giu, '')
      .trim();
    const wantsReply = !/(?:শুধু\s*রিজিউম|শুধু\s*আনপজ|only\s*resume|only\s*unpause|no\s*reply)/iu.test(lower);
    const approvalGateHold = Boolean((ctx.botConfig as { agentRequireApproval?: boolean }).agentRequireApproval) && wantsReply;

    if (approvalGateHold && ctx.sendApprovalCard) {
      const preview = await ctx.resumeAndReplyChat({
        targetPhoneOrName: targetCleaned || undefined,
        instruction: rawText,
        replyToLastSms: true,
        dryRun: true,
      });
      if (!preview.ok) {
        return {
          replyText: preview.message,
          actionSummary: 'Resume & Reply Preview Failed',
          tokensUsed: 0,
          nextPendingDraft: null,
        };
      }
      const resumeArgs = {
        targetPhoneOrName: preview.targetJid || targetCleaned || undefined,
        instruction: rawText,
        replyToLastSms: true,
      };
      const cardRes = await ctx.sendApprovalCard({
        targetLabel: preview.targetLabel,
        draftText: preview.replyPreview || preview.message,
        reason: `Unpause chat & reply to last SMS${preview.lastIncomingSms ? ` ("${preview.lastIncomingSms.slice(0, 60)}")` : ''}`,
        actionPayload: {
          toolName: 'resume_and_reply_chat',
          args: resumeArgs,
        },
      });
      if (cardRes.ok) {
        return {
          replyText: `🛡️ *আনপজ ও শেষ মেসেজের উত্তর পাঠাতে অ্যাপ্রুভাল কার্ড পাঠানো হয়েছে (${cardRes.approvalId || 'pending'})!*\n• টার্গেট: *${preview.targetLabel}*\n${preview.lastIncomingSms ? `• শেষ ইনকামিং SMS: _"${preview.lastIncomingSms.slice(0, 120)}"_\n` : ''}• প্রস্তাবিত রিপ্লাই: _"${(preview.replyPreview || '').slice(0, 180)}"_\nঅনুমোদন করতে উপরের কার্ডে *✅ Approve* ট্যাপ করুন অথবা লিখুন *"হ্যাঁ দাও"*।`,
          actionSummary: `Sent Approval Card for Resume & Reply (${preview.targetLabel})`,
          tokensUsed: 0,
          nextPendingDraft: {
            kind: 'confirm_action',
            targets: [],
            confirmAction: {
              actionType: 'resume_and_reply',
              payload: resumeArgs,
              description: `Resume & Reply -> ${preview.targetLabel}`,
            },
            expiresAt: Date.now() + 5 * 60_000,
          },
        };
      }
    }

    const r = await ctx.resumeAndReplyChat({
      targetPhoneOrName: targetCleaned || undefined,
      instruction: rawText,
      replyToLastSms: wantsReply,
      bypassApproval: true,
    });
    return {
      replyText: r.message,
      actionSummary: `Resume & Reply (${r.targetLabel})`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 4a. Instant Approval Queue & Agent Control Toggles (0 Tokens)
  if (/^(?:pending|approvals?|পেন্ডিং|অ্যাপ্রুভাল)$/iu.test(lower) && ctx.getPendingApprovals) {
    const items = ctx.getPendingApprovals().filter((a) => a.status === 'pending');
    return {
      replyText:
        items.length === 0
          ? '✅ কোনো পেন্ডিং অ্যাপ্রুভাল নেই—সব পরিষ্কার!'
          : `🛡️ *পেন্ডিং অ্যাপ্রুভাল কিউ (${items.length}টি):*\n` +
            items
              .slice(0, 8)
              .map((a) => `• *${a.id}* → ${a.contactName}\n  _${a.draftText.slice(0, 90)}_\n  (${a.reason})`)
              .join('\n') +
            '\n\nঅনুমোদন করতে: *approve <id>* · বাতিল করতে: *reject <id>*',
      actionSummary: `Listed ${items.length} Pending Approvals`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  const aprMatch = lower.match(/^(approve|অনুমোদন|অ্যাপ্রুভ|reject|বাতিল\s*করো|রিজেক্ট)(?:\s+(apr_[a-z0-9_]+|last|সর্বশেষ))?$/iu);
  if (aprMatch && ctx.resolveApproval) {
    const isApprove = /^(?:approve|অনুমোদন|অ্যাপ্রুভ)$/iu.test(aprMatch[1]);
    const explicitId = aprMatch[2] && aprMatch[2].startsWith('apr_') ? aprMatch[2] : '';
    let targetId = explicitId;
    if (!targetId && ctx.getPendingApprovals) {
      const latest = ctx.getPendingApprovals().find((a) => a.status === 'pending');
      targetId = latest?.id || '';
    }
    if (!targetId) {
      return {
        replyText: '✅ এই মুহূর্তে কোনো পেন্ডিং অ্যাপ্রুভাল কার্ড নেই!',
        actionSummary: 'No pending approvals to resolve',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    const res = await ctx.resolveApproval(targetId, isApprove);
    return {
      replyText: res.message,
      actionSummary: `${isApprove ? 'Approved' : 'Rejected'} ${targetId}`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:agent\s*mode|এজেন্ট\s*মোড)\s*(?:on|enable|অন|চালু)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ agentModeEnabled: true } as Partial<ExtendedSelfChatConfig>);
    return {
      replyText: '✅ *Agent Mode ON!* এখন জটিল মাল্টি-স্টেপ কমান্ড বাউন্ডেড এজেন্ট লুপে চলবে।',
      actionSummary: 'Enabled Agent Mode',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:agent\s*mode|এজেন্ট\s*মোড)\s*(?:off|disable|অফ|বন্ধ)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ agentModeEnabled: false } as Partial<ExtendedSelfChatConfig>);
    return {
      replyText: '🛑 *Agent Mode OFF!* এখন শুধু দ্রুত ০-টোকেন শর্টকাট ও সাধারণ সেলফ-চ্যাট চলবে।',
      actionSummary: 'Disabled Agent Mode',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:agent\s*approval|এজেন্ট\s*অ্যাপ্রুভাল|অ্যাপ্রুভাল\s*গেট|approval\s*(?:gate|card)|সরাসরি\s*অ্যাপ্রুভাল)\s*(?:on|enable|অন|চালু)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ agentRequireApproval: true } as Partial<ExtendedSelfChatConfig>);
    return {
      replyText: '🛡️ *WhatsApp Approval Card Gate ON!* এখন আউটবাউন্ড মেসেজ বা ঝুঁকিপূর্ণ কাজের আগে এই সেলফ-চ্যাটে Interactive Approval Card ও ১-ট্যাপ Poll আসবে—আপনার অনুমতি ছাড়া কিছুই যাবে না।',
      actionSummary: 'Enabled Agent Approval Gate',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:agent\s*approval|এজেন্ট\s*অ্যাপ্রুভাল|অ্যাপ্রুভাল\s*গেট|approval\s*(?:gate|card)|সরাসরি\s*অ্যাপ্রুভাল)\s*(?:off|disable|অফ|বন্ধ)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ agentRequireApproval: false } as Partial<ExtendedSelfChatConfig>);
    return {
      replyText: '⚠️ *WhatsApp Approval Card Gate OFF!* আপনার স্পষ্ট কমান্ডের মেসেজ সরাসরি চলে যাবে।',
      actionSummary: 'Disabled Agent Approval Gate',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  if (/^(?:daily\s*briefing|briefing|ডেইলি\s*ব্রিফিং|ব্রিফিং)\s*(?:on|enable|অন|চালু)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ dailyBriefingEnabled: true });
    return {
      replyText: '🌅 *Daily Briefing ON!* প্রতিদিন সকাল ০৯:০০ ও রাত ২২:০০ (ঢাকা সময়) সেলফ-চ্যাটে ০-টোকেন ব্রিফিং পাঠানো হবে।',
      actionSummary: 'Enabled Daily Briefing',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (/^(?:daily\s*briefing|briefing|ডেইলি\s*ব্রিফিং|ব্রিফিং)\s*(?:off|disable|অফ|বন্ধ)$/iu.test(lower)) {
    await ctx.updateSystemSettings({ dailyBriefingEnabled: false });
    return {
      replyText: '⏸️ *Daily Briefing OFF!* অটো সকাল/রাতের ব্রিফিং বন্ধ করা হয়েছে (চাইলে যেকোনো সময় *"ব্রিফিং"* লিখে দেখতে পারবেন)।',
      actionSummary: 'Disabled Daily Briefing',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 4b. Dynamic Liquid Control & Physical Agent Engine Direct Pass-Through
  const isDryRunIntent = /(?:dry[\s\-]*run|প্রিভিউ|preview|আগে\s*দেখাও|কী\s*কী\s*বদলাবে|কী\s*বদলাবে\s*দেখাও)/iu.test(lower);
  const isChromeActionIntent =
    /(?:chrome|ক্রোম|ব্রাউজার|browser)/iu.test(lower) &&
    /(?:open|খোলো|খুলে|visit|login|লগইন|sign[\s\-]*up|সাইনআপ|register|fill|ফর্ম|click|browse|সাইট|website|https?:\/\/)/iu.test(lower);
  const isImageGenIntent =
    /(?:generate\s*(?:an?\s*)?image|draw\s*(?:an?\s*)?image|create\s*(?:an?\s*)?image|(?:ছবি|ইমেজ|পিক|ফটো)\s*(?:বানা|তৈরি|আঁক|জেনারেট))/iu.test(lower);
  const isOutreachActionIntent =
    /(?:web\s*search|ওয়েব\s*সার্চ|google\s*search|lead\s*(?:খুঁজ|বের|collect)|email\s*(?:পাঠা|সেন্ড|outreach)|ইমেইল\s*(?:পাঠা|কর|সেন্ড)|send\s*email)/iu.test(lower);

  if (
    ctx.runAutonomousMission &&
    (isDryRunIntent ||
      isChromeActionIntent ||
      isImageGenIntent ||
      isOutreachActionIntent ||
      /(?:^|\s)(?:undo|rollback|আনডু|রোলব্যাক)(?:\s|$)|আগের\s*মতো\s*করে\s*দাও|আগের\s*সেটিংস\s*(?:ফিরিয়ে|দাও|আন)/iu.test(lower) ||
      /(?:api|এপিআই|রাউটার|router).{0,25}(?:চেক|check|সচল|কাজ\s*কর|টেস্ট|test|health|কোনটা|কোনগুলো)/iu.test(lower) ||
      /(?:চ্যাট|কনভার্সেশন|ইনবক্স|মেসেজ|chat|conversation|number|নাম্বার).{0,25}(?:স্ক্যান|scan|বের\s*করে|হিসাব)/iu.test(lower) ||
      /(?:liquid\s*(?:status|engine|control)|লিকুইড\s*(?:ইঞ্জিন|কন্ট্রোল|স্ট্যাটাস)|সেফটি\s*(?:গার্ড|পলিসি)|safety\s*polic)/iu.test(lower) ||
      /(?:নিউরন\s*(?:ভিত্তিক|মোড|অটো)|neuron\s*(?:mode|auto))/iu.test(lower))
  ) {
    const mission = await ctx.runAutonomousMission(rawText, isDryRunIntent ? { dryRun: true } : undefined);
    return {
      replyText: mission.finalReport,
      actionSummary: `${isDryRunIntent ? 'Liquid Dry-Run' : 'Liquid Engine'} (${mission.providerUsed}, ${mission.stepsCount} step(s))`,
      tokensUsed: mission.tokensUsed,
      nextPendingDraft: null,
    };
  }

  // 5. Instant Natural-Language Timer / Reply-Delay Shortcut (0 Tokens, exact & reliable!)
  if (/(?:ডিলে|টাইমার|delay|timer).{0,12}(?:অফ|বন্ধ|off|disable|0|জিরো|ইন্সট্যান্ট|instant)/iu.test(asciiLower)) {
    await ctx.updateSystemSettings({ replyDelayMs: 0 });
    return {
      replyText: '⚡ *রিপ্লাই ডিলে টাইমার OFF (0 সেকেন্ড)!* এখন মেসেজ আসা মাত্রই সাথে সাথে রিপ্লাই দেওয়া হবে।',
      actionSummary: 'Set replyDelayMs=0',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }
  if (
    /(?:পরে|পর|delay|ডিলে|টাইমার|timer|অপেক্ষা).{0,20}(?:রিপ্লাই|reply|উত্তর|মেসেজ)|(?:রিপ্লাই|reply).{0,20}(?:পরে|পর|delay|ডিলে|টাইমার|timer)/iu.test(asciiLower) ||
    /^(?:delay|reply\s*delay|টাইমার)\s*\d+/iu.test(asciiLower)
  ) {
    const parsedMs = parseBanglaDurationMs(asciiLower);
    if (parsedMs !== null && parsedMs <= 120_000) {
      await ctx.updateSystemSettings({ replyDelayMs: parsedMs });
      const secLabel = parsedMs % 1000 === 0 ? `${parsedMs / 1000}` : (parsedMs / 1000).toFixed(1);
      return {
        replyText:
          parsedMs === 0
            ? '⚡ *রিপ্লাই ডিলে টাইমার OFF (0 সেকেন্ড)!* এখন সাথে সাথে রিপ্লাই দেব।'
            : `⏱️ *রিপ্লাই ডিলে টাইমার সেট করা হয়েছে: ${secLabel} সেকেন্ড!*\nএখন থেকে ইনবক্স ও গ্রুপে মেসেজ আসার পর আমি *${secLabel} সেকেন্ড* অপেক্ষা করে (টাইপিং দেখিয়ে) রিপ্লাই দেব।`,
        actionSummary: `Set replyDelayMs=${parsedMs}`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // 5b. Instant Natural-Language Micro-Burst Spread Window Shortcut (0 Tokens)
  if (
    /(?:বাবল|মাইক্রো\s*বার্স্ট|ভাঙা\s*মেসেজ|micro[\s\-]*burst|bubble\s*spread|bubbles?)/iu.test(asciiLower) &&
    /(?:ভাগ|স্প্রেড|spread|window|মধ্যে|ভিতর|ডিলে|delay|সেকেন্ড|মিনিট|sec|min|\d+)/iu.test(asciiLower) &&
    !/(?:অন|চালু|on|enable|অফ|বন্ধ|off|disable)$/iu.test(asciiLower)
  ) {
    const parsedSpreadMs = parseBanglaDurationMs(asciiLower);
    if (parsedSpreadMs !== null && parsedSpreadMs >= 0 && parsedSpreadMs <= 120_000) {
      const spreadSec = Math.max(0, Math.min(120, Math.round(parsedSpreadMs / 1000)));
      await ctx.updateSystemSettings({
        microBurstReplyEnabled: true,
        microBurstSpreadSec: spreadSec,
      });
      return {
        replyText:
          spreadSec === 0
            ? '⚡ *মাইক্রো-বার্স্ট স্প্রেড উইন্ডো 0s (তাত্ক্ষণিক)!* বাবলগুলো দ্রুত পরপর যাবে।'
            : `💬 *মাইক্রো-বার্স্ট বাবল টাইমিং আপডেট হয়েছে: ${spreadSec} সেকেন্ড!*\nএখন থেকে একাধিক বাবলের উত্তর (৩–৪টি ছোট মেসেজ) একসাথে না গিয়ে *${spreadSec} সেকেন্ডের* মধ্যে অসম ও ন্যাচারাল হিউম্যান গ্যাপে (যেমন: ২s, ৫s, ১০s, ১৫s) ভাগ হয়ে যাবে।`,
        actionSummary: `Set microBurstSpreadSec=${spreadSec}s`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // 6. Instant Natural-Language Core Toggles (only short unmistakable commands)
  const quickToggleRules: Array<[RegExp, Partial<ExtendedSelfChatConfig>, string]> = [
    [/^(?:অটোরিপ্লাই|auto\s*reply|autoreply)\s*(?:অন|চালু|on|enable)$/iu, { autoreply: true }, '✅ *Private Auto-Reply ON* করা হয়েছে।'],
    [/^(?:অটোরিপ্লাই|auto\s*reply|autoreply)\s*(?:অফ|বন্ধ|off|disable)$/iu, { autoreply: false }, '🛑 *Private Auto-Reply OFF* করা হয়েছে।'],
    [/^(?:রিঅ্যাক্ট|রিঅ্যাকশন|react|reactions?)\s*(?:অন|চালু|on|enable)$/iu, { dmReactionEnabled: true, groupReactionEnabled: true, storyAutoReactEnabled: true }, '❤️ *সব মেসেজ রিঅ্যাক্ট (DM + Group + Story) ON* করা হয়েছে।'],
    [/^(?:রিঅ্যাক্ট|রিঅ্যাকশন|react|reactions?)\s*(?:অফ|বন্ধ|off|disable)$/iu, { dmReactionEnabled: false, groupReactionEnabled: false, storyAutoReactEnabled: false }, '🔕 *সব মেসেজ রিঅ্যাক্ট OFF* করা হয়েছে।'],
    [/^(?:গ্রুপ\s*এআই|group\s*ai|groupai)\s*(?:অন|চালু|on|enable)$/iu, { groupAiEnabled: true }, '✅ *Group AI Clone ON* করা হয়েছে।'],
    [/^(?:গ্রুপ\s*এআই|group\s*ai|groupai)\s*(?:অফ|বন্ধ|off|disable)$/iu, { groupAiEnabled: false }, '🛑 *Group AI Clone OFF* করা হয়েছে।'],
    [/^(?:স্টোরি|story)\s*(?:অন|চালু|on|enable)$/iu, { storyAutoReadEnabled: true, storyAutoReactEnabled: true, storyAutoReplyEnabled: true }, '✅ *Story Auto (Read/React/Reply) ON* করা হয়েছে।'],
    [/^(?:স্টোরি|story)\s*(?:অফ|বন্ধ|off|disable)$/iu, { storyAutoReactEnabled: false, storyAutoReplyEnabled: false }, '🛑 *Story Auto React & Reply OFF* করা হয়েছে (নীরব রিডিং চালু থাকবে)।'],
    [/^(?:অটো\s*স্পিড|মানুষের\s*মতো\s*স্পিড|auto\s*pacing|pacing)\s*(?:অন|চালু|on|enable)$/iu, { humanAutoPacingEnabled: true, replyDelayMs: 0 }, '🧠 *Auto Human Pacing ON!* এখন শর্ট মেসেজে দ্রুত (~0–1s) ও বড় মেসেজে সময় নিয়ে মানুষের মতো রিপ্লাই দেব।'],
    [/^(?:অটো\s*স্পিড|auto\s*pacing|pacing)\s*(?:অফ|বন্ধ|off|disable)$/iu, { humanAutoPacingEnabled: false }, '⚡ *Auto Human Pacing OFF* করা হয়েছে।'],
    [/^(?:মেসেজ\s*ব্যাচিং|বার্স্ট\s*ব্যাচিং|batch|debounce)\s*(?:অন|চালু|on|enable)$/iu, { burstDebounceEnabled: true }, '📦 *Burst Message Batching ON!* পরপর একাধিক মেসেজ এলে একসাথে পড়ে একটিই রিপ্লাই দেব।'],
    [/^(?:মেসেজ\s*ব্যাচিং|বার্স্ট\s*ব্যাচিং|batch|debounce)\s*(?:অফ|বন্ধ|off|disable)$/iu, { burstDebounceEnabled: false }, '🛑 *Burst Message Batching OFF* করা হয়েছে।'],
    [/^(?:স্টাইল\s*লার্নিং|লার্নিং|style\s*learning|learning)\s*(?:অন|চালু|on|enable)$/iu, { styleLearningEnabled: true }, '🧠 *Self-Learning Style Memory ON!* আপনার নিজের পাঠানো মেসেজ ও সংশোধন থেকে আমি চুপচাপ আপনার ধরন শিখব।'],
    [/^(?:স্টাইল\s*লার্নিং|লার্নিং|style\s*learning|learning)\s*(?:অফ|বন্ধ|off|disable)$/iu, { styleLearningEnabled: false }, '🛑 *Self-Learning Style Memory OFF* করা হয়েছে।'],
    [/^(?:এসকেলেশন|স্মার্ট\s*এসকেলেশন|escalation)\s*(?:অন|চালু|on|enable)$/iu, { smartEscalationEnabled: true }, '🚨 *Smart Escalation ON!* টাকা/জরুরি/কম-কনফিডেন্স বিষয়ে ভুল না বলে আগে আপনাকে জানাব।'],
    [/^(?:এসকেলেশন|স্মার্ট\s*এসকেলেশন|escalation)\s*(?:অফ|বন্ধ|off|disable)$/iu, { smartEscalationEnabled: false }, '🔕 *Smart Escalation OFF* করা হয়েছে।'],
    [/^(?:ভিশন|ইমেজ\s*ভিশন|vision|image\s*vision)\s*(?:অন|চালু|on|enable)$/iu, { conditionalVisionEnabled: true }, '👁️ *Conditional Gemini Vision ON!* সেলফ-চ্যাটের ছবি ও DM-এর রসিদ/স্ক্রিনশট/প্রশ্নবোধক ছবি বুঝব (সাধারণ স্টিকার ০-টোকেনই থাকবে)।'],
    [/^(?:ভিশন|ইমেজ\s*ভিশন|vision|image\s*vision)\s*(?:অফ|বন্ধ|off|disable)$/iu, { conditionalVisionEnabled: false }, '🙈 *Conditional Gemini Vision OFF!* সব ছবি এখন সম্পূর্ণ ০-টোকেন লোকাল মোডে পড়া হবে।'],
    [/^(?:রিফ্লেকশন|কগনিটিভ\s*রিফ্লেকশন|reflection)\s*(?:অন|চালু|on|enable)$/iu, { cognitiveReflectionEnabled: true }, '🧬 *Cognitive Reflection ON!* ব্যাকগ্রাউন্ডে গুরুত্বপূর্ণ ঘটনা ও পরিবর্তিত তথ্য (শহর/কাজ/টাকা) মনে রাখব।'],
    [/^(?:রিফ্লেকশন|কগনিটিভ\s*রিফ্লেকশন|reflection)\s*(?:অফ|বন্ধ|off|disable)$/iu, { cognitiveReflectionEnabled: false }, '🛑 *Cognitive Reflection OFF* করা হয়েছে।'],
    [/^(?:বট\s*গার্ড|গার্ড\s*মেশিন|মডারেশন\s*গার্ড|bot\s*guard|botguard)\s*(?:অন|চালু|on|enable)$/iu, { botGuardEnabled: true }, '🛡️ *Bot Guard Machine ON!* গ্রুপে অ্যান্টি-লিঙ্ক, অ্যান্টি-স্টিকার ও বাজে শব্দ ডিলিট সচল হয়েছে।'],
    [/^(?:বট\s*গার্ড|গার্ড\s*মেশিন|মডারেশন\s*গার্ড|bot\s*guard|botguard)\s*(?:অফ|বন্ধ|off|disable)$/iu, { botGuardEnabled: false }, '🛑 *Bot Guard Machine OFF* করা হয়েছে।'],
    [/^(?:মডারেশন\s*রিপ্লাই|গার্ড\s*রিপ্লাই|সতর্কতা\s*রিপ্লাই|mod\s*reply|modreply)\s*(?:অন|চালু|on|enable)$/iu, { botModerationReplyEnabled: true }, '📢 *Group Guard Warning Reply ON!* লিঙ্ক/স্টিকার ডিলিট করে গ্রুপে সতর্কবার্তা দেবে।'],
    [/^(?:মডারেশন\s*রিপ্লাই|গার্ড\s*রিপ্লাই|সতর্কতা\s*রিপ্লাই|mod\s*reply|modreply)\s*(?:অফ|বন্ধ|off|disable)$/iu, { botModerationReplyEnabled: false }, '🤫 *Silent Delete Mode ON (Guard Reply OFF)!* বট চুপচাপ লিঙ্ক/স্টিকার/বাজে শব্দ ডিলিট করবে, গ্রুপে কোনো রিপ্লাই দেবে না।'],
    [/^(?:সাইলেন্ট\s*ডিলিট|silent\s*delete)\s*(?:অন|চালু|on|enable)$/iu, { botModerationReplyEnabled: false }, '🤫 *Silent Delete Mode ON (Guard Reply OFF)!* বট চুপচাপ লিঙ্ক/স্টিকার/বাজে শব্দ ডিলিট করবে, গ্রুপে কোনো রিপ্লাই দেবে না।'],
    [/^(?:সাইলেন্ট\s*ডিলিট|silent\s*delete)\s*(?:অফ|বন্ধ|off|disable)$/iu, { botModerationReplyEnabled: true }, '📢 *Silent Delete Mode OFF!* এখন লিঙ্ক/স্টিকার ডিলিট করে গ্রুপে সতর্কবার্তা দেবে।'],
    [/^(?:বট\s*রিপ্লাই|স্ট্যাটিক\s*রিপ্লাই|টেমপ্লেট\s*রিপ্লাই|static\s*reply|bot\s*reply|botreply|staticreply)\s*(?:অন|চালু|on|enable)$/iu, { botStaticFallbackEnabled: true }, '💬 *Bot Static/Offline Fallback Reply ON* করা হয়েছে।'],
    [/^(?:বট\s*রিপ্লাই|স্ট্যাটিক\s*রিপ্লাই|টেমপ্লেট\s*রিপ্লাই|static\s*reply|bot\s*reply|botreply|staticreply)\s*(?:অফ|বন্ধ|off|disable)$/iu, { botStaticFallbackEnabled: false }, '🔇 *Bot Static/Offline Fallback Reply OFF!* AI না চললে বট আর রেডিমেড টেক্সট রিপ্লাই দেবে না (শুধু অ্যান্টি-লিঙ্ক ও গার্ড সেকশন চলবে)।'],
    [/^(?:কল\s*রিপ্লাই|মিসড\s*কল\s*রিপ্লাই|call\s*reply|callreply)\s*(?:অন|চালু|on|enable)$/iu, { callAutoReplyEnabled: true }, '📞 *Incoming Call Auto-Reply ON* করা হয়েছে।'],
    [/^(?:কল\s*রিপ্লাই|মিসড\s*কল\s*রিপ্লাই|call\s*reply|callreply)\s*(?:অফ|বন্ধ|off|disable)$/iu, { callAutoReplyEnabled: false }, '🔕 *Incoming Call Auto-Reply OFF!* কল শুধু লগ হবে, কোনো অটো-রিপ্লাই যাবে না।'],
    [/^(?:ডিএম\s*কুলডাউন|প্রাইভেট\s*কুলডাউন|dm\s*cooldown|private\s*cooldown)\s*(?:অটো|auto)(?:\s*(?:অন|চালু|on|enable|করো))?$/iu, { dmCooldownAuto: true }, '🧠 *Private DM Cooldown → AUTO (Smart 1s–120s)!* এখন কথার গভীরতা বুঝে ১ সেকেন্ড থেকে ২ মিনিটের মধ্যে অটো টাইমিং ঠিক করবে।'],
    [/^(?:ডিএম\s*কুলডাউন|প্রাইভেট\s*কুলডাউন|dm\s*cooldown|private\s*cooldown)\s*(?:ম্যানুয়াল|manual|অফ|off)$/iu, { dmCooldownAuto: false }, '⏱️ *Private DM Cooldown → Manual Numeric Mode* সেট করা হয়েছে।'],
    [/^(?:গ্রুপ\s*কুলডাউন|group\s*cooldown)\s*(?:অটো|auto)(?:\s*(?:অন|চালু|on|enable|করো))?$/iu, { groupCooldownAuto: true }, '🧠 *Group Cooldown → AUTO (Smart 1s–120s)!* এখন গ্রুপের আড্ডা ও যুক্তির গতি বুঝে ১ সেকেন্ড থেকে ২ মিনিটের মধ্যে টাইমিং ঠিক করবে।'],
    [/^(?:গ্রুপ\s*কুলডাউন|group\s*cooldown)\s*(?:ম্যানুয়াল|manual|অফ|off)$/iu, { groupCooldownAuto: false }, '⏱️ *Group Cooldown → Manual Numeric Mode* সেট করা হয়েছে।'],
    [/^(?:কুলডাউন\s*অটো|অটো\s*কুলডাউন|auto\s*cooldown|cooldown\s*auto)(?:\s*(?:অন|চালু|on|enable|করো))?$/iu, { dmCooldownAuto: true, groupCooldownAuto: true }, '🧠 *DM + Group Cooldown → AUTO (Smart 1s–120s)!* এখন অ্যালগরিদম কথার ধরন বুঝে ১s–১২০s অটো কুলডাউন ও গতি নিয়ন্ত্রণ করবে।'],
    [/^(?:মাইক্রো\s*বার্স্ট|ভাঙা\s*মেসেজ|ছোট\s*বাবল|micro[\s\-]*burst|broken\s*bubbles?)\s*(?:অন|চালু|on|enable)$/iu, { microBurstReplyEnabled: true }, '💬 *Human Micro-Burst Split Bubbles ON!* এখন বট আপনার মতো ২–৪টি ছোট ছোট ভাঙা বাবলে (English+Banglish/Bangla) ন্যাচারালি রিপ্লাই দেবে।'],
    [/^(?:মাইক্রো\s*বার্স্ট|ভাঙা\s*মেসেজ|ছোট\s*বাবল|micro[\s\-]*burst|broken\s*bubbles?)\s*(?:অফ|বন্ধ|off|disable)$/iu, { microBurstReplyEnabled: false }, '📦 *Human Micro-Burst Split Bubbles OFF!* এখন আগের মতো এক মেসেজেই সম্পূর্ণ উত্তর পাঠানো হবে।'],
    [/^(?:র‍্যান্ডম\s*বাবল(?:\s*ডিলে)?|অসম\s*ডিলে|random\s*bubble\s*delay)\s*(?:অন|চালু|on|enable)$/iu, { microBurstRandomizeDelays: true }, '🎲 *Randomized Human Bubble Delays ON!* প্রতিটি বাবল অসম বিরতিতে (যেমন ২s, ৫s, ১০s, ১৫s) যাবে।'],
    [/^(?:র‍্যান্ডম\s*বাবল(?:\s*ডিলে)?|অসম\s*ডিলে|random\s*bubble\s*delay)\s*(?:অফ|বন্ধ|off|disable)$/iu, { microBurstRandomizeDelays: false }, '⏱️ *Uniform Bubble Delays Active!* বাবলগুলো সমান বিরতিতে যাবে।'],
  ];
  for (const [pat, patch, msg] of quickToggleRules) {
    if (pat.test(rawText)) {
      await ctx.updateSystemSettings(patch);
      return { replyText: msg, actionSummary: `Quick toggle: ${JSON.stringify(patch)}`, tokensUsed: 0, nextPendingDraft: null };
    }
  }

  // 6A. Real-Time Directory Scan, Unified ID Lookup & Unsaved Number Save/Long-Chat (0 Tokens!)
  if (
    /^(?:স্ক্যান\s*করো|রিয়েল\s*টাইম\s*স্ক্যান|কন্টাক্ট\s*স্ক্যান|গ্রুপ\s*স্ক্যান|scan\s*(?:contacts?|groups?|directory|now)|sync\s*(?:contacts?|groups?|directory))$/iu.test(lower) &&
    ctx.scanDirectoryNow
  ) {
    const scan = await ctx.scanDirectoryNow();
    return {
      replyText: [
        '📡 *রিয়েল-টাইম কন্টাক্ট ও গ্রুপ স্ক্যান সম্পন্ন!*',
        `• মোট কন্টাক্ট (নাম+ফোন+LID): *${scan.contactsCount}টি*`,
        `• মোট WhatsApp গ্রুপ: *${scan.groupsCount}টি*`,
        `• LID → Phone ম্যাপ: *${scan.lidMappingsCount}টি*`,
      ].join('\n'),
      actionSummary: `Scanned directory (${scan.contactsCount} contacts, ${scan.groupsCount} groups)`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  const lookupMatch = rawText.match(/^(?:আইডি\s*দেখাও|খুঁজো|খোঁজো|সার্চ|whois|find|lookup)\s*[:\-–]\s*(.+)$/iu);
  if (lookupMatch?.[1]?.trim()) {
    const q = lookupMatch[1].trim();
    const adaptiveMatch = ctx.adaptiveEngine?.resolveIdentityQuery(q);
    const dirTargets = extractTargetsFromText(q, ctx.directoryContacts, ctx.knownGroups);
    const grpMatch = findMatchedGroup(q, ctx.knownGroups);
    const lines: string[] = [];
    if (adaptiveMatch) {
      lines.push(
        `• *${adaptiveMatch.name || 'Unknown'}* (${adaptiveMatch.isGroup ? 'GROUP' : 'CONTACT'})`,
        `  ◦ Phone: *${adaptiveMatch.phone ? `+${adaptiveMatch.phone}` : 'Unknown'}*`,
        `  ◦ WhatsApp JID: \`${adaptiveMatch.jid}\``,
        ...(adaptiveMatch.lid ? [`  ◦ LID: \`${adaptiveMatch.lid}\``] : [])
      );
    } else if (dirTargets.length > 0) {
      for (const t of dirTargets.slice(0, 3)) {
        lines.push(
          `• *${t.name}*`,
          `  ◦ Phone: *${t.phone ? `+${t.phone}` : 'Unknown'}*`,
          `  ◦ WhatsApp JID: \`${t.jid}\``,
          ...(t.lid ? [`  ◦ LID: \`${t.lid}\``] : [])
        );
      }
    }
    if (grpMatch) {
      lines.push(
        `• গ্রুপ: *${grpMatch.name}*`,
        `  ◦ Group JID: \`${grpMatch.jid}\``,
        `  ◦ সদস্য: *${grpMatch.members?.length || 0} জন*`
      );
    }
    return {
      replyText:
        lines.length > 0
          ? `🔎 *"${q}"-এর ইউনিফায়েড WhatsApp পরিচয়:*\n${lines.join('\n')}`
          : `🔍 "${q}" নামে কোনো কন্টাক্ট, ফোন, LID বা গ্রুপ পাওয়া যায়নি। চাইলে *স্ক্যান করো* লিখে রিয়েল-টাইম স্ক্যান চালাতে পারেন।`,
      actionSummary: `Unified lookup for "${q}"`,
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 6A-0. Multi-Number Client Bot Management directly from Self-Chat (Pair / List / Remove / Suspend / Resume)
  if (ctx.manageClientBot) {
    if (/^(?:ক্লায়েন্ট\s*লিস্ট|ক্লায়েন্ট\s*লিস্ট|ক্লায়েন্ট\s*নাম্বার|client\s*(?:list|bots?)|connected\s*numbers?)$/iu.test(lower)) {
      const res = await ctx.manageClientBot({ action: 'list' });
      return {
        replyText: res.message,
        actionSummary: 'Listed Client Bot Numbers',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const asciiForPair = banglaDigitsToAscii(rawText);
    const phoneMatchForClient = asciiForPair.match(/(?:\+?88)?01[3-9]\d{8}|\b8801[3-9]\d{8}\b|\b\d{10,15}\b/);
    const wantsPairClient =
      Boolean(phoneMatchForClient) &&
      /(?:কানেক্ট|পেয়ার|পেয়ার|যুক্ত\s*করো?|অ্যাড\s*করো?|বট\s*বানা|ক্লায়েন্ট|ক্লায়েন্ট|pair|connect\s*(?:number|bot|client)|add\s*client)/iu.test(
        lower
      ) &&
      !/(?:সেভ|save\s*contact|লং\s*চ্যাট)/iu.test(lower);
    if (wantsPairClient && phoneMatchForClient) {
      const nameHit = rawText.match(/(?:নামে|নাম|name)\s*[:\-–]?\s*([a-zA-Z\u0980-\u09FF0-9\s._-]{2,40})/iu);
      const res = await ctx.manageClientBot({
        action: 'add_pair',
        phone: phoneMatchForClient[0],
        name: nameHit?.[1]?.trim() || undefined,
      });
      return {
        replyText: res.message,
        actionSummary: `Paired Client Number (${phoneMatchForClient[0]})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const wantsRemoveClient =
      Boolean(phoneMatchForClient) &&
      /(?:রিমুভ|ডিলিট|ডিলেট|মুছে|বাদ\s*দাও|remove|delete|unbind|unlink)/iu.test(lower);
    if (wantsRemoveClient && phoneMatchForClient) {
      const res = await ctx.manageClientBot({ action: 'remove', phone: phoneMatchForClient[0] });
      return {
        replyText: res.message,
        actionSummary: `Removed Client Number (${phoneMatchForClient[0]})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const wantsSuspendClient =
      Boolean(phoneMatchForClient) && /(?:সাসপেন্ড|বন্ধ\s*কর|পজ|suspend|pause\s*client)/iu.test(lower);
    if (wantsSuspendClient && phoneMatchForClient) {
      const res = await ctx.manageClientBot({ action: 'suspend', phone: phoneMatchForClient[0] });
      return {
        replyText: res.message,
        actionSummary: `Suspended Client Number (${phoneMatchForClient[0]})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const wantsResumeClient =
      Boolean(phoneMatchForClient) && /(?:চালু\s*কর|অ্যাক্টিভ|resume\s*client|activate\s*client)/iu.test(lower);
    if (wantsResumeClient && phoneMatchForClient) {
      const res = await ctx.manageClientBot({ action: 'resume', phone: phoneMatchForClient[0] });
      return {
        replyText: res.message,
        actionSummary: `Resumed Client Number (${phoneMatchForClient[0]})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // 6A-1. Instant 0-Token All-Groups Moderation Toggles ("সব গ্রুপে স্টিকার মোড অন করে দাও" / "অল গ্রুপ অ্যান্টি-লিঙ্ক অফ")
  if (ctx.groupModerationAction && isAllGroupsTarget(rawText)) {
    const wantsOn = /(?:অন|চালু|\bon\b|enable)/iu.test(lower);
    const wantsOff = /(?:অফ|বন্ধ|\boff\b|disable)/iu.test(lower);
    if (wantsOn || wantsOff) {
      let allAction: GroupModActionType | null = null;
      if (/(?:স্টিকার|sticker)/iu.test(lower)) {
        allAction = wantsOff && !wantsOn ? 'antisticker_off' : 'antisticker_on';
      } else if (/(?:লিঙ্ক|লিংক|link)/iu.test(lower)) {
        allAction = wantsOff && !wantsOn ? 'antilink_off' : 'antilink_on';
      } else if (/(?:ব্যাড\s*ওয়ার্ড|খারাপ\s*শব্দ|গালি|bad\s*word)/iu.test(lower)) {
        allAction = wantsOff && !wantsOn ? 'antibad_off' : 'antibad_on';
      } else if (/(?:গ্রুপ\s*এআই|group\s*ai|groupai)/iu.test(lower)) {
        allAction = wantsOff && !wantsOn ? 'groupai_off' : 'groupai_on';
      }
      if (allAction) {
        const res = await ctx.groupModerationAction({
          action: allAction,
          groupJid: '__all__',
          groupName: 'সব গ্রুপ (All Groups)',
        });
        return {
          replyText: res.message,
          actionSummary: `All-Groups Mod (${allAction})`,
          tokensUsed: 0,
          nextPendingDraft: null,
        };
      }
    }
  }

  // Save unsaved number & optional long-chat shortcut ("সেভ: 017... রহিম" or "017... কে রহিম নামে সেভ করো")
  if (ctx.saveAndStartContact) {
    const saveColonMatch = asciiLower.match(/^(?:সেভ\s*করো|সেভ|save)\s*[:\-–]\s*(.+)$/iu);
    const saveNaturalMatch = banglaDigitsToAscii(rawText).match(/(?:\+?88)?0?1[3-9]\d{8}|(?:\+?8801[3-9]\d{8})/);
    const wantsSaveOrLongChat =
      Boolean(saveColonMatch) ||
      (/(?:সেভ|save)/iu.test(lower) && Boolean(saveNaturalMatch)) ||
      (/(?:লং\s*(?:টাইম\s*)?চ্যাট|দীর্ঘ\s*কথা|গল্প\s*করো|long[\s\-]*chat|long[\s\-]*engage)/iu.test(lower) &&
        Boolean(saveNaturalMatch));
    if (wantsSaveOrLongChat) {
      const asciiFull = banglaDigitsToAscii(rawText);
      const phoneHit = asciiFull.match(/(?:\+?88)?01[3-9]\d{8}|\b8801[3-9]\d{8}\b|\b\d{10,15}\b/);
      if (phoneHit) {
        const wantLongChat = /(?:লং|দীর্ঘ|গল্প|চ্যাট\s*কর|long|engage)/iu.test(lower);
        const namedMatch = rawText.match(/(?:নামে|name)\s*[:\-–]?\s*([a-zA-Z\u0980-\u09FF\s._-]{2,35}?)(?:\s+(?:সেভ|লিখে|দিয়ে|সাথে|করো|$))/iu);
        let guessedName = namedMatch?.[1]?.trim() || '';
        if (!guessedName && saveColonMatch?.[1]) {
          const stripped = saveColonMatch[1].replace(phoneHit[0], '').replace(/(?:লং\s*চ্যাট|long\s*chat|সেভ|save)/gi, '').trim();
          if (stripped.length >= 2) guessedName = stripped;
        }
        const res = await ctx.saveAndStartContact({
          phoneOrQuery: phoneHit[0],
          name: guessedName || undefined,
          startLongChat: wantLongChat,
        });
        return {
          replyText: res.message,
          actionSummary: `Saved contact ${res.phone}${res.startedLongChat ? ' + long_engage' : ''}`,
          tokensUsed: 0,
          nextPendingDraft: null,
        };
      }
    }
  }

  // 6B. Adaptive Self-Learning Status, Audit Logs & Explicit Coaching Rules (0 Tokens!)
  if (ctx.adaptiveEngine) {
    if (/^(?:লার্নিং\s*স্ট্যাটাস|ব্রেইন\s*স্ট্যাটাস|learning\s*status|style\s*status|brain\s*status)$/iu.test(lower)) {
      return {
        replyText: ctx.adaptiveEngine.buildCompactStatusSummaryForSelfChat(),
        actionSummary: 'Displayed Adaptive Learning Status',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    if (/^(?:অডিট\s*লগ|ডিসিশন\s*লগ|audit\s*logs?|decision\s*logs?)$/iu.test(lower)) {
      const logs = ctx.adaptiveEngine.getAuditLogs(8);
      return {
        replyText:
          logs.length === 0
            ? '📋 এখনো কোনো ডিসিশন অডিট লগ নেই।'
            : `📋 *সর্বশেষ ডিসিশন অডিট লগ (${logs.length}টি):*\n` +
              logs
                .map(
                  (l) =>
                    `• [${l.channel.toUpperCase()}] *${l.label}* | ${l.providerUsed} (${l.latencyMs}ms) | Conf *${l.confidenceScore}%* · SLA *${l.slaScore}* | ${l.stateBefore}→${l.stateAfter} | *${l.outcome}*`
                )
                .join('\n'),
        actionSummary: `Listed ${logs.length} Decision Audit Logs`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    const coachMatch = rawText.match(/^(?:শেখো|শিখে\s*রাখো|নিয়ম\s*শেখো|নিয়ম\s*শেখো|এভাবে\s*বলো|মনে\s*রেখো|learn|coach)\s*[:\-–]\s*(.+)$/iu);
    if (coachMatch && coachMatch[1].trim().length >= 3) {
      const ruleText = coachMatch[1].trim();
      ctx.adaptiveEngine.addCorrectionRule({
        scope: 'global',
        source: 'self_chat_explicit',
        badExample: '',
        preferredStyle: ruleText,
      });
      return {
        replyText: `🧠 *নতুন স্টাইল নিয়ম শিখে রাখলাম!*\n• "${ruleText}"\nএখন থেকে চ্যাটিংয়ে এই ধরনটা অনুসরণ করব।`,
        actionSummary: 'Learned Explicit Style Coaching Rule',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    // Per-contact pronoun coaching (e.g. "রফিকের সাথে তুই করে বলবে" / "আব্বুকে আপনি করে বলো")
    const pronounMatch = rawText.match(/^(.{2,35}?)(?:এর\s*সাথে|র\s*সাথে|কে|এর\s*সঙ্গে)\s+(তুই|তুমি|আপনি)\s*(?:করে|বলে)?\s*(?:বলবে|বলবি|বলো|কথা\s*বলবে|কথা\s*বলবি|কথা\s*বলো)/iu);
    if (pronounMatch) {
      const targetQuery = pronounMatch[1].trim().toLowerCase();
      const rawPron = pronounMatch[2];
      const pronCode = rawPron === 'তুই' ? 'tui' : rawPron === 'তুমি' ? 'tumi' : 'apni';
      const match = ctx.directoryContacts.find(
        (c) =>
          c.name.toLowerCase().includes(targetQuery) ||
          targetQuery.includes(c.name.toLowerCase()) ||
          c.phone.endsWith(targetQuery.replace(/\D/g, '') || '__none__')
      );
      if (match) {
        ctx.adaptiveEngine.setContactPersonaOverride({
          contactJid: match.jid,
          displayName: match.name,
          preferredPronoun: pronCode,
        });
        return {
          replyText: `🤝 *সম্পর্কের সম্বোধন সেট হয়েছে!*\nএখন থেকে *${match.name}*-এর সাথে সবসময় *"${rawPron}"* করে কথা বলব (১০০% কনফিডেন্স)।`,
          actionSummary: `Set pronoun=${pronCode} for ${match.name}`,
          tokensUsed: 0,
          nextPendingDraft: null,
        };
      }
      ctx.adaptiveEngine.addCorrectionRule({
        scope: 'global',
        source: 'self_chat_explicit',
        badExample: '',
        preferredStyle: `${pronounMatch[1].trim()} এর সাথে সবসময় "${rawPron}" করে কথা বলবে।`,
      });
      return {
        replyText: `🧠 *${pronounMatch[1].trim()}*-এর জন্য *"${rawPron}"* সম্বোধনের নিয়মটি স্টাইল মেমোরিতে সেভ করেছি (কন্টাক্ট ডিরেক্টরিতে নাম পাওয়া না যাওয়ায় গ্লোবাল কোচিং রুল হিসেবে সংরক্ষিত)।`,
        actionSummary: `Saved pronoun coaching rule (${pronCode})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    // Safe confirmation-guarded reset command ("লার্নিং রিসেট" / "reset learning")
    if (/^(?:লার্নিং\s*রিসেট|স্টাইল\s*রিসেট|reset\s*learning)$/iu.test(lower)) {
      return {
        replyText:
          '⚠️ *আপনি কি নিশ্চিত?* এতে আপনার সব শেখা স্টাইল, কন্টাক্ট পার্সোনা কার্ড ও কারেকশন রুল মুছে যাবে।\nনিশ্চিত করতে লিখুন: *লার্নিং রিসেট কনফার্ম*',
        actionSummary: 'Asked confirmation before resetting learning memory',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    if (/^(?:লার্নিং\s*রিসেট\s*কনফার্ম|confirm\s*reset\s*learning)$/iu.test(lower)) {
      const msg = ctx.adaptiveEngine.resetLearningProfile();
      return {
        replyText: `♻️ ${msg}`,
        actionSummary: 'Reset Adaptive Learning Profile',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // 6C. 4-Layer Cognitive Memory, Daily Briefing & Background Reflection Commands (0 Tokens!)
  if (/^(?:আজকের\s*রিপোর্ট|দৈনিক\s*ব্রিফিং|ব্রিফিং|পেন্ডিং\s*কী|briefing|daily\s*briefing|daily\s*report|pending)$/iu.test(lower)) {
    if (ctx.getDailyBriefing) {
      return {
        replyText: ctx.getDailyBriefing(),
        actionSummary: 'Displayed Daily Owner Briefing',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    const openEps = ctx.cognitiveEngine ? ctx.cognitiveEngine.listOpenEpisodesGlobal(5) : [];
    const pendingScheds = ctx.realtimeHub?.listScheduledMessages(false) || [];
    const lines = [
      '📋 *WaNexus Daily Owner Briefing (0 টোকেন)*',
      `• WhatsApp: *${ctx.botStatus}* | আজকের রিপ্লাই: *${ctx.dailyStats.count}/${ctx.dailyStats.limit}* | টেকওভার পজ: *${ctx.activeTakeovers.length}টি*`,
      `• আনরিড ইনবক্স নোট: *${ctx.unreadNotes.length}টি* | পেন্ডিং শিডিউল: *${pendingScheds.length}টি*`,
    ];
    if (openEps.length > 0) {
      lines.push('', `📌 *ওপেন কগনিটিভ এপিসোড (${openEps.length}টি):*`);
      for (const ep of openEps) {
        lines.push(`• [${ep.category}${ep.amountHint ? ` · ${ep.amountHint}` : ''}] *${ep.contactName}*: ${ep.summary.slice(0, 90)} (ID: \`${ep.id}\`)`);
      }
    } else {
      lines.push('• কোনো ওপেন কগনিটিভ এপিসোড (ধার/অভিযোগ/মিটিং) পেন্ডিং নেই।');
    }
    return {
      replyText: lines.join('\n'),
      actionSummary: 'Displayed Fallback Daily Owner Briefing',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  if (ctx.cognitiveEngine) {
    if (/^(?:মেমোরি\s*স্ট্যাটাস|কগনিটিভ\s*স্ট্যাটাস|memory\s*status|cognitive\s*status)$/iu.test(lower)) {
      return {
        replyText: ctx.cognitiveEngine.buildCompactStatusSummaryForSelfChat(),
        actionSummary: 'Displayed Cognitive Memory Status',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const memLookupMatch = rawText.match(
      /^(?:মেমোরি\s*দেখাও|ফ্যাক্ট\s*দেখাও|স্মৃতি\s*দেখাও|memory\s*of|facts?\s*of)\s*[:\-–]?\s*(.+)$/iu
    );
    if (memLookupMatch?.[1]?.trim()) {
      const q = memLookupMatch[1].trim();
      const qLower = q.toLowerCase();
      const qDigits = q.replace(/\D/g, '');
      const dirHit = ctx.directoryContacts.find(
        (c) =>
          c.name.toLowerCase().includes(qLower) ||
          qLower.includes(c.name.toLowerCase()) ||
          (qDigits.length >= 4 && c.phone.endsWith(qDigits))
      );
      const memHit = !dirHit
        ? ctx.recentMemories.find(
            (m) =>
              m.contactName.toLowerCase().includes(qLower) ||
              (qDigits.length >= 4 && m.contactJid.replace(/\D/g, '').includes(qDigits))
          )
        : undefined;
      const trackedHit =
        !dirHit && !memHit
          ? ctx.cognitiveEngine.listTrackedContactSnapshots(60).find(
              (t) =>
                t.contactName.toLowerCase().includes(qLower) ||
                (qDigits.length >= 4 && t.contactJid.replace(/\D/g, '').includes(qDigits))
            )
          : undefined;

      const resolvedJid =
        dirHit?.jid ||
        memHit?.contactJid ||
        trackedHit?.contactJid ||
        (qDigits.length >= 8 ? `${normalizePhoneForWa(qDigits)}@s.whatsapp.net` : '');
      const resolvedLabel = dirHit?.name || memHit?.contactName || trackedHit?.contactName || q;

      if (!resolvedJid) {
        return {
          replyText: `🔍 "${q}" নামে কোনো পরিচিত কন্টাক্ট বা ট্র্যাকড মেমোরি পাওয়া যায়নি। পুরো নাম বা ফোন নাম্বার দিয়ে চেষ্টা করুন।`,
          actionSummary: 'Cognitive Contact Memory Not Found',
          tokensUsed: 0,
          nextPendingDraft: null,
        };
      }

      const snap = ctx.cognitiveEngine.getContactMemorySnapshot(resolvedJid);
      const card = ctx.adaptiveEngine?.getContactCard(resolvedJid);
      const lines = [`🧬 *${resolvedLabel}-এর কগনিটিভ মেমোরি (০ টোকেন)*`];
      if (card) {
        lines.push(
          `• সম্পর্ক/সম্বোধন: *${card.relationshipTier}* | *${card.preferredPronoun}* (Conf: ${card.pronounConfidence}%)`
        );
      }
      if (snap.activeFacts.length > 0) {
        lines.push(
          '• সক্রিয় ফ্যাক্টস: ' +
            snap.activeFacts
              .slice(0, 6)
              .map((f) => `*${f.factKey}*: ${f.factValue}`)
              .join(' | ')
        );
      } else {
        lines.push('• সক্রিয় টেম্পোরাল ফ্যাক্ট এখনো সংরক্ষিত নেই।');
      }
      const openEps = snap.episodes.filter((e) => e.status === 'open');
      if (openEps.length > 0) {
        lines.push(`• ওপেন এপিসোড (${openEps.length}টি):`);
        for (const ep of openEps.slice(0, 5)) {
          lines.push(
            `  ◦ [${ep.occurredAt.slice(0, 10)} · ${ep.category}${ep.amountHint ? ` · ${ep.amountHint}` : ''}] ${ep.summary.slice(0, 100)} (ID: \`${ep.id}\`)`
          );
        }
      } else {
        lines.push('• কোনো ওপেন এপিসোড পেন্ডিং নেই।');
      }
      return {
        replyText: lines.join('\n'),
        actionSummary: `Inspected Cognitive Memory (${resolvedLabel})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    const resolveMatch = rawText.match(
      /^(?:হিসাব\s*ক্লিয়ার|রিজলভ|সমাধান|resolve\s*episode)\s*[:\-–]?\s*(.+)$/iu
    );
    if (resolveMatch?.[1]?.trim()) {
      const target = resolveMatch[1].trim();
      const res = ctx.cognitiveEngine.resolveEpisodesForQuery(target);
      return {
        replyText:
          res.resolvedCount > 0
            ? `✅ *"${target}"*-এর *${res.resolvedCount}টি* ওপেন এপিসোড Resolved হিসেবে মার্ক করা হয়েছে (${res.matchedLabels.join(', ')})।`
            : `ℹ️ "${target}" সম্পর্কিত কোনো ওপেন এপিসোড পাওয়া যায়নি।`,
        actionSummary: `Resolved ${res.resolvedCount} cognitive episode(s)`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }

    if (/^(?:রিফ্লেকশন\s*চালাও|রিফ্লেক্ট\s*করো|run\s*reflection|reflect\s*now)$/iu.test(lower)) {
      const r = ctx.runReflectionSweepNow
        ? ctx.runReflectionSweepNow()
        : ctx.cognitiveEngine.runReflectionSweep(
            ctx.recentMemories.map((m) => ({
              contactJid: m.contactJid,
              contactName: m.contactName,
              turns: m.turns || [],
            }))
          );
      return {
        replyText: [
          '🧬 *কগনিটিভ রিফ্লেকশন সম্পন্ন (০ টোকেন)*',
          `• স্ক্যানড চ্যাট: *${r.scannedChats}টি*`,
          `• নতুন এপিসোড: *${r.episodesAdded}টি*`,
          `• আপডেটেড ফ্যাক্টস: *${r.factsUpdated}টি*`,
        ].join('\n'),
        actionSummary: `Reflection sweep: ${r.scannedChats} chats, ${r.episodesAdded} episodes, ${r.factsUpdated} facts`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // 6D. Conversational Knock & Goal-Pursuit Missions Quick Management (0 Tokens!)
  if (ctx.manageChatMissions) {
    if (/^(?:মিশন\s*(?:লিস্ট|দেখাও|স্ট্যাটাস|সব)|missions?|active\s*missions?|list\s*missions?)$/iu.test(lower)) {
      const mRes = await ctx.manageChatMissions({ action: 'list' });
      return {
        replyText: mRes.message,
        actionSummary: 'Listed Conversational Missions',
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
    const pauseMissionMatch = rawText.match(/^(?:মিশন\s*পজ|মিশন\s*থামাও|pause\s*mission)\s*[:\-–]?\s*(.+)$/iu);
    if (pauseMissionMatch?.[1]?.trim()) {
      const mRes = await ctx.manageChatMissions({ action: 'pause', missionIdOrTarget: pauseMissionMatch[1].trim() });
      return { replyText: mRes.message, actionSummary: 'Paused Conversational Mission', tokensUsed: 0, nextPendingDraft: null };
    }
    const resumeMissionMatch = rawText.match(/^(?:মিশন\s*রিজিউম|মিশন\s*চালু|resume\s*mission)\s*[:\-–]?\s*(.+)$/iu);
    if (resumeMissionMatch?.[1]?.trim()) {
      const mRes = await ctx.manageChatMissions({ action: 'resume', missionIdOrTarget: resumeMissionMatch[1].trim() });
      return { replyText: mRes.message, actionSummary: 'Resumed Conversational Mission', tokensUsed: 0, nextPendingDraft: null };
    }
    const completeMissionMatch = rawText.match(
      /^(?:মিশন\s*(?:বন্ধ|শেষ|কমপ্লিট|সম্পন্ন)|(?:complete|stop|end)\s*mission)\s*[:\-–]?\s*(.+)$/iu
    );
    if (completeMissionMatch?.[1]?.trim()) {
      const mRes = await ctx.manageChatMissions({ action: 'complete', missionIdOrTarget: completeMissionMatch[1].trim() });
      return { replyText: mRes.message, actionSummary: 'Completed Conversational Mission', tokensUsed: 0, nextPendingDraft: null };
    }
    const delMissionMatch = rawText.match(/^(?:মিশন\s*(?:ডিলিট|মুছে\s*ফেলো)|delete\s*mission)\s*[:\-–]?\s*(.+)$/iu);
    if (delMissionMatch?.[1]?.trim()) {
      const mRes = await ctx.manageChatMissions({ action: 'delete', missionIdOrTarget: delMissionMatch[1].trim() });
      return { replyText: mRes.message, actionSummary: 'Deleted Conversational Mission', tokensUsed: 0, nextPendingDraft: null };
    }
  }

  // 7. AI-First Natural Conversation & Action Planning Brain (NO static help-menu trap!)
  if (ctx.aiInvoke) {
    const cfg = ctx.botConfig;
    // Strip trailing duplicate if server appended the current turn to selfChatHistory before invoking
    const priorHistory = [...ctx.selfChatHistory];
    const lastEntry = priorHistory[priorHistory.length - 1];
    if (lastEntry && lastEntry.role === 'owner' && lastEntry.text.trim() === rawText.trim()) {
      priorHistory.pop();
    }
    const historyLines = priorHistory
      .slice(-24)
      .map((t) => {
        const hhmm = t.timestamp ? t.timestamp.slice(11, 16) : '';
        const actionTag = t.actionSummary ? ` [${t.actionSummary}]` : '';
        return `[${hhmm}] ${t.role === 'owner' ? 'Owner' : 'Assistant'}${actionTag}: ${t.text.slice(0, 450)}`;
      })
      .join('\n');
    const knownGroupsList = ctx.knownGroups.slice(0, 25).map((g) => `${g.name} [${g.jid}]`).join(', ') || 'none';
    const knownContactsList = ctx.directoryContacts
      .filter((c) => !isGenericLabel(c.name) || Boolean(c.phone))
      .slice(0, 45)
      .map((c) => `${c.name || '+' + c.phone}(+${c.phone}${c.lid ? `, LID:${c.lid.split('@')[0]}` : ''}${c.saved ? ', saved' : ''})`)
      .join(', ') || 'none';
    const recentMemLines = ctx.recentMemories
      .slice(0, 12)
      .map((m) => `• ${m.contactName} (${m.contactJid}): ${(m.lastSummary || m.turns.slice(-1)[0]?.text || '').slice(0, 120)}`)
      .join('\n') || 'none';
    const realtimeSummary = ctx.realtimeHub?.buildRealtimeSummaryForAi(rawText, 16) || 'none';
    const channelsSummary = ctx.realtimeHub?.buildChannelsSummaryForAi(12) || 'none';
    const vaultSummary = ctx.realtimeHub
      ?.searchMediaVault(rawText, 8)
      .map((v) => `[${v.mediaKind}] ${v.senderName}: ${(v.captionOrTranscript || v.summary).slice(0, 90)}`)
      .join(' | ') || 'none';
    const mediaLine = ctx.mediaInsight?.isMedia
      ? `ATTACHED MEDIA IN SELF-CHAT: kind=${ctx.mediaInsight.kind}, scene=${ctx.mediaInsight.banglaSceneLabel}, caption="${ctx.mediaInsight.caption || ''}", summary="${ctx.mediaInsight.compactContextLine}"`
      : '';

    const pendingApprovalsList = ctx.getPendingApprovals
      ? ctx.getPendingApprovals().filter((a) => a.status === 'pending')
      : [];
    const pendingApprovalsLine =
      pendingApprovalsList.length > 0
        ? pendingApprovalsList
            .slice(0, 6)
            .map((a) => `${a.id} -> ${a.contactName}: "${a.draftText.slice(0, 60)}"`)
            .join(' | ')
        : 'none';
    const clientBotsLine =
      ctx.clientBotsSummary && ctx.clientBotsSummary.length > 0
        ? ctx.clientBotsSummary
            .slice(0, 10)
            .map(
              (b) =>
                `${b.clientName} (+${b.phoneNumber || 'unpaired'}, ${b.status}${b.ownerLocked ? ', OWNER_LOCKED' : ''}${b.deviceMemoryOnly ? ', LOCAL_MEM' : ''})`
            )
            .join(' | ')
        : 'none';
    const cfgExt = cfg as AssistantConfigFields & { antilinkGroups?: Record<string, boolean> };
    const realtimeAntiStickerAll = ctx.realtimeHub?.getStatusSnapshot().antiStickerAllGroups === true;
    const realtimeAntiBadAll = ctx.realtimeHub?.getStatusSnapshot().antiBadWordAllGroups === true;
    const antiLinkAll = cfgExt.antilinkGroups?.['__all__'] === true;

    const activeMissionsLine =
      ctx.chatMissionsSummary && ctx.chatMissionsSummary.length > 0
        ? ctx.chatMissionsSummary
            .slice(0, 8)
            .map(
              (m) =>
                `${m.id} [${m.status}/${m.scope}/${m.archetype}] -> ${m.targetName}${m.targetPhone ? ` (+${m.targetPhone})` : ''}: "${m.goal.slice(0, 70)}" (replies:${m.targetRepliesCount}, bot:${m.botTurnsCount}, warmLeads:${m.warmLeadsCount})`
            )
            .join(' | ')
        : 'none';

    const systemInstruction = [
      `You are WaNexus — ${cfg.ownerName || 'Sir'}'s personal Executive AI Control & Physical Action Copilot running 24/7 inside WhatsApp Self-Chat ("Message yourself").`,
      `Answer warmly, smartly, naturally, and concisely in Bengali (or Banglish/English matching the owner's style).`,
      `WHY THIS SYSTEM EXISTS (DYNAMIC LIQUID ENGINE): Inside this owner Self-Chat, you give ${cfg.ownerName || 'Sir'} 100% live control over WhatsApp (DMs, Group plain messages, Group Moderation, Mentions, Stories, Channels, Contacts/LID, Schedules, Multi-Number Client Pairing/Removal, Real-Time Phone SMS/Contact Search, plus Conversational Pre-Scan Knock & Multi-Turn Goal-Pursuit Missions) + Dynamic Liquid Engine tools (Chrome browser tasks, web search, URL lead extraction, email outreach, AI image generation, API checks, rollback) via actionType="delegate_liquid_engine". Meanwhile, live replies to OTHER contacts remain strictly WhatsApp-only.`,
      `SELF-CHAT MEMORY & CONTINUITY RULE (CRITICAL): Read ALL turns in "SELF-CHAT HISTORY" carefully, BUT NEVER falsely re-execute an old failed message when the owner is asking a conversational question now (e.g. "তুমি কি বুঝতে পারতেছ?" -> actionType="chat")!`,
      `APPROVAL CARD & APPROVAL GATE RULE (CRITICAL): This app has a real "WhatsApp Approval Card + 1-Tap Poll" system controlled by agentRequireApproval (${Boolean(cfg.agentRequireApproval)}). When agentRequireApproval is ON, risky/outbound actions pause and send an interactive Approval Card + Poll (ID: apr_...) to Self-Chat; the owner can tap Approve/Reject, react 👍/👎, swipe-reply "হ্যাঁ"/"না", or type "pending" / "approve <id>" / "এজেন্ট অ্যাপ্রুভাল অন/অফ". If the owner asks about "সরাসরি মেসেজ / অ্যাপ্রুভাল / Approval", ALWAYS explain this exact Approval Card & Approval Gate status—NEVER confuse it with Auto-reply or Group AI!`,
      `CRITICAL CONFIRMATION RULE: NEVER ask a fake question like "আমি কি এখন পাঠিয়ে দেব?" inside actionType="chat"! If you want owner confirmation before acting, you MUST set the real actionType ("send_group"|"send_dm"|"group_mod"|"client_bot"|"schedule_wa"|"start_chat_mission"), fill ALL payload fields (dmTarget/groupName/dmMessage/groupAction/missionTarget/missionGoal), AND set needsConfirmation=true with confirmQuestion! Otherwise, for clear explicit requests, set needsConfirmation=false and execute immediately!`,
      `RULES:`,
      `1. Casual Q&A, explaining features, status, or conversational questions -> actionType="chat".`,
      `2. Changing ANY setting/timer/delay/cooldown/bubble-spread/toggle/tone/approvalGate -> actionType="update_settings" with exact settingsPatch keys: autoreply, aiAssistantEnabled, groupAiEnabled, groupAiMode ("smart_blend"|"mention_only"|"active_chat"), dmReactionEnabled, groupReactionEnabled, storyAutoReactEnabled, storyAutoReplyEnabled, storyAutoReadEnabled, humanTypingEnabled, humanAutoPacingEnabled, microBurstReplyEnabled, microBurstSpreadSec (0..120 — spreads 3–4 bubbles across N seconds, default 55), microBurstRandomizeDelays (bool — varied random pauses like 2s, 5s, 10s, 15s vs even pauses), dmCooldownAuto, groupCooldownAuto, burstDebounceEnabled, styleLearningEnabled, smartEscalationEnabled, conditionalVisionEnabled, cognitiveReflectionEnabled, botGuardEnabled, botModerationReplyEnabled, botStaticFallbackEnabled, callAutoReplyEnabled, agentModeEnabled, agentRequireApproval, replyDelayMs (0..120000), cooldownMs (0..3600000), groupCooldownMs (0..3600000), dailyReplyLimit (1..5000), assistantTone ("witty_flirty"|"warm_polite"|"executive_formal"|"sharp_shut_down"), ownerName (string), safeMode (bool), quietHours (bool).`,
      `3. Save an unsaved contact number to phone/directory (NOT connecting a secondary bot) -> actionType="save_contact" with savePhone, saveName, startLongChat, initialMessage.`,
      `4. Add/Pair a new WhatsApp number (especially 8801.../01... to run an isolated Group Controller + Saved Auto-Reply client bot, with client Owner Lock & device-local memory), OR list/remove/suspend/resume client numbers -> actionType="client_bot" with clientAction ("add_pair"|"list"|"remove"|"suspend"|"resume"), clientPhone, clientName.`,
      `5. Live real-time search on phone WhatsApp contacts, groups & archived/synced phone messages (e.g. "017... এর সাথে কী কথা হয়েছে?", "মেসেজে 'টাকা' খুঁজো", "ফোনের রিয়েল-টাইম ডেটা সার্চ করো") -> actionType="realtime_search" with searchQuery and optional searchPhoneOrName.`,
      `6. Refresh contacts & groups live from phone -> actionType="scan_directory".`,
      `7. Send a ONE-OFF plain text message to a PRIVATE contact -> actionType="send_dm" with dmTarget + dmMessage + optional autoContextCraft (true ONLY if owner asked to knock naturally/read history first without giving exact text). Send a ONE-OFF plain text message to a WHATSAPP GROUP -> actionType="send_group" with groupName (from KNOWN GROUPS) + dmMessage!`,
      `8. START A CONVERSATIONAL KNOCK + GOAL-PURSUIT MISSION ("নিজে থেকে নক দিয়ে আগের কথা স্ক্যান করে কথা শুরু করো / প্রতিটা কথার ধরে ধরে উত্তর দাও / ডিল ক্লোজ করো / গার্লফ্রেন্ডের মন ভালো করো / কাউকে ইমপ্রেস করো / গ্রুপ থেকে পজিটিভ মেম্বারদের আমার চ্যানেলে জয়েন করাও"): -> actionType="start_chat_mission" with missionTarget (phone/contact name/group name), missionGoal (exact goal), missionScope ("auto"|"dm"|"group_funnel"), and optional missionChannelUrl!`,
      `9. LIST / PAUSE / RESUME / COMPLETE / DELETE active conversational missions -> actionType="manage_chat_missions" with missionAction ("list"|"pause"|"resume"|"complete"|"delete") and missionIdOrTarget.`,
      `10. Unpause / Resume AI auto-reply on a paused takeover chat & reply to the exact last incoming SMS ("পজ খুলে শেষ মেসেজের উত্তর দাও / রিজিউম করে রিপ্লাই দাও / আনপজ করে কথা বলো") -> actionType="resume_and_reply" with dmTarget (phone or contact name, empty to pick latest paused chat), replyToLastSms (bool, default true), and resumeInstruction (any specific owner instruction for crafting the reply).`,
      `11. Group moderation/settings -> actionType="group_mod" with groupName (use "all" if owner says "সব গ্রুপ" / "অল গ্রুপ" / "all groups"!), groupAction ("kick"|"add"|"promote"|"demote"|"warn"|"resetwarn"|"mute_lock"|"unmute_unlock"|"antilink_on"|"antilink_off"|"antisticker_on"|"antisticker_off"|"antibad_on"|"antibad_off"|"groupai_on"|"groupai_off"|"tagall"|"hidetag"|"group_rule"|"group_summary"), targetMember, extraText.`,
      `12. Schedule/cancel WhatsApp message -> actionType="schedule_wa" / "list_schedules" / "cancel_schedule".`,
      `13. Chrome browser tasks, AI image generation, web search, URL lead extraction, email outreach, API check, undo/rollback, multi-step missions -> actionType="delegate_liquid_engine" with missionGoal.`,
      `14. Output ONLY valid JSON with these fields:`,
      `{"replyText":"...","actionType":"chat|update_settings|save_contact|scan_directory|realtime_search|client_bot|send_dm|send_group|start_chat_mission|manage_chat_missions|resume_and_reply|group_mod|schedule_wa|list_schedules|cancel_schedule|contact_policy|clear_takeovers|run_self_heal|delegate_liquid_engine","missionGoal":"","missionTarget":"","missionScope":"auto","missionChannelUrl":"","missionAction":"list","missionIdOrTarget":"","needsConfirmation":false,"confirmQuestion":"","settingsPatch":{},"savePhone":"","saveName":"","startLongChat":false,"initialMessage":"","searchQuery":"","searchPhoneOrName":"","clientAction":"list","clientPhone":"","clientName":"","dmTarget":"","dmMessage":"","autoContextCraft":false,"replyToLastSms":true,"resumeInstruction":"","groupName":"","groupAction":"","targetMember":"","extraText":"","scheduleTarget":"","scheduleTimeText":"","scheduleMessage":"","cancelScheduleQuery":"","contactPolicyTarget":"","contactPolicyMode":"","contactPolicyNote":""}`,
    ].join('\n');

    const promptContent = [
      `CURRENT SETTINGS:`,
      `botStatus=${ctx.botStatus}, autoreply=${cfg.autoreply}, aiBrain=${cfg.aiAssistantEnabled}, agentMode=${Boolean(cfg.agentModeEnabled)}, agentRequireApproval=${Boolean(cfg.agentRequireApproval)}, pendingApprovalsCount=${pendingApprovalsList.length}, replyDelayMs=${cfg.replyDelayMs || 0}, microBurst=${cfg.microBurstReplyEnabled !== false}, microBurstSpreadSec=${cfg.microBurstSpreadSec ?? 55}, microBurstRandomize=${cfg.microBurstRandomizeDelays !== false}, dmCooldownAuto=${Boolean(cfg.dmCooldownAuto)}, cooldownMs=${cfg.cooldownMs || 0}, groupCooldownAuto=${Boolean(cfg.groupCooldownAuto)}, groupCooldownMs=${cfg.groupCooldownMs || 6000}, dmReact=${cfg.dmReactionEnabled !== false}, groupReact=${cfg.groupReactionEnabled !== false}, storyReact=${cfg.storyAutoReactEnabled !== false}, storyReply=${cfg.storyAutoReplyEnabled !== false}, groupAi=${cfg.groupAiEnabled} (${cfg.groupAiMode || 'smart_blend'}), tone=${cfg.assistantTone}, dailyLimit=${ctx.dailyStats.limit}, todayCount=${ctx.dailyStats.count}, humanTyping=${cfg.humanTypingEnabled}, botGuard=${cfg.botGuardEnabled !== false}, antiLinkAllGroups=${antiLinkAll}, antiStickerAllGroups=${realtimeAntiStickerAll}, antiBadWordAllGroups=${realtimeAntiBadAll}, botStaticFallback=${cfg.botStaticFallbackEnabled !== false}, callAutoReply=${cfg.callAutoReplyEnabled !== false}, safeMode=${ctx.getHarnessSafeMode ? ctx.getHarnessSafeMode() : false}`,
      `PENDING APPROVAL CARDS: ${pendingApprovalsLine}`,
      `ACTIVE CHAT MISSIONS: ${activeMissionsLine}`,
      `CONNECTED CLIENT BOT NUMBERS: ${clientBotsLine}`,
      `KNOWN GROUPS: ${knownGroupsList}`,
      `KNOWN CONTACTS (Name + Phone + LID): ${knownContactsList}`,
      `RECENT CHATS:\n${recentMemLines}`,
      `REALTIME FEED (DM/Group/Story/Channel):\n${realtimeSummary}`,
      `WHATSAPP CHANNELS (Read-Only):\n${channelsSummary}`,
      `MEDIA VAULT: ${vaultSummary}`,
      `UNREAD NOTES: ${ctx.unreadNotes.slice(0, 5).map((n) => `${n.contactName}: ${n.summary}`).join('; ') || 'none'}`,
      `PENDING SCHEDULES: ${ctx.realtimeHub?.listScheduledMessages(false).length || 0}`,
      `SELF-CHAT HISTORY (previous ${Math.min(24, priorHistory.length)} turns — use as context only, do NOT repeat past failed actions unless asked):\n${historyLines || 'none'}`,
      mediaLine,
      `OWNER MESSAGE NOW: "${rawText}"`,
    ]
      .filter(Boolean)
      .join('\n\n');

    const aiRes = await ctx.aiInvoke({ systemInstruction, promptContent });
    if (aiRes.rawText && !aiRes.errorReason) {
      let plan: AiPlannedResponse = {};
      try {
        plan = JSON.parse(extractJsonObject(aiRes.rawText)) as AiPlannedResponse;
      } catch {
        plan = { actionType: 'chat', replyText: aiRes.rawText.trim() };
      }

      const actionType = plan.actionType || 'chat';

      if (actionType === 'update_settings' && plan.settingsPatch && typeof plan.settingsPatch === 'object') {
        const changed = await applySettingsPatchFromAiOrShortcut(ctx, plan.settingsPatch);
        const textOut =
          changed.length > 0
            ? `${plan.replyText ? `${plan.replyText}\n\n` : ''}✅ *আপডেট করা হয়েছে:*\n${changed.map((c) => `• ${c}`).join('\n')}`
            : plan.replyText || 'কোনো নতুন সেটিংস পরিবর্তন পাওয়া যায়নি।';
        return {
          replyText: textOut,
          actionSummary: `AI Config Update (${aiRes.providerUsed}, ${changed.length} field(s))`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'scan_directory' && ctx.scanDirectoryNow) {
        const scan = await ctx.scanDirectoryNow();
        return {
          replyText: [
            plan.replyText ? `${plan.replyText}\n` : '',
            '📡 *রিয়েল-টাইম কন্টাক্ট ও গ্রুপ স্ক্যান সম্পন্ন!*',
            `• কন্টাক্ট: *${scan.contactsCount}টি* · গ্রুপ: *${scan.groupsCount}টি* · LID ম্যাপ: *${scan.lidMappingsCount}টি*`,
          ]
            .filter(Boolean)
            .join('\n'),
          actionSummary: `AI Scanned Directory (${scan.contactsCount} contacts, ${scan.groupsCount} groups)`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'realtime_search' && ctx.searchPhoneRealtime) {
        const searchRes = await ctx.searchPhoneRealtime({
          query: (plan.searchQuery || rawText).trim(),
          phoneOrName: plan.searchPhoneOrName?.trim() || undefined,
        });
        return {
          replyText: plan.replyText && plan.replyText.length > 40 ? `${plan.replyText}\n\n${searchRes.summaryText}` : searchRes.summaryText,
          actionSummary: `AI Real-Time Phone Search (${(plan.searchQuery || rawText).slice(0, 40)})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'client_bot' && ctx.manageClientBot) {
        const act = plan.clientAction || 'list';
        const needsConfirm = Boolean(plan.needsConfirmation) || act === 'remove';
        const payload = {
          clientAction: act,
          phone: plan.clientPhone || plan.dmTarget || '',
          name: plan.clientName || plan.saveName || '',
        };
        if (needsConfirm && act === 'remove') {
          const q =
            plan.confirmQuestion ||
            `⚠️ আপনি কি নিশ্চিতভাবে *${payload.phone || payload.name || 'এই'}* ক্লায়েন্ট নাম্বারটি রিমুভ করতে চান?\n• কনফার্ম করতে লিখুন *"হ্যাঁ"*, বাতিল করতে *"বাতিল"*।`;
          return {
            replyText: q,
            actionSummary: 'AI Requested Confirmation (client_bot remove)',
            tokensUsed: aiRes.tokensUsed,
            nextPendingDraft: {
              kind: 'confirm_action',
              targets: [],
              confirmAction: { actionType: 'client_bot', payload, description: q.slice(0, 120) },
              expiresAt: Date.now() + 5 * 60_000,
            },
          };
        }
        const cbRes = await ctx.manageClientBot({
          action: act,
          phone: payload.phone || undefined,
          name: payload.name || undefined,
        });
        return {
          replyText: cbRes.message,
          actionSummary: `AI Client Bot (${act})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'save_contact' && ctx.saveAndStartContact && (plan.savePhone || plan.dmTarget)) {
        const saved = await ctx.saveAndStartContact({
          phoneOrQuery: (plan.savePhone || plan.dmTarget || '').trim(),
          name: plan.saveName?.trim() || undefined,
          startLongChat: Boolean(plan.startLongChat),
          initialMessage: plan.initialMessage?.trim() || plan.dmMessage?.trim() || undefined,
          note: plan.contactPolicyNote?.trim() || undefined,
        });
        return {
          replyText: plan.replyText ? `${plan.replyText}\n\n${saved.message}` : saved.message,
          actionSummary: `AI Saved Contact (${saved.phone}${saved.startedLongChat ? ', long_engage' : ''})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'clear_takeovers') {
        const n = ctx.clearTakeovers();
        return {
          replyText: `${plan.replyText ? `${plan.replyText}\n` : ''}✅ *${n}টি* টেকওভার পজ ক্লিয়ার করা হয়েছে।`,
          actionSummary: `AI Cleared ${n} takeovers`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'run_self_heal' && ctx.runSelfHealNow) {
        const ev = await ctx.runSelfHealNow();
        return {
          replyText: `🛠️ *সেলফ-হিলিং সম্পন্ন*\n• RAM: *${ev.rssBeforeMb} MB → ${ev.rssAfterMb} MB*\n${ev.actionsTaken.map((a) => `• ${a}`).join('\n')}`,
          actionSummary: `AI Triggered Self-Heal`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'delegate_liquid_engine' && ctx.runAutonomousMission) {
        const goalText = (plan.missionGoal || rawText).trim();
        const mission = await ctx.runAutonomousMission(goalText, isDryRunIntent ? { dryRun: true } : undefined);
        return {
          replyText: mission.finalReport,
          actionSummary: `${isDryRunIntent ? 'Liquid Dry-Run' : 'Liquid Engine'} (${mission.providerUsed}, ${mission.stepsCount} step(s))`,
          tokensUsed: aiRes.tokensUsed + mission.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'list_schedules' && ctx.realtimeHub) {
        const list = ctx.realtimeHub.listScheduledMessages(false);
        return {
          replyText:
            list.length === 0
              ? plan.replyText || '⏰ কোনো পেন্ডিং শিডিউলড মেসেজ নেই।'
              : `⏰ *পেন্ডিং শিডিউল (${list.length}টি):*\n` +
                list
                  .slice(0, 12)
                  .map((s) => `• #${s.id} → *${s.targetName}* (${formatDhakaDateTime(s.scheduledAtMs)}): "${s.messageText.slice(0, 60)}"`)
                  .join('\n'),
          actionSummary: `AI Listed ${list.length} schedules`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'contact_policy' && plan.contactPolicyTarget && plan.contactPolicyMode) {
        const targets = extractTargetsFromText(plan.contactPolicyTarget, ctx.directoryContacts, ctx.knownGroups);
        if (targets.length === 0) {
          return {
            replyText: plan.replyText || `⚠️ "${plan.contactPolicyTarget}" কন্টাক্টটি খুঁজে পাওয়া যায়নি—সঠিক নাম বা নাম্বার বলুন।`,
            actionSummary: 'AI Contact Policy target missing',
            tokensUsed: aiRes.tokensUsed,
            nextPendingDraft: null,
          };
        }
        await ctx.upsertContactPolicies(
          targets.map((t) => ({
            ...t,
            mode: plan.contactPolicyMode as ContactPolicyMode,
            note: plan.contactPolicyNote,
          }))
        );
        return {
          replyText: `✅ *${targets.map((t) => t.name).join(', ')}*-এর জন্য পলিসি সেট করা হয়েছে: *${plan.contactPolicyMode}*।`,
          actionSummary: `AI Contact Policy (${plan.contactPolicyMode})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'manage_chat_missions' && ctx.manageChatMissions) {
        const mRes = await ctx.manageChatMissions({
          action: plan.missionAction || 'list',
          missionIdOrTarget: plan.missionIdOrTarget || plan.missionTarget || undefined,
        });
        return {
          replyText: mRes.message,
          actionSummary: `AI Managed Chat Missions (${plan.missionAction || 'list'})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'start_chat_mission' && ctx.startChatMission) {
        const targetRef = (plan.missionTarget || plan.dmTarget || plan.groupName || '').trim();
        const goalText = (plan.missionGoal || rawText).trim();
        const missionPayload = {
          targetPhoneOrNameOrGroup: targetRef,
          goal: goalText,
          scope: plan.missionScope || 'auto',
          channelUrl: plan.missionChannelUrl?.trim() || undefined,
          autoDmWarmResponders: true,
        };
        const approvalGateHold = Boolean((cfg as { agentRequireApproval?: boolean }).agentRequireApproval);
        if (plan.needsConfirmation || approvalGateHold) {
          if (approvalGateHold && ctx.sendApprovalCard) {
            const cardRes = await ctx.sendApprovalCard({
              targetLabel: targetRef || 'Target Chat',
              draftText: `Mission Goal: ${goalText.slice(0, 180)}`,
              reason: 'Approval Gate ON: Conversational Knock & Goal-Pursuit Mission requires owner approval',
              actionPayload: {
                toolName: 'start_conversational_mission',
                args: missionPayload,
              },
            });
            if (cardRes.ok) {
              return {
                replyText: `🛡️ *মিশন শুরু করার আগে অ্যাপ্রুভাল কার্ড পাঠানো হয়েছে (${cardRes.approvalId || 'pending'})!*\n• টার্গেট: *${targetRef || 'অনির্দিষ্ট'}*\n• লক্ষ্য: _${goalText.slice(0, 140)}_\nঅনুমোদন করতে উপরের কার্ডে *✅ Approve* ট্যাপ করুন অথবা লিখুন *"হ্যাঁ দাও"*।`,
                actionSummary: `Sent Approval Card for Mission (${cardRes.approvalId})`,
                tokensUsed: aiRes.tokensUsed,
                nextPendingDraft: {
                  kind: 'confirm_action',
                  targets: [],
                  confirmAction: {
                    actionType: 'start_chat_mission',
                    payload: missionPayload,
                    description: `Mission: ${targetRef}`,
                  },
                  expiresAt: Date.now() + 5 * 60_000,
                },
              };
            }
          }
          const q =
            plan.confirmQuestion ||
            `⚠️ আপনি কি নিশ্চিতভাবে *${targetRef || 'এই চ্যাটে'}*-এ প্রি-স্ক্যান করে নক ও কনভার্সেশনাল মিশন শুরু করতে চান?\n• লক্ষ্য: _${goalText.slice(0, 140)}_\n• কনফার্ম করতে লিখুন *"হ্যাঁ দাও"*, বাতিল করতে *"বাতিল"*।`;
          return {
            replyText: q,
            actionSummary: 'AI Requested Confirmation (start_chat_mission)',
            tokensUsed: aiRes.tokensUsed,
            nextPendingDraft: {
              kind: 'confirm_action',
              targets: [],
              confirmAction: {
                actionType: 'start_chat_mission',
                payload: missionPayload,
                description: `Mission: ${targetRef}`,
              },
              expiresAt: Date.now() + 5 * 60_000,
            },
          };
        }

        const startRes = await ctx.startChatMission(missionPayload);
        return {
          replyText: startRes.message,
          actionSummary: `AI Started Chat Mission (${targetRef})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (actionType === 'resume_and_reply' && ctx.resumeAndReplyChat) {
        const targetRef = (plan.dmTarget || plan.missionTarget || '').trim();
        const instr = (plan.resumeInstruction || rawText).trim();
        const wantsReply = plan.replyToLastSms !== false;
        const approvalGateHold =
          Boolean((cfg as { agentRequireApproval?: boolean }).agentRequireApproval) && wantsReply;

        if (approvalGateHold && ctx.sendApprovalCard) {
          const preview = await ctx.resumeAndReplyChat({
            targetPhoneOrName: targetRef || undefined,
            instruction: instr,
            replyToLastSms: true,
            dryRun: true,
          });
          if (!preview.ok) {
            return {
              replyText: preview.message,
              actionSummary: 'AI Resume & Reply Preview Failed',
              tokensUsed: aiRes.tokensUsed,
              nextPendingDraft: null,
            };
          }
          const resumePayload = {
            targetPhoneOrName: preview.targetJid || targetRef || undefined,
            instruction: instr,
            replyToLastSms: true,
          };
          const cardRes = await ctx.sendApprovalCard({
            targetLabel: preview.targetLabel,
            draftText: preview.replyPreview || preview.message,
            reason: `Unpause chat & reply to last SMS${preview.lastIncomingSms ? ` ("${preview.lastIncomingSms.slice(0, 60)}")` : ''}`,
            actionPayload: {
              toolName: 'resume_and_reply_chat',
              args: resumePayload,
            },
          });
          if (cardRes.ok) {
            return {
              replyText: `🛡️ *আনপজ ও শেষ মেসেজের উত্তর পাঠাতে অ্যাপ্রুভাল কার্ড পাঠানো হয়েছে (${cardRes.approvalId || 'pending'})!*\n• টার্গেট: *${preview.targetLabel}*\n${preview.lastIncomingSms ? `• শেষ ইনকামিং SMS: _"${preview.lastIncomingSms.slice(0, 120)}"_\n` : ''}• প্রস্তাবিত রিপ্লাই: _"${(preview.replyPreview || '').slice(0, 180)}"_\nঅনুমোদন করতে উপরের কার্ডে *✅ Approve* ট্যাপ করুন অথবা লিখুন *"হ্যাঁ দাও"*।`,
              actionSummary: `Sent Approval Card for Resume & Reply (${preview.targetLabel})`,
              tokensUsed: aiRes.tokensUsed,
              nextPendingDraft: {
                kind: 'confirm_action',
                targets: [],
                confirmAction: {
                  actionType: 'resume_and_reply',
                  payload: resumePayload,
                  description: `Resume & Reply -> ${preview.targetLabel}`,
                },
                expiresAt: Date.now() + 5 * 60_000,
              },
            };
          }
        }

        const r = await ctx.resumeAndReplyChat({
          targetPhoneOrName: targetRef || undefined,
          instruction: instr,
          replyToLastSms: wantsReply,
          bypassApproval: true,
        });
        return {
          replyText: r.message,
          actionSummary: `AI Resume & Reply (${r.targetLabel})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (
        actionType === 'send_dm' ||
        actionType === 'send_group' ||
        actionType === 'group_mod' ||
        actionType === 'schedule_wa' ||
        actionType === 'cancel_schedule'
      ) {
        const payload: Record<string, unknown> =
          actionType === 'send_dm' || actionType === 'send_group'
            ? {
                target: plan.groupName || plan.dmTarget || '',
                groupName: plan.groupName || '',
                message: plan.dmMessage || '',
                autoContextCraft: Boolean(plan.autoContextCraft),
              }
            : actionType === 'group_mod'
              ? {
                  groupName: plan.groupName || '',
                  groupAction: plan.groupAction || '',
                  targetMember: plan.targetMember || '',
                  extraText: plan.extraText || '',
                }
              : actionType === 'schedule_wa'
                ? {
                    target: plan.scheduleTarget || plan.groupName || plan.dmTarget || '',
                    timeText: plan.scheduleTimeText || rawText,
                    message: plan.scheduleMessage || plan.dmMessage || '',
                  }
                : { query: plan.cancelScheduleQuery || 'all' };

        const isDestructive =
          actionType === 'group_mod' &&
          (plan.groupAction === 'kick' || plan.groupAction === 'demote' || plan.groupAction === 'mute_lock');

        // If Approval Gate is ON for outbound messaging or explicit confirmation is requested -> create real confirm_action draft (+ Approval Card)
        const approvalGateHold =
          Boolean((cfg as { agentRequireApproval?: boolean }).agentRequireApproval) &&
          (actionType === 'send_dm' || actionType === 'send_group' || isDestructive);

        if (plan.needsConfirmation || isDestructive || approvalGateHold) {
          const targetDesc = String(payload.target || payload.groupName || 'Selected Target');
          const msgPreview = String(payload.message || payload.groupAction || '').slice(0, 120);
          if (approvalGateHold && ctx.sendApprovalCard && (actionType === 'send_dm' || actionType === 'send_group')) {
            const matchedGrp = findMatchedGroup(targetDesc || rawText, ctx.knownGroups);
            const contactHits = extractTargetsFromText(targetDesc, ctx.directoryContacts, ctx.knownGroups);
            const resolvedLabel = matchedGrp ? matchedGrp.name : contactHits[0]?.name || targetDesc;
            const cardRes = await ctx.sendApprovalCard({
              targetLabel: resolvedLabel,
              draftText: String(payload.message || msgPreview),
              reason: `Approval Gate ON: Owner requested ${actionType} from Self-Chat`,
              actionPayload: {
                toolName: 'send_whatsapp_message',
                args: {
                  targetPhonesOrNames: [matchedGrp ? matchedGrp.jid : contactHits[0]?.jid || targetDesc],
                  messageText: String(payload.message || ''),
                  autoContextCraft: Boolean(plan.autoContextCraft),
                  originalInstruction: rawText,
                },
              },
            });
            if (cardRes.ok) {
              return {
                replyText: `🛡️ *অ্যাপ্রুভাল কার্ড পাঠানো হয়েছে (${cardRes.approvalId || 'pending'})!*\nউপরের কার্ডে *✅ Approve* ট্যাপ করুন অথবা লিখুন *"হ্যাঁ দাও"*।`,
                actionSummary: `Sent Approval Card (${cardRes.approvalId})`,
                tokensUsed: aiRes.tokensUsed,
                nextPendingDraft: {
                  kind: 'confirm_action',
                  targets: [],
                  confirmAction: { actionType, payload, description: `${actionType}: ${resolvedLabel}` },
                  expiresAt: Date.now() + 5 * 60_000,
                },
              };
            }
          }

          const q =
            plan.confirmQuestion ||
            `⚠️ আপনি কি নিশ্চিতভাবে এই কাজটি করতে চান?\n• টার্গেট: *${targetDesc}*\n• কাজ: *${actionType}${msgPreview ? ` — "${msgPreview}"` : ''}*\n• কনফার্ম করতে লিখুন *"হ্যাঁ দাও"*, বাতিল করতে *"বাতিল"*।`;
          return {
            replyText: q,
            actionSummary: `AI Requested Confirmation (${actionType})`,
            tokensUsed: aiRes.tokensUsed,
            nextPendingDraft: {
              kind: 'confirm_action',
              targets: [],
              confirmAction: { actionType, payload, description: q.slice(0, 120) },
              expiresAt: Date.now() + 5 * 60_000,
            },
          };
        }

        const exec = await executeConfirmedOrPlannedAction(ctx, actionType, payload, safeDisplayText);
        return {
          replyText: exec.message,
          actionSummary: `AI Executed ${actionType} (${aiRes.providerUsed})`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }

      if (plan.replyText && plan.replyText.trim()) {
        return {
          replyText: plan.replyText.trim(),
          actionSummary: `Self-Chat AI (${aiRes.providerUsed}, ${aiRes.tokensUsed} tok)`,
          tokensUsed: aiRes.tokensUsed,
          nextPendingDraft: null,
        };
      }
    }

    // Honest short notice if AI keys missing or temporarily failed (NEVER dump A-to-Z menu!)
    if (aiRes.errorReason) {
      return {
        replyText: `⚠️ এই মুহূর্তে AI উত্তর দিতে পারছে না: *${aiRes.errorReason}*\n• কমান্ড লিস্ট দেখতে লিখুন *help* অথবা স্ট্যাটাস দেখতে *status*।`,
        actionSummary: `Self-Chat AI unavailable (${aiRes.errorReason})`,
        tokensUsed: 0,
        nextPendingDraft: null,
      };
    }
  }

  // Fallback only if aiInvoke wasn't passed at all
  return {
    replyText: `ℹ️ সেলফ-চ্যাট AI ইঞ্জিন এখনো যুক্ত হয়নি। কমান্ড দেখতে লিখুন *help* অথবা স্ট্যাটাস দেখতে *status*।`,
    actionSummary: 'Self-Chat AI not configured',
    tokensUsed: 0,
    nextPendingDraft: null,
  };
}
