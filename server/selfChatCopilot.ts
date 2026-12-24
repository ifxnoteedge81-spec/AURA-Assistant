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
    actionType: 'send_dm' | 'group_mod' | 'schedule_wa' | 'cancel_schedule';
    payload: Record<string, unknown>;
    description: string;
  };
  expiresAt: number;
}

export interface SelfChatDirectoryContact {
  jid: string;
  phone: string;
  name: string;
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
  humanAutoPacingEnabled?: boolean;
  burstDebounceEnabled?: boolean;
  styleLearningEnabled?: boolean;
  smartEscalationEnabled?: boolean;
  conditionalVisionEnabled?: boolean;
  cognitiveReflectionEnabled?: boolean;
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
  runAutonomousMission?: (goal: string) => Promise<{
    finalReport: string;
    tokensUsed: number;
    providerUsed: string;
    stepsCount: number;
  }>;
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
  directoryContacts: SelfChatDirectoryContact[]
): Array<{ jid: string; phone: string; name: string }> {
  const seen = new Set<string>();
  const targets: Array<{ jid: string; phone: string; name: string }> = [];
  const ascii = banglaDigitsToAscii(text);

  const phoneRegex = /(?:\+?88)?01[3-9]\d{8}|\b8801[3-9]\d{8}\b|\b\d{10,15}\b/g;
  for (const match of ascii.matchAll(phoneRegex)) {
    const pn = normalizePhoneForWa(match[0]);
    if (pn.length < 7) continue;
    const key = pn.slice(-10);
    if (seen.has(key)) continue;
    seen.add(key);
    const existing = directoryContacts.find((c) => normalizePhoneForWa(c.phone || c.jid).slice(-10) === key);
    targets.push({
      jid: existing?.jid || `${pn}@s.whatsapp.net`,
      phone: pn,
      name: existing?.name && !isGenericLabel(existing.name) ? existing.name : `+${pn}`,
    });
  }

  const lower = text.toLowerCase();
  const sortedContacts = [...directoryContacts]
    .filter((c) => c.name && !isGenericLabel(c.name) && c.name.trim().length >= 2)
    .sort((a, b) => b.name.length - a.name.length);
  for (const contact of sortedContacts) {
    if (lower.includes(contact.name.trim().toLowerCase())) {
      const pn = normalizePhoneForWa(contact.phone || contact.jid);
      const key = pn ? pn.slice(-10) : contact.jid.toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      targets.push({
        jid: contact.jid || `${pn}@s.whatsapp.net`,
        phone: pn,
        name: contact.name,
      });
    }
  }
  return targets.slice(0, 15);
}

function findMatchedGroup(text: string, knownGroups: SelfChatKnownGroup[]): SelfChatKnownGroup | undefined {
  const lower = (text || '').trim().toLowerCase();
  if (!lower) return undefined;
  const sorted = [...knownGroups].sort((a, b) => (b.name?.length || 0) - (a.name?.length || 0));
  return (
    sorted.find((g) => g.name && g.name.trim().length >= 2 && lower.includes(g.name.toLowerCase())) ||
    sorted.find((g) => g.name && g.name.trim().length >= 2 && g.name.toLowerCase().includes(lower))
  );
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
      `• *"ভিশন অন/অফ"* · *"রিফ্লেকশন অন/অফ"* · *"অডিট লগ"*`,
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
  const safeMode = ctx.getHarnessSafeMode ? ctx.getHarnessSafeMode() : false;

  return {
    replyText: [
      `📊 *WaNexus WhatsApp লাইভ স্ট্যাটাস*`,
      `• WhatsApp: *${ctx.botStatus}* | RAM: *${ctx.memoryRssMb} MB*`,
      `• অটোরিপ্লাই (DM): *${cfg.autoreply ? 'ON' : 'OFF'}* | AI ব্রেইন: *${cfg.aiAssistantEnabled ? 'ON' : 'OFF'}* | Safe-Mode: *${safeMode ? 'ON' : 'OFF'}*`,
      `• রিপ্লাই ডিলে টাইমার: *${delaySec}s* | অটো হিউম্যান স্পিড: *${cfg.humanAutoPacingEnabled !== false ? 'ON' : 'OFF'}* | বার্স্ট ব্যাচিং: *${cfg.burstDebounceEnabled !== false ? 'ON' : 'OFF'}*`,
      `• স্টাইল লার্নিং: *${cfg.styleLearningEnabled !== false ? 'ON' : 'OFF'}* | স্মার্ট এসকেলেশন: *${cfg.smartEscalationEnabled !== false ? 'ON' : 'OFF'}*`,
      `• কগনিটিভ রিফ্লেকশন: *${cfg.cognitiveReflectionEnabled !== false ? 'ON' : 'OFF'}* | কন্ডিশনাল ভিশন: *${cfg.conditionalVisionEnabled !== false ? 'ON' : 'OFF'}*`,
      `• কুলডাউন: DM *${coolSec}s* · গ্রুপ *${grpCoolSec}s*`,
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
  if (typeof patch.replyDelayMs === 'number' && Number.isFinite(patch.replyDelayMs)) {
    const clamped = Math.max(0, Math.min(120_000, Math.round(patch.replyDelayMs)));
    cfgPatch.replyDelayMs = clamped;
    changed.push(`রিপ্লাই ডিলে টাইমার → *${Math.round(clamped / 1000)} সেকেন্ড*`);
  }
  if (typeof patch.cooldownMs === 'number' && Number.isFinite(patch.cooldownMs)) {
    const clamped = Math.max(0, Math.min(3_600_000, Math.round(patch.cooldownMs)));
    cfgPatch.cooldownMs = clamped;
    changed.push(`DM কুলডাউন → *${Math.round(clamped / 1000)} সেকেন্ড*`);
  }
  if (typeof patch.groupCooldownMs === 'number' && Number.isFinite(patch.groupCooldownMs)) {
    const clamped = Math.max(0, Math.min(3_600_000, Math.round(patch.groupCooldownMs)));
    cfgPatch.groupCooldownMs = clamped;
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
  if (actionType === 'send_dm') {
    const targetRef = String(payload.target || '').trim();
    const messageText = String(payload.message || '').trim();
    const targets = extractTargetsFromText(targetRef, ctx.directoryContacts);
    if (targets.length === 0 || !messageText) {
      return { ok: false, message: '⚠️ প্রাপক বা মেসেজের টেক্সট অস্পষ্ট—আবার স্পষ্ট করে নাম/নাম্বার ও মেসেজ লিখুন।' };
    }
    const res = await ctx.dispatchDirectDm({ targets, messageText, originalInstruction: rawInstruction });
    return {
      ok: true,
      message: `✅ *${res.targetLabels.join(', ')}*-কে মেসেজ ${res.deliveredCount > 0 ? 'পাঠানো হয়েছে' : 'ড্রাফট হয়েছে'}:\n"${messageText}"`,
    };
  }

  if (actionType === 'group_mod') {
    const grpName = String(payload.groupName || '').trim();
    const matchedGrp = findMatchedGroup(grpName || rawInstruction, ctx.knownGroups);
    const modAction = String(payload.groupAction || '') as GroupModActionType;
    const targetMember = String(payload.targetMember || '').trim();
    const extraText = String(payload.extraText || '').trim();
    if (!matchedGrp) {
      const sample = ctx.knownGroups.slice(0, 4).map((g) => `"${g.name}"`).join(', ');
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
    const targets = extractTargetsFromText(targetRef, ctx.directoryContacts);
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

  return { ok: false, message: '⚠️ এই অ্যাকশনটি সাপোর্ট করা যায়নি।' };
}

interface AiPlannedResponse {
  replyText?: string;
  actionType?:
    | 'chat'
    | 'update_settings'
    | 'send_dm'
    | 'group_mod'
    | 'schedule_wa'
    | 'list_schedules'
    | 'cancel_schedule'
    | 'contact_policy'
    | 'clear_takeovers'
    | 'run_self_heal';
  needsConfirmation?: boolean;
  confirmQuestion?: string;
  settingsPatch?: Record<string, unknown>;
  dmTarget?: string;
  dmMessage?: string;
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
}

export async function runZeroTokenSelfChatCopilot(
  ctx: SelfChatCopilotContext
): Promise<SelfChatCopilotResult> {
  const rawText = (ctx.incomingText || '').trim();
  const safeDisplayText = redactSecretsInText(rawText);
  const lower = rawText.toLowerCase();
  const asciiLower = banglaDigitsToAscii(lower);

  // 1. Cancel any active pending confirmation/draft
  if (ctx.pendingDraft && /^(?:বাতিল|cancel|না|no|থাক|বাদ দাও|ক্যান্সেল)$/iu.test(lower)) {
    return {
      replyText: '✅ আগের পেন্ডিং অ্যাকশন/কনফার্মেশন বাতিল করা হয়েছে।',
      actionSummary: 'Cancelled Pending Action',
      tokensUsed: 0,
      nextPendingDraft: null,
    };
  }

  // 2. Confirm pending destructive/high-stakes action
  if (
    ctx.pendingDraft?.kind === 'confirm_action' &&
    ctx.pendingDraft.confirmAction &&
    ctx.pendingDraft.expiresAt > Date.now() &&
    /^(?:হ্যাঁ|হ্যা|হা|জি|জ্বি|yes|ok|okay|confirm|কনফার্ম|পাঠাও|করো|করে দাও|ঠিক আছে)$/iu.test(lower)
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
  ];
  for (const [pat, patch, msg] of quickToggleRules) {
    if (pat.test(rawText)) {
      await ctx.updateSystemSettings(patch);
      return { replyText: msg, actionSummary: `Quick toggle: ${JSON.stringify(patch)}`, tokensUsed: 0, nextPendingDraft: null };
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

  // 7. AI-First Natural Conversation & Action Planning Brain (NO static help-menu trap!)
  if (ctx.aiInvoke) {
    const cfg = ctx.botConfig;
    const historyLines = ctx.selfChatHistory
      .slice(-10)
      .map((t) => `${t.role === 'owner' ? 'Owner' : 'Assistant'}: ${t.text.slice(0, 180)}`)
      .join('\n');
    const knownGroupsList = ctx.knownGroups.slice(0, 20).map((g) => g.name).join(', ') || 'none';
    const knownContactsList = ctx.directoryContacts
      .filter((c) => !isGenericLabel(c.name))
      .slice(0, 35)
      .map((c) => `${c.name}(+${c.phone})`)
      .join(', ') || 'none';
    const recentMemLines = ctx.recentMemories
      .slice(0, 10)
      .map((m) => `• ${m.contactName}: ${(m.lastSummary || m.turns.slice(-1)[0]?.text || '').slice(0, 100)}`)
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

    const systemInstruction = [
      `You are WaNexus — ${cfg.ownerName || 'Sir'}'s personal WhatsApp-ONLY AI Agent running 24/7 inside WhatsApp Self-Chat ("Message yourself").`,
      `Answer warmly, smartly, naturally, and concisely in Bengali (or Banglish/English matching the owner's style).`,
      `STRICT SCOPE: You manage ONLY WhatsApp (DMs, Groups, Stories, Channels read-only, Media/Voice notes, Scheduled WA messages, Settings & Timers). NEVER mention email outreach, web search, SMTP, or Lead Vault.`,
      `SELF-IDENTITY: If asked your name ("তোমার নাম কি?"), introduce yourself warmly as WaNexus — ${cfg.ownerName || 'Sir'}-এর পার্সোনাল WhatsApp AI অ্যাসিস্ট্যান্ট!`,
      `RULES:`,
      `1. If the owner asks a casual question, greeting, advice, or query about chats/channels/stories/vault/logs -> actionType="chat" and give a real, direct, helpful answer from the live context.`,
      `2. If the owner asks to change ANY setting/timer/delay/toggle/tone -> actionType="update_settings" with exact settingsPatch keys: autoreply (bool), aiAssistantEnabled (bool), groupAiEnabled (bool), groupAiMode ("smart_blend"|"mention_only"|"active_chat"), dmReactionEnabled (bool), groupReactionEnabled (bool), storyAutoReactEnabled (bool), storyAutoReplyEnabled (bool), storyAutoReadEnabled (bool), humanTypingEnabled (bool), humanAutoPacingEnabled (bool), burstDebounceEnabled (bool), styleLearningEnabled (bool), smartEscalationEnabled (bool), conditionalVisionEnabled (bool), cognitiveReflectionEnabled (bool), replyDelayMs (0..120000), cooldownMs (0..3600000), groupCooldownMs (0..3600000), dailyReplyLimit (1..5000), assistantTone ("witty_flirty"|"warm_polite"|"executive_formal"|"sharp_shut_down"), ownerName (string), safeMode (bool), quietHours (bool).`,
      `3. If the owner asks to send a DM or perform a group moderation action (kick, add, promote, demote, warn, resetwarn, mute_lock, unmute_unlock, antilink_on, antilink_off, antisticker_on, antisticker_off, antibad_on, antibad_off, groupai_on, groupai_off, tagall, hidetag, group_rule, group_summary) -> use "send_dm" or "group_mod".`,
      `4. SAFETY & ZERO-MISTAKE: If the request is ambiguous OR destructive (kick/demote/lock/bulk DM), set needsConfirmation=true and write a clear short Bengali confirmQuestion instead of executing blindly!`,
      `5. Output ONLY valid JSON with these fields:`,
      `{"replyText":"...","actionType":"chat|update_settings|send_dm|group_mod|schedule_wa|list_schedules|cancel_schedule|contact_policy|clear_takeovers|run_self_heal","needsConfirmation":false,"confirmQuestion":"","settingsPatch":{},"dmTarget":"","dmMessage":"","groupName":"","groupAction":"","targetMember":"","extraText":"","scheduleTarget":"","scheduleTimeText":"","scheduleMessage":"","cancelScheduleQuery":"","contactPolicyTarget":"","contactPolicyMode":"","contactPolicyNote":""}`,
    ].join('\n');

    const promptContent = [
      `CURRENT SETTINGS:`,
      `botStatus=${ctx.botStatus}, autoreply=${cfg.autoreply}, aiBrain=${cfg.aiAssistantEnabled}, replyDelayMs=${cfg.replyDelayMs || 0}, cooldownMs=${cfg.cooldownMs || 0}, groupCooldownMs=${cfg.groupCooldownMs || 6000}, dmReact=${cfg.dmReactionEnabled !== false}, groupReact=${cfg.groupReactionEnabled !== false}, storyReact=${cfg.storyAutoReactEnabled !== false}, storyReply=${cfg.storyAutoReplyEnabled !== false}, groupAi=${cfg.groupAiEnabled} (${cfg.groupAiMode || 'smart_blend'}), tone=${cfg.assistantTone}, dailyLimit=${ctx.dailyStats.limit}, todayCount=${ctx.dailyStats.count}, humanTyping=${cfg.humanTypingEnabled}, safeMode=${ctx.getHarnessSafeMode ? ctx.getHarnessSafeMode() : false}`,
      `KNOWN GROUPS: ${knownGroupsList}`,
      `KNOWN CONTACTS: ${knownContactsList}`,
      `RECENT CHATS:\n${recentMemLines}`,
      `REALTIME FEED (DM/Group/Story/Channel):\n${realtimeSummary}`,
      `WHATSAPP CHANNELS (Read-Only):\n${channelsSummary}`,
      `MEDIA VAULT: ${vaultSummary}`,
      `UNREAD NOTES: ${ctx.unreadNotes.slice(0, 5).map((n) => `${n.contactName}: ${n.summary}`).join('; ') || 'none'}`,
      `PENDING SCHEDULES: ${ctx.realtimeHub?.listScheduledMessages(false).length || 0}`,
      `SELF-CHAT HISTORY:\n${historyLines || 'none'}`,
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
        const targets = extractTargetsFromText(plan.contactPolicyTarget, ctx.directoryContacts);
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

      if (actionType === 'send_dm' || actionType === 'group_mod' || actionType === 'schedule_wa' || actionType === 'cancel_schedule') {
        const payload: Record<string, unknown> =
          actionType === 'send_dm'
            ? { target: plan.dmTarget || '', message: plan.dmMessage || '' }
            : actionType === 'group_mod'
              ? {
                  groupName: plan.groupName || '',
                  groupAction: plan.groupAction || '',
                  targetMember: plan.targetMember || '',
                  extraText: plan.extraText || '',
                }
              : actionType === 'schedule_wa'
                ? {
                    target: plan.scheduleTarget || plan.dmTarget || '',
                    timeText: plan.scheduleTimeText || rawText,
                    message: plan.scheduleMessage || plan.dmMessage || '',
                  }
                : { query: plan.cancelScheduleQuery || 'all' };

        const isDestructive =
          actionType === 'group_mod' &&
          (plan.groupAction === 'kick' || plan.groupAction === 'demote' || plan.groupAction === 'mute_lock');

        if (plan.needsConfirmation || isDestructive) {
          const q =
            plan.confirmQuestion ||
            `⚠️ আপনি কি নিশ্চিতভাবে এই কাজটি করতে চান?\n• অ্যাকশন: *${actionType}${plan.groupAction ? ` (${plan.groupAction})` : ''}*\n• কনফার্ম করতে লিখুন *"হ্যাঁ"*, বাতিল করতে *"বাতিল"*।`;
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
