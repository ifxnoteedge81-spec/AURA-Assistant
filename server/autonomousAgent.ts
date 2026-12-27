import fs from 'node:fs';
import path from 'node:path';
import { ThinkingLevel, Type, type Content, type FunctionDeclaration } from '@google/genai';
import type { Express, Request, Response } from 'express';
import type { GeminiKeyPool } from './geminiKeyPool.ts';
import type { OpenRouterReader } from './openRouterReader.ts';
import type { OpenSourceAutoPool } from './openSourceAutoPool.ts';
import type { LiquidControlEngine, LiquidProviderId } from './liquidControlEngine.ts';
import type { TokenTelemetryTracker } from './tokenTelemetry.ts';
import type { WebOutreachController } from './webResearchOutreach.ts';
import type { MobileOffloadQueueManager } from './mobileOffloadQueue.ts';
import type { SelfHealingWatchdog, WatchdogHealEvent } from './selfHealingWatchdog.ts';
import { adminLoadDocument, adminSaveDocument, getFirestoreAdminDiagnostics } from './firestoreAdmin.ts';
import type {
  AssistantConfigFields,
  AssistantTone,
  ChatMemoryRecord,
  ContactPolicyEntry,
  ContactPolicyMode,
  InboxNoteRecord,
} from './assistantEngine.ts';
import type { SelfChatDirectoryContact, SelfChatKnownGroup } from './selfChatCopilot.ts';
import type { ChromeBrowserAgent } from './chromeBrowserAgent.ts';
import {
  buildPatchFromInput,
  getFullControlSnapshot,
  type ControlPatchInput,
} from './autonomousControl.ts';
import {
  DEFAULT_AGENT_WALL_CLOCK_MS,
  MAX_TOOL_CALLS_PER_STEP,
  ToolLoopBreaker,
  canonicalArgsKey,
  clampAgentMaxSteps,
  compactJsonForContext,
  getRegisteredTool,
  redactSecretsDeep,
  redactSecretsString,
  resolveToolRiskLevel,
  type AgentToolRiskLevel,
} from './agentToolRegistry.ts';

export interface AgentExecutionStep {
  stepNumber: number;
  toolName: string;
  riskLevel?: AgentToolRiskLevel;
  latencyMs?: number;
  queuedForApproval?: boolean;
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
  providerUsed: 'gemini' | 'groq' | 'openrouter' | 'huggingface' | 'hybrid' | 'zero_token';
  modelUsed: string;
  tokensUsed: number;
  loopBreakerTripped?: boolean;
  queuedApprovalsCount?: number;
  dryRun?: boolean;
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

export interface AutonomousAgentAdapters {
  geminiPool: GeminiKeyPool;
  openRouterReader: OpenRouterReader;
  groqReader?: OpenSourceAutoPool;
  huggingFaceReader?: OpenSourceAutoPool;
  liquidControl?: LiquidControlEngine;
  tokenTelemetry: TokenTelemetryTracker;
  outreach: WebOutreachController;
  offloadQueue: MobileOffloadQueueManager;
  getWatchdog: () => SelfHealingWatchdog | null;
  getChromeAgent?: () => ChromeBrowserAgent | null;
  getBotConfig: () => AssistantConfigFields;
  getBotStatus: () => string;
  getMemoryRssMb: () => number;
  getDirectoryContacts: () => SelfChatDirectoryContact[];
  getKnownGroups: () => SelfChatKnownGroup[];
  getRecentMemories: () => ChatMemoryRecord[];
  getUnreadNotes: () => InboxNoteRecord[];
  getSelfPingStats: () => {
    enabled: boolean;
    targetUrl: string;
    lastPingAt: string | null;
    lastPingOk: boolean | null;
  };
  dispatchDirectDm: (params: {
    targets: Array<{ jid: string; phone: string; name: string }>;
    messageText: string;
    originalInstruction: string;
    autoContextCraft?: boolean;
    strictLiteral?: boolean;
  }) => Promise<{ deliveredCount: number; draftCount: number; targetLabels: string[] }>;
  resumeAndReplyChat?: (params: {
    targetPhoneOrName?: string;
    instruction?: string;
    replyToLastSms?: boolean;
    dryRun?: boolean;
    bypassApproval?: boolean;
  }) => Promise<{
    ok: boolean;
    unpausedCount: number;
    targetName?: string;
    targetJid?: string;
    lastIncomingText?: string;
    draftedReply?: string;
    deliveredLive: boolean;
    requiresApproval?: boolean;
    message: string;
  }>;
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
    action:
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
    groupJid: string;
    groupName: string;
    targetPhoneOrName?: string;
    extraText?: string;
  }) => Promise<{ ok: boolean; message: string }>;
  upsertContactPolicies: (
    entries: Array<{ jid: string; phone: string; name: string; mode: ContactPolicyMode; note?: string }>
  ) => Promise<ContactPolicyEntry[]>;
  updateSystemSettings: (patch: Partial<AssistantConfigFields>) => Promise<void>;
  restoreBotConfig?: (snapshotConfig: Record<string, unknown>) => Promise<void>;
  sendOwnerSelfChatReport: (text: string) => Promise<boolean>;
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
  checkAllAiProvidersLive?: () => Promise<Record<string, unknown>>;
  pushLog: (
    category: 'system' | 'pairing' | 'gemini' | 'antilink' | 'autoreply' | 'simulator' | 'cloud',
    actor: string,
    summary: string,
    outcome?: 'success' | 'blocked' | 'info' | 'error'
  ) => void;
  enqueueApproval?: (
    jid: string,
    contactName: string,
    draftText: string,
    reason: string,
    actionPayload?: { toolName: string; args: Record<string, unknown> }
  ) => { id: string; status: string };
  getPendingApprovals?: () => Array<{
    id: string;
    jid: string;
    contactName: string;
    draftText: string;
    reason: string;
    createdAt: string;
    status: string;
  }>;
  sendApprovalCard?: (params: {
    approvalId?: string;
    targetLabel?: string;
    draftText?: string;
    reason?: string;
    actionPayload?: { toolName: string; args: Record<string, unknown> };
  }) => Promise<{ ok: boolean; approvalId?: string; cardSent: boolean; pollSent: boolean; message: string }>;
  tryAcquireActionLock?: (scope: string, key: string, ttlMs?: number) => boolean;
  releaseActionLock?: (scope: string, key: string) => void;
  getAlgoStatus?: () => Record<string, unknown>;
  generateAndSendImage?: (params: {
    prompt: string;
    sendToSelfChat?: boolean;
  }) => Promise<{ ok: boolean; provider: string; sentToSelfChat: boolean; message: string }>;
  resetSafeDefaults?: () => Promise<{ changedLabels: string[]; snapshotId: string | null }>;
  startConversationalMission?: (params: {
    targetPhoneOrNameOrGroup: string;
    goal: string;
    scope?: 'auto' | 'dm' | 'group_funnel';
    channelUrl?: string;
    languageStyle?: 'english_banglish_mix' | 'banglish_bangla_mix' | 'adaptive_mirror';
    microBurstEnabled?: boolean;
    autoDmWarmResponders?: boolean;
  }) => Promise<{
    ok: boolean;
    missionId?: string;
    summaryText: string;
    scannedTurnsCount?: number;
    bubblesSent?: number;
  }>;
  manageConversationalMissions?: (params: {
    action: 'list' | 'pause' | 'resume' | 'complete' | 'delete';
    missionIdOrTarget?: string;
  }) => Promise<{
    ok: boolean;
    summaryText: string;
    missionsCount?: number;
  }>;
  onStepTrace?: (trace: {
    runId: string;
    stepNumber: number;
    toolName: string;
    riskLevel: AgentToolRiskLevel;
    latencyMs: number;
    outcome: 'ok' | 'error';
    summary: string;
  }) => void;
}

const IS_SERVERLESS = Boolean(
  process.env.VERCEL ||
    process.env.NETLIFY ||
    process.env.AWS_LAMBDA_FUNCTION_NAME ||
    process.env.LAMBDA_TASK_ROOT
);
const RUNTIME_DIR = IS_SERVERLESS ? '/tmp' : '.';
const RUNS_FILE = path.resolve(RUNTIME_DIR, 'bot-agent-runs.json');
const SCHEDULES_FILE = path.resolve(RUNTIME_DIR, 'bot-agent-schedules.json');
const MAX_RUNS = 30;
const MAX_SCHEDULES = 20;
const AGENT_WALL_CLOCK_MS = DEFAULT_AGENT_WALL_CLOCK_MS;

function normalizePhone(raw: string): string {
  const digits = String(raw || '').replace(/\D/g, '');
  if (!digits) return '';
  if (digits.startsWith('01') && digits.length === 11) return `88${digits}`;
  if (digits.startsWith('1') && digits.length === 10) return `880${digits}`;
  return digits;
}

const AGENT_FUNCTION_DECLARATIONS: FunctionDeclaration[] = [
  {
    name: 'web_search',
    description:
      'Search the live web (Tavily / Serper / DuckDuckGo) for businesses, websites, contacts, emails, phone numbers, or research insights and save discovered leads into Lead Vault.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: { type: Type.STRING, description: 'Search query in English or Bangla.' },
        maxSites: { type: Type.NUMBER, description: 'Max sites to crawl (1-6). Default 4.' },
      },
      required: ['query'],
    },
  },
  {
    name: 'smart_read_url',
    description:
      'Read and extract emails, phone numbers, title, and page text from specific URL(s). Automatically uses Jina Reader for JS-heavy sites and Mobile PWA Offload Worker when available.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        urls: { type: Type.ARRAY, items: { type: Type.STRING }, description: 'Array of http(s) URLs to scan.' },
        topic: { type: Type.STRING, description: 'Short topic label for Lead Vault.' },
        preferMobileOffload: {
          type: Type.BOOLEAN,
          description: 'Set true to offload fetching/DOM parsing onto connected Phone PWA browser first.',
        },
      },
      required: ['urls'],
    },
  },
  {
    name: 'verify_whatsapp_leads',
    description: 'Check collected phone numbers in Lead Vault against live WhatsApp to verify active accounts.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        maxLeads: { type: Type.NUMBER, description: 'Optional max number of leads to verify.' },
      },
    },
  },
  {
    name: 'send_whatsapp_message',
    description:
      'Send WhatsApp message to specific phone numbers, saved contact names, or collected Lead Vault contacts. Supports excluding specific numbers (excluded numbers get muted automatically).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        messageText: { type: Type.STRING, description: 'Exact message text to send in Bangla or English.' },
        targetPhonesOrNames: {
          type: Type.ARRAY,
          items: { type: Type.STRING },
          description: 'Specific phone numbers or contact names to message. Leave empty if targeting collected leads.',
        },
        useCollectedLeads: {
          type: Type.BOOLEAN,
          description: 'Set true to send via anti-ban queue to collected WhatsApp leads.',
        },
        excludePhones: {
          type: Type.ARRAY,
          items: { type: Type.STRING },
          description: 'Phone numbers that MUST NEVER be messaged and will be added to mute_ai policy.',
        },
        maxCount: { type: Type.NUMBER, description: 'Max recipients when sending to leads (1-15).' },
        autoContextCraft: {
          type: Type.BOOLEAN,
          description: 'When true (default for short knocks), scan A-to-Z chat history and craft natural continuous lines.',
        },
        strictLiteral: {
          type: Type.BOOLEAN,
          description: 'Set true if messageText must be sent verbatim without rewriting.',
        },
      },
      required: ['messageText'],
    },
  },
  {
    name: 'resume_and_reply_chat',
    description:
      'Unpause/resume manual takeover pause for a specific contact/chat (or latest paused chat), scan A-to-Z history + exact last incoming SMS, and send (or draft) a context-continuous reply.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        targetPhoneOrName: {
          type: Type.STRING,
          description: 'Target phone number or contact name (optional; defaults to latest paused chat if omitted).',
        },
        instruction: {
          type: Type.STRING,
          description: 'Optional strict owner instruction on what to say when replying to their last SMS.',
        },
        replyToLastSms: {
          type: Type.BOOLEAN,
          description: 'Set true (default) to also draft & send a context-continuous reply to their last incoming SMS.',
        },
      },
    },
  },
  {
    name: 'send_email_outreach',
    description:
      'Send email to specific email addresses or collected Lead Vault emails using active SMTP App Password / Gmail OAuth / Resend / Brevo.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        subject: { type: Type.STRING, description: 'Concise email subject line.' },
        body: { type: Type.STRING, description: 'Email body text.' },
        targetEmails: {
          type: Type.ARRAY,
          items: { type: Type.STRING },
          description: 'Specific recipient email addresses.',
        },
        useCollectedLeads: {
          type: Type.BOOLEAN,
          description: 'Set true to send to collected Lead Vault emails.',
        },
        maxCount: { type: Type.NUMBER, description: 'Max emails to send (1-15).' },
      },
      required: ['subject', 'body'],
    },
  },
  {
    name: 'manage_whatsapp_groups',
    description:
      'Inspect WhatsApp groups or perform physical group actions: list, kick_member, add_member, promote_member, demote_member, warn_member, reset_warn, mute_lock, unmute_unlock, mute_member, set_antilink, set_antisticker, set_antibad, set_group_ai, group_mention, tagall, hidetag, group_summary.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: {
          type: Type.STRING,
          description:
            'One of: list, kick_member, add_member, promote_member, demote_member, warn_member, reset_warn, mute_lock, unmute_unlock, mute_member, set_antilink, set_antisticker, set_antibad, set_group_ai, group_mention, tagall, hidetag, group_summary',
        },
        groupNameOrJid: { type: Type.STRING, description: 'Group name or JID.' },
        targetPhoneOrName: { type: Type.STRING, description: 'Member phone or name for kick/add/promote/demote/warn/mute.' },
        enabled: { type: Type.BOOLEAN, description: 'true/false for set_antilink, set_antisticker, set_antibad, or set_group_ai.' },
        messageText: { type: Type.STRING, description: 'Text for group_mention, tagall, or hidetag.' },
      },
      required: ['action'],
    },
  },
  {
    name: 'read_inbox_and_system',
    description:
      'Read unread WhatsApp inbox notes, recent contact memories, Lead Vault items/counts, active email profiles, Firestore match status, RAM usage, Self-Ping, and Watchdog health.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        section: {
          type: Type.STRING,
          description: 'Optional focus: all, inbox, leads, system, email_profiles',
        },
      },
    },
  },
  {
    name: 'configure_system_and_email',
    description:
      'Update ANY dashboard setting or toggle (ON/OFF booleans, speed delays, tones, limits, anti-link, group AI, media, story, self-chat, owner bio/rules, speed presets) or switch email sender profiles. Never refuse owner requests; warn once on risky changes unless confirmedOverride=true.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        autoreply: { type: Type.BOOLEAN },
        aiAssistantEnabled: { type: Type.BOOLEAN },
        fastReplyMode: { type: Type.BOOLEAN, description: 'true=1-5s fast instant reply; false=slower deep thinking' },
        telegramInlineInstantMode: { type: Type.BOOLEAN, description: 'true=reply inline <10s without queue delay' },
        humanTypingEnabled: { type: Type.BOOLEAN, description: 'false saves 2-3s per reply' },
        cooldownMs: { type: Type.NUMBER, description: 'DM reply cooldown milliseconds (0 = instant)' },
        takeoverPauseMs: { type: Type.NUMBER, description: 'Human takeover pause ms' },
        dailyReplyLimit: { type: Type.NUMBER, description: '1 to 5000' },
        assistantTone: {
          type: Type.STRING,
          description: 'witty_flirty | warm_polite | executive_formal | sharp_shut_down',
        },
        groupAiEnabled: { type: Type.BOOLEAN },
        groupAiMode: { type: Type.STRING, description: 'smart_blend | mention_only | active_chat' },
        groupReactionEnabled: { type: Type.BOOLEAN },
        groupCooldownMs: { type: Type.NUMBER },
        mediaIntelligenceEnabled: { type: Type.BOOLEAN },
        mediaZeroTokenReplyMode: { type: Type.BOOLEAN },
        storyAutoReadEnabled: { type: Type.BOOLEAN },
        storyAutoReactEnabled: { type: Type.BOOLEAN },
        storyAutoReplyEnabled: { type: Type.BOOLEAN },
        selfChatCopilotEnabled: { type: Type.BOOLEAN },
        selfChatZeroTokenOnly: { type: Type.BOOLEAN },
        telegramAntilinkDefault: { type: Type.BOOLEAN },
        allGroupsAntilink: { type: Type.BOOLEAN },
        allGroupsAi: { type: Type.BOOLEAN },
        dmCooldownAuto: { type: Type.BOOLEAN, description: 'Auto neuron-based 1s-120s cooldown for all private DMs' },
        groupCooldownAuto: { type: Type.BOOLEAN, description: 'Auto neuron-based cooldown for all groups' },
        replyDelayMs: { type: Type.NUMBER, description: 'Base reply delay in ms (0-120000)' },
        dmReactionEnabled: { type: Type.BOOLEAN },
        humanAutoPacingEnabled: { type: Type.BOOLEAN },
        burstDebounceEnabled: { type: Type.BOOLEAN },
        styleLearningEnabled: { type: Type.BOOLEAN, description: 'Neuron-style owner voice learning' },
        smartEscalationEnabled: { type: Type.BOOLEAN },
        conditionalVisionEnabled: { type: Type.BOOLEAN },
        cognitiveReflectionEnabled: { type: Type.BOOLEAN },
        botGuardEnabled: { type: Type.BOOLEAN, description: 'Separate Bot Guard (anti-link/moderation) ON/OFF' },
        botModerationReplyEnabled: { type: Type.BOOLEAN },
        botStaticFallbackEnabled: { type: Type.BOOLEAN },
        callAutoReplyEnabled: { type: Type.BOOLEAN },
        selfPingEnabled: { type: Type.BOOLEAN, description: '24/7 keep-alive self-ping engine ON/OFF' },
        selfPingIntervalMs: { type: Type.NUMBER, description: '60000 to 600000 ms (1-10 minutes)' },
        selfPingCustomUrl: { type: Type.STRING, description: 'Custom Render/public URL for self-ping' },
        agentModeEnabled: { type: Type.BOOLEAN, description: 'Enable/disable bounded multi-step agent loop' },
        agentMaxSteps: { type: Type.NUMBER, description: 'Max bounded steps per mission (2 to 6)' },
        agentRequireApproval: { type: Type.BOOLEAN, description: 'Require owner approval queue before outbound/destructive tools' },
        dailyBriefingEnabled: { type: Type.BOOLEAN, description: 'Send zero-token morning/night briefing to Self-Chat at 09:00 and 22:00 Asia/Dhaka' },
        microBurstReplyEnabled: { type: Type.BOOLEAN, description: 'Split replies into 2-4 ultra-short broken WhatsApp bubbles matching owner texting style' },
        microBurstSpreadSec: { type: Type.NUMBER, description: 'Total staggered spread window in seconds across micro-burst bubbles (0-120s; e.g. 55 or 60 spreads 3-4 bubbles across ~1 minute; 0 = fast instant)' },
        microBurstRandomizeDelays: { type: Type.BOOLEAN, description: 'true (default) = varied randomized gaps (e.g. 2s, 5s, 10s, 15s) across the spread window; false = even spacing' },
        ownerName: { type: Type.STRING },
        ownerProfession: { type: Type.STRING },
        ownerLocation: { type: Type.STRING },
        ownerBio: { type: Type.STRING },
        ownerBoundaries: { type: Type.STRING },
        strictLogicRules: { type: Type.STRING },
        autoreplyMessage: { type: Type.STRING },
        firstGreetingTemplate: { type: Type.STRING },
        preset: { type: Type.STRING, description: 'max_speed | balanced | ultra_safe' },
        confirmedOverride: { type: Type.BOOLEAN, description: 'Set true when owner already confirmed risky override (e.g. তারপরও করো)' },
        switchEmailSender: { type: Type.STRING, description: 'Email address of saved sender profile to activate.' },
      },
    },
  },
  {
    name: 'settings_reset',
    description:
      'Reset dashboard tuning settings to safe defaults while preserving contacts, policies, schedules, and group lists. Automatically captures a rollback snapshot first.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'send_approval_card',
    description:
      'Send an interactive WhatsApp Approval Card (with 1-tap Poll, emoji reaction, and swipe-reply support) directly to the owner Self-Chat for an existing pending approval ID or a new action confirmation.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        approvalId: { type: Type.STRING, description: 'Existing pending approval ID (e.g. apr_...).' },
        targetLabel: { type: Type.STRING, description: 'Target name/phone/group when creating a new card.' },
        draftText: { type: Type.STRING, description: 'Preview of the action or message to approve.' },
        reason: { type: Type.STRING, description: 'Why owner approval is requested.' },
      },
    },
  },
  {
    name: 'generate_image',
    description:
      'Generate an AI image using Hugging Face FLUX.1-schnell (with free Pollinations fallback) and send it directly to the owner Self-Chat.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        prompt: { type: Type.STRING, description: 'Detailed image prompt in English.' },
        sendToSelfChat: { type: Type.BOOLEAN, description: 'Send generated image to owner WhatsApp Self-Chat (default true).' },
      },
      required: ['prompt'],
    },
  },
  {
    name: 'algo_status',
    description:
      'Inspect the Adaptive Algorithm Engine: state machine metrics, decision audit counts, override rate, idempotency hits, and pending approval queue count.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'scan_chat_history',
    description:
      'Scan ALL conversations for any phone number, contact name, or group chat box (or list all chat boxes & totals). Supports optional two-person pairwise filtering (speakerA + speakerB) and keyword filtering inside that chat. Needs NO separate settings toggle.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        mode: {
          type: Type.STRING,
          description: 'chat (default: scan one contact/number/group) | list_all (overview of all chat boxes & totals)',
        },
        targetQuery: {
          type: Type.STRING,
          description: 'Phone number, contact name, or group name to scan (e.g. "01712345678", "Rahim", "Friends Group").',
        },
        speakerA: { type: Type.STRING, description: 'Optional first person name for two-person pairwise filter.' },
        speakerB: { type: Type.STRING, description: 'Optional second person name for two-person pairwise filter.' },
        searchText: { type: Type.STRING, description: 'Optional keyword to filter messages inside that chat.' },
      },
    },
  },
  {
    name: 'check_api_health',
    description:
      'Run REAL live health checks right now across ALL connected AI APIs & routers (Google Gemini Pool, Groq LPU, OpenRouter Free Pool, Hugging Face Inference Router). Reports which ones are actually working, latency, active model, and exact failure reasons.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'schedule_autonomous_mission',
    description:
      'Create a recurring or delayed autonomous background task (e.g. daily briefing or follow-up check).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        title: { type: Type.STRING, description: 'Short Bangla/English schedule title.' },
        goal: { type: Type.STRING, description: 'Autonomous mission instruction to execute on schedule.' },
        intervalMinutes: { type: Type.NUMBER, description: 'Repeat interval in minutes (minimum 15, e.g. 60 or 1440).' },
      },
      required: ['title', 'goal', 'intervalMinutes'],
    },
  },
  {
    name: 'run_self_heal_now',
    description: 'Run the 5-minute Self-Healing Watchdog immediately to free RAM, check WhatsApp socket, and repair stuck queues.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'chrome_browser_task',
    description:
      'Use real Google Chrome Hands & Feet (DOM + Vision + Encrypted Vault) to open any website, create a new account / signup, log in to an account, fill forms, click buttons, or resume an OTP/CAPTCHA prompt.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        goal: {
          type: Type.STRING,
          description: 'Full step-by-step instruction (e.g., "Open GitHub signup or log into saved account")',
        },
        startUrl: {
          type: Type.STRING,
          description: 'Optional starting https:// URL to open in Chrome.',
        },
        resumeTaskId: {
          type: Type.STRING,
          description: 'Optional ID of a paused waiting_human_input Chrome task.',
        },
        humanReply: {
          type: Type.STRING,
          description: 'Optional OTP/2FA code or confirmation text from the owner to resume Chrome.',
        },
      },
      required: ['goal'],
    },
  },
  {
    name: 'chrome_vault_inspect',
    description:
      'Check Chrome browser connection status (Local Chrome / Remote CDP / Companion PC Bridge), current open URL, saved masked login labels, and owner signup identity availability (never exposes plaintext passwords).',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'rollback_settings',
    description:
      'Undo / restore previous dashboard settings from automatic snapshots saved before every mutation (e.g., when owner says "আগের মতো করে দাও", "undo", "rollback", or asks to list saved restore points).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: {
          type: Type.STRING,
          description: 'undo_last (default) | list_snapshots | restore_id',
        },
        snapshotId: {
          type: Type.STRING,
          description: 'Required when action=restore_id.',
        },
      },
    },
  },
  {
    name: 'liquid_control_status',
    description:
      'Inspect the Dynamic Liquid Control Engine: 7 locked permanent safety policies, strict DM/Group messaging isolation guarantee, live control-plane router ranking across Gemini/OpenRouter/Groq/Hugging Face, rollback snapshots, and recent command audits.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'start_conversational_mission',
    description:
      'Pre-scan prior chat history with a specific contact number/name or WhatsApp group, then knock first in 1st-person ("আমি") using English+Banglish mix and short micro-burst split sentences, and continue chatting point-by-point toward the owner goal (business deal, client handling, girlfriend care, impress romance, or group funnel inviting positive responders to WhatsApp Channel).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        targetPhoneOrNameOrGroup: {
          type: Type.STRING,
          description: 'Target phone number (e.g. 017..., 88017...), contact name, or group name/JID.',
        },
        goal: {
          type: Type.STRING,
          description: 'Owner goal / mission instruction (e.g. business deal, girlfriend care, impress & romance, or group warm responders invite to channel).',
        },
        scope: {
          type: Type.STRING,
          description: 'auto (default) | dm | group_funnel',
        },
        channelUrl: {
          type: Type.STRING,
          description: 'Optional WhatsApp Channel or invite URL for channel_growth / group_funnel goals.',
        },
        languageStyle: {
          type: Type.STRING,
          description: 'english_banglish_mix (default opener) | banglish_bangla_mix | adaptive_mirror',
        },
        microBurstEnabled: {
          type: Type.BOOLEAN,
          description: 'Send as 2-4 rapid short broken bubbles like owner style (default true).',
        },
        autoDmWarmResponders: {
          type: Type.BOOLEAN,
          description: 'For group_funnel: automatically DM or queue approval for warm positive group responders (default true).',
        },
      },
      required: ['targetPhoneOrNameOrGroup', 'goal'],
    },
  },
  {
    name: 'manage_conversational_missions',
    description: 'List, pause, resume, complete, or delete active conversational knock/chat missions.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: {
          type: Type.STRING,
          description: 'list (default) | pause | resume | complete | delete',
        },
        missionIdOrTarget: {
          type: Type.STRING,
          description: 'Mission ID (msn_...), contact phone/name, or group name when pausing/resuming/completing/deleting.',
        },
      },
      required: ['action'],
    },
  },
];

export class AutonomousAgentEngine {
  private readonly adapters: AutonomousAgentAdapters;
  private runs: AgentRunRecord[] = [];
  private schedules: AgentScheduleItem[] = [];
  private schedulerTimer: ReturnType<typeof setInterval> | null = null;
  private activeRunId: string | null = null;
  private lastCapturedSnapshotId: string | null = null;

  constructor(adapters: AutonomousAgentAdapters) {
    this.adapters = adapters;
    this.loadFromDisk();
    void this.hydrateFromCloud();
  }

  private loadFromDisk() {
    try {
      if (fs.existsSync(RUNS_FILE)) {
        const parsed = JSON.parse(fs.readFileSync(RUNS_FILE, 'utf8'));
        if (Array.isArray(parsed?.runs)) {
          this.runs = parsed.runs.slice(0, MAX_RUNS);
        }
      }
    } catch {
      this.runs = [];
    }
    try {
      if (fs.existsSync(SCHEDULES_FILE)) {
        const parsed = JSON.parse(fs.readFileSync(SCHEDULES_FILE, 'utf8'));
        if (Array.isArray(parsed?.schedules)) {
          this.schedules = parsed.schedules.slice(0, MAX_SCHEDULES);
        }
      }
    } catch {
      this.schedules = [];
    }
  }

  private saveRuns() {
    this.runs = this.runs.slice(0, MAX_RUNS);
    try {
      fs.writeFileSync(
        RUNS_FILE,
        JSON.stringify({ runs: this.runs, updatedAt: new Date().toISOString() }, null, 2),
        'utf8'
      );
    } catch {
      // ignore
    }
    void adminSaveDocument('bot_agent_runs', 'primary', {
      runs: this.runs.slice(0, 15),
    });
  }

  public async saveRunsAsync(): Promise<void> {
    this.runs = this.runs.slice(0, MAX_RUNS);
    try {
      fs.writeFileSync(
        RUNS_FILE,
        JSON.stringify({ runs: this.runs, updatedAt: new Date().toISOString() }, null, 2),
        'utf8'
      );
    } catch {
      // ignore
    }
    await adminSaveDocument('bot_agent_runs', 'primary', {
      runs: this.runs.slice(0, 15),
    }).catch(() => false);
  }

  private saveSchedules() {
    this.schedules = this.schedules.slice(0, MAX_SCHEDULES);
    try {
      fs.writeFileSync(
        SCHEDULES_FILE,
        JSON.stringify({ schedules: this.schedules, updatedAt: new Date().toISOString() }, null, 2),
        'utf8'
      );
    } catch {
      // ignore
    }
    void adminSaveDocument('bot_agent_schedules', 'primary', {
      schedules: this.schedules,
    });
  }

  public async hydrateFromCloud(forceRefresh = false) {
    try {
      const cloudRuns = await adminLoadDocument<{ runs?: AgentRunRecord[] }>('bot_agent_runs', 'primary');
      if (Array.isArray(cloudRuns?.runs) && cloudRuns.runs.length > 0 && (forceRefresh || this.runs.length === 0)) {
        const localActive = this.runs.filter((r) => r.status === 'running');
        const merged = [...cloudRuns.runs];
        for (const active of localActive) {
          if (!merged.some((r) => r.id === active.id)) {
            merged.unshift(active);
          }
        }
        this.runs = merged.slice(0, MAX_RUNS);
      }
      const cloudSched = await adminLoadDocument<{ schedules?: AgentScheduleItem[] }>('bot_agent_schedules', 'primary');
      if (Array.isArray(cloudSched?.schedules) && cloudSched.schedules.length > 0 && (forceRefresh || this.schedules.length === 0)) {
        this.schedules = cloudSched.schedules.slice(0, MAX_SCHEDULES);
      }
    } catch {
      // ignore
    }
  }

  public startScheduler() {
    if (this.schedulerTimer) clearInterval(this.schedulerTimer);
    this.schedulerTimer = setInterval(() => {
      void this.tickSchedules();
    }, 60_000);
  }

  public stopScheduler() {
    if (this.schedulerTimer) {
      clearInterval(this.schedulerTimer);
      this.schedulerTimer = null;
    }
  }

  private async tickSchedules() {
    if (this.activeRunId) return;
    const now = Date.now();
    const due = this.schedules.find((s) => s.enabled && Date.parse(s.nextRunAt) <= now);
    if (!due) return;

    due.lastRunAt = new Date(now).toISOString();
    due.nextRunAt = new Date(now + Math.max(15, due.intervalMinutes) * 60_000).toISOString();
    this.saveSchedules();

    const run = await this.executeMission({ goal: due.goal, source: 'schedule' });
    due.lastSummary = run.finalReport.slice(0, 260);
    this.saveSchedules();

    if (due.notifySelfChat) {
      await this.adapters
        .sendOwnerSelfChatReport(`⏰ *শিডিউলড এজেন্ট রিপোর্ট (${due.title}):*\n${run.finalReport}`)
        .catch(() => false);
    }
  }

  public healStuckRuns(): string[] {
    const healed: string[] = [];
    const now = Date.now();
    for (const run of this.runs) {
      if (run.status === 'running' && now - Date.parse(run.startedAt) > 4 * 60_000) {
        run.status = 'failed';
        run.error = 'Recovered stale running state during 5-min self-heal cycle.';
        run.completedAt = new Date().toISOString();
        if (this.activeRunId === run.id) {
          this.activeRunId = null;
        }
        healed.push(`Unlocked stale agent run ${run.id}`);
      }
    }
    if (healed.length > 0) this.saveRuns();
    return healed;
  }

  public createSchedule(params: {
    title: string;
    goal: string;
    intervalMinutes: number;
    notifySelfChat?: boolean;
  }): AgentScheduleItem {
    const interval = Math.max(15, Math.min(10080, Math.round(params.intervalMinutes || 60)));
    const item: AgentScheduleItem = {
      id: `sched_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      title: String(params.title || params.goal).slice(0, 80),
      goal: String(params.goal).slice(0, 400),
      intervalMinutes: interval,
      enabled: true,
      notifySelfChat: params.notifySelfChat !== false,
      lastRunAt: null,
      nextRunAt: new Date(Date.now() + interval * 60_000).toISOString(),
      lastSummary: null,
      createdAt: new Date().toISOString(),
    };
    this.schedules.unshift(item);
    this.saveSchedules();
    return item;
  }

  public toggleSchedule(id: string): AgentScheduleItem | null {
    const item = this.schedules.find((s) => s.id === id);
    if (!item) return null;
    item.enabled = !item.enabled;
    if (item.enabled && Date.parse(item.nextRunAt) <= Date.now()) {
      item.nextRunAt = new Date(Date.now() + item.intervalMinutes * 60_000).toISOString();
    }
    this.saveSchedules();
    return item;
  }

  public deleteSchedule(id: string): boolean {
    const before = this.schedules.length;
    this.schedules = this.schedules.filter((s) => s.id !== id);
    if (this.schedules.length !== before) {
      this.saveSchedules();
      return true;
    }
    return false;
  }

  public getSnapshot() {
    return {
      isRunning: Boolean(this.activeRunId),
      activeRunId: this.activeRunId,
      runs: this.runs.slice(0, 15),
      schedules: this.schedules,
      firestoreDiagnostics: getFirestoreAdminDiagnostics(),
    };
  }

  private async executeToolCall(
    toolName: string,
    args: Record<string, unknown>
  ): Promise<{ ok: boolean; summary: string; data: Record<string, unknown> }> {
    try {
      switch (toolName) {
        case 'web_search': {
          const query = String(args.query || '').trim();
          const maxSites = Math.max(1, Math.min(6, Number(args.maxSites || 4)));
          const res = await this.adapters.outreach.runResearch({ query, maxSites });
          return {
            ok: true,
            summary: `${res.research.providerUsed}: ${res.leads.length} sites, ${res.research.emailsFound} emails, ${res.research.phonesFound} phones`,
            data: {
              providerUsed: res.research.providerUsed,
              summary: res.research.summary,
              leads: res.leads.slice(0, 8).map((l) => ({
                name: l.name,
                url: l.sourceUrl,
                emails: l.emails,
                phones: l.phones,
              })),
            },
          };
        }

        case 'smart_read_url': {
          const urls = Array.isArray(args.urls) ? args.urls.map(String).filter(Boolean).slice(0, 5) : [];
          const topic = String(args.topic || 'Autonomous URL Read');
          const preferMobile = Boolean(args.preferMobileOffload);

          if (preferMobile && this.adapters.offloadQueue.hasActiveWorker() && urls.length > 0) {
            const mobileResults: unknown[] = [];
            for (const url of urls.slice(0, 2)) {
              const job = this.adapters.offloadQueue.enqueueJob('scrape_url', { url, topic });
              const done = await this.adapters.offloadQueue.waitForJob(job.id, 14_000);
              if (done?.status === 'completed' && done.result) {
                const lead = this.adapters.outreach.ingestExternalLead({
                  name: typeof done.result.title === 'string' ? done.result.title : url,
                  sourceUrl: url,
                  topic,
                  emails: Array.isArray(done.result.emails) ? done.result.emails.map(String) : [],
                  phones: Array.isArray(done.result.phones) ? done.result.phones.map(String) : [],
                  snippet: typeof done.result.snippet === 'string' ? done.result.snippet : '',
                });
                mobileResults.push({
                  source: 'mobile_pwa_offload',
                  url: lead.sourceUrl,
                  emails: lead.emails,
                  phones: lead.phones,
                });
              }
            }
            if (mobileResults.length > 0) {
              return {
                ok: true,
                summary: `Mobile PWA Offload scanned ${mobileResults.length} URL(s) using phone data.`,
                data: { leads: mobileResults },
              };
            }
          }

          const res = await this.adapters.outreach.scrapeUrls({ urlsText: urls.join('\n'), topic });
          // If server fetch yielded errors and Mobile PWA Worker is online, transparently retry failed URLs on phone!
          if (res.leads.length === 0 && res.errors.length > 0 && this.adapters.offloadQueue.hasActiveWorker()) {
            const recovered: unknown[] = [];
            for (const url of urls.slice(0, 2)) {
              const job = this.adapters.offloadQueue.enqueueJob('scrape_url', { url, topic });
              const done = await this.adapters.offloadQueue.waitForJob(job.id, 14_000);
              if (done?.status === 'completed' && done.result) {
                const lead = this.adapters.outreach.ingestExternalLead({
                  name: typeof done.result.title === 'string' ? done.result.title : url,
                  sourceUrl: url,
                  topic,
                  emails: Array.isArray(done.result.emails) ? done.result.emails.map(String) : [],
                  phones: Array.isArray(done.result.phones) ? done.result.phones.map(String) : [],
                  snippet: typeof done.result.snippet === 'string' ? done.result.snippet : '',
                });
                recovered.push(lead);
              }
            }
            if (recovered.length > 0) {
              return {
                ok: true,
                summary: `Recovered ${recovered.length} URL(s) via Mobile PWA Offload Worker.`,
                data: { leads: recovered },
              };
            }
          }

          return {
            ok: true,
            summary: `Scanned ${res.leads.length} URL(s): ${res.research.emailsFound} emails, ${res.research.phonesFound} phones`,
            data: {
              leads: res.leads.map((l) => ({
                name: l.name,
                url: l.sourceUrl,
                emails: l.emails,
                phones: l.phones,
              })),
              errors: res.errors,
            },
          };
        }

        case 'verify_whatsapp_leads': {
          const res = await this.adapters.outreach.verifyWhatsappLeads();
          return {
            ok: true,
            summary: `Checked ${res.checkedCount} numbers -> ${res.activeFound} active on WhatsApp`,
            data: res,
          };
        }

        case 'send_whatsapp_message': {
          const messageText = String(args.messageText || '').trim();
          const excludePhonesRaw = Array.isArray(args.excludePhones) ? args.excludePhones.map(String) : [];
          const normalizedExcludes = excludePhonesRaw.map(normalizePhone).filter((p) => p.length >= 7);

          if (normalizedExcludes.length > 0) {
            await this.adapters.upsertContactPolicies(
              normalizedExcludes.map((pn) => ({
                jid: `${pn}@s.whatsapp.net`,
                phone: pn,
                name: `+${pn}`,
                mode: 'mute_ai' as ContactPolicyMode,
                note: 'Excluded by Autonomous Agent command',
              }))
            );
          }

          const targetInputs = Array.isArray(args.targetPhonesOrNames)
            ? args.targetPhonesOrNames.map(String).filter(Boolean)
            : [];
          const useLeads = Boolean(args.useCollectedLeads);
          const maxCount = Math.max(1, Math.min(15, Number(args.maxCount || 8)));

          if (useLeads && targetInputs.length === 0) {
            const res = await this.adapters.outreach.sendWhatsappOutreach({
              body: messageText,
              excludePhones: normalizedExcludes,
              useCollectedLeads: true,
              maxCount,
            });
            return {
              ok: !res.error,
              summary: res.error || `WA Outreach: queued=${res.queued}, sent=${res.sentCount}, totalTargets=${res.totalTargets}, skippedMuted=${res.skippedMuted}`,
              data: res as unknown as Record<string, unknown>,
            };
          }

          const contacts = this.adapters.getDirectoryContacts();
          const knownGroups = this.adapters.getKnownGroups();
          const normalizeFuzzy = (s: string) =>
            String(s || '')
              .toLowerCase()
              .replace(/[\uFE00-\uFE0F\u200D]/g, '')
              .replace(/[^\p{L}\p{M}\p{N}\s]/gu, ' ')
              .replace(/ৎ/g, 'ত')
              .replace(/ড়/g, 'র')
              .replace(/ঢ়/g, 'র')
              .replace(/য়/g, 'য')
              .replace(/\s+/g, ' ')
              .trim();
          const findFuzzyGroup = (q: string) => {
            const ql = q.toLowerCase();
            const qf = normalizeFuzzy(q);
            return (
              knownGroups.find((g) => g.jid.toLowerCase() === ql) ||
              knownGroups.find((g) => g.name && (g.name.toLowerCase().includes(ql) || ql.includes(g.name.toLowerCase()))) ||
              knownGroups.find((g) => {
                const gf = normalizeFuzzy(g.name);
                return gf.length >= 2 && qf.length >= 2 && (gf.includes(qf) || qf.includes(gf));
              })
            );
          };

          const targets: Array<{ jid: string; phone: string; name: string }> = [];
          const seen = new Set<string>();

          for (const rawTarget of targetInputs) {
            if (rawTarget.endsWith('@g.us')) {
              const g = knownGroups.find((grp) => grp.jid === rawTarget);
              if (!seen.has(rawTarget)) {
                seen.add(rawTarget);
                targets.push({ jid: rawTarget, phone: '', name: g?.name || rawTarget });
              }
              continue;
            }
            const norm = normalizePhone(rawTarget);
            if (norm.length >= 7) {
              const key = norm.slice(-10);
              if (normalizedExcludes.some((ex) => ex.slice(-10) === key) || seen.has(key)) continue;
              seen.add(key);
              const existing = contacts.find((c) => normalizePhone(c.phone || c.jid).slice(-10) === key);
              targets.push({
                jid: existing?.jid || `${norm}@s.whatsapp.net`,
                phone: norm,
                name: existing?.name || `+${norm}`,
              });
            } else {
              const lowerName = rawTarget.toLowerCase();
              const match = contacts.find((c) => c.name.toLowerCase().includes(lowerName));
              if (match) {
                const pn = normalizePhone(match.phone || match.jid);
                const key = pn.slice(-10) || match.jid;
                if (normalizedExcludes.some((ex) => ex.slice(-10) === key) || seen.has(key)) continue;
                seen.add(key);
                targets.push({ jid: match.jid, phone: pn, name: match.name });
              } else {
                const grpMatch = findFuzzyGroup(rawTarget);
                if (grpMatch && !seen.has(grpMatch.jid)) {
                  seen.add(grpMatch.jid);
                  targets.push({ jid: grpMatch.jid, phone: '', name: grpMatch.name });
                }
              }
            }
          }

          if (targets.length === 0) {
            return {
              ok: false,
              summary: 'No matching non-excluded WhatsApp targets resolved.',
              data: { targetsCount: 0, excludedCount: normalizedExcludes.length },
            };
          }

          const dispatched = await this.adapters.dispatchDirectDm({
            targets: targets.slice(0, maxCount),
            messageText,
            originalInstruction: String(args.originalInstruction || messageText || 'Autonomous Agent WhatsApp Dispatch'),
            autoContextCraft: typeof args.autoContextCraft === 'boolean' ? args.autoContextCraft : undefined,
            strictLiteral: args.strictLiteral === true,
          });
          const deliveredOrDrafted = dispatched.deliveredCount + dispatched.draftCount > 0;
          return {
            ok: deliveredOrDrafted,
            summary: deliveredOrDrafted
              ? `Delivered ${dispatched.deliveredCount}, drafted ${dispatched.draftCount} (${dispatched.targetLabels.join(', ')})`
              : `Failed to deliver WhatsApp message to ${dispatched.targetLabels.join(', ') || 'target'}.`,
            data: dispatched as unknown as Record<string, unknown>,
          };
        }

        case 'resume_and_reply_chat': {
          if (!this.adapters.resumeAndReplyChat) {
            return { ok: false, summary: 'Resume & reply adapter not wired.', data: {} };
          }
          const res = await this.adapters.resumeAndReplyChat({
            targetPhoneOrName: typeof args.targetPhoneOrName === 'string' ? args.targetPhoneOrName.trim() : undefined,
            instruction: typeof args.instruction === 'string' ? args.instruction.trim() : undefined,
            replyToLastSms: args.replyToLastSms !== false,
            bypassApproval: true,
          });
          return {
            ok: res.ok,
            summary: res.message,
            data: res as unknown as Record<string, unknown>,
          };
        }

        case 'send_email_outreach': {
          const subject = String(args.subject || '').trim();
          const body = String(args.body || '').trim();
          const directEmails = Array.isArray(args.targetEmails)
            ? args.targetEmails.map((e) => String(e).trim().toLowerCase()).filter((e) => e.includes('@'))
            : [];
          const useCollectedLeads = args.useCollectedLeads === true || directEmails.length === 0;
          const maxCount = Math.max(1, Math.min(15, Number(args.maxCount || 5)));

          const res = await this.adapters.outreach.sendEmailOutreach({
            subject,
            body,
            directEmails,
            useCollectedLeads,
            maxCount,
          });
          return {
            ok: res.sentCount > 0 && !res.error,
            summary: res.error || `Email (${res.providerUsed}): sent=${res.sentCount}, failed=${res.failedCount}`,
            data: res as unknown as Record<string, unknown>,
          };
        }

        case 'manage_whatsapp_groups': {
          const action = String(args.action || 'list');
          const groups = this.adapters.getKnownGroups();
          if (action === 'list') {
            return {
              ok: true,
              summary: `Found ${groups.length} WhatsApp group(s)`,
              data: { groups: groups.slice(0, 12).map((g) => ({ jid: g.jid, name: g.name, membersCount: g.members?.length || 0 })) },
            };
          }
          const rawGroupQuery = String(args.groupNameOrJid || '').trim();
          const groupQuery = rawGroupQuery.toLowerCase();
          const isAllGroups =
            groupQuery === 'all' ||
            groupQuery === '__all__' ||
            groupQuery === 'all groups' ||
            /(?:সব\s*(?:গুলো)?\s*(?:গ্রুপ|গুরুপ)|সকল\s*গ্রুপ|অল\s*গ্রুপ|every\s*group)/iu.test(groupQuery);

          const normalizeGroupFuzzy = (s: string) =>
            s
              .toLowerCase()
              .replace(/[\uFE00-\uFE0F\u200D]/g, '')
              .replace(/[^\p{L}\p{M}\p{N}\s]/gu, ' ')
              .replace(/ৎ/g, 'ত')
              .replace(/ড়/g, 'র')
              .replace(/ঢ়/g, 'র')
              .replace(/য়/g, 'য')
              .replace(/\s+/g, ' ')
              .trim();

          const qFuzzy = normalizeGroupFuzzy(rawGroupQuery);
          const group = isAllGroups
            ? { jid: '__all__', name: 'All Groups (সব গ্রুপ)', members: [] }
            : groups.find((g) => g.jid.toLowerCase() === groupQuery || g.name.toLowerCase().includes(groupQuery)) ||
              groups.find((g) => {
                const gf = normalizeGroupFuzzy(g.name);
                return gf.length >= 2 && qFuzzy.length >= 2 && (gf.includes(qFuzzy) || qFuzzy.includes(gf));
              });
          if (!group) {
            return { ok: false, summary: `Group "${args.groupNameOrJid}" not found.`, data: {} };
          }
          if (action === 'kick_member') {
            if (isAllGroups) return { ok: false, summary: 'Specify a single group for kick_member.', data: {} };
            const target = String(args.targetPhoneOrName || '').trim();
            if (this.adapters.groupModerationAction) {
              const r = await this.adapters.groupModerationAction({
                action: 'kick',
                groupJid: group.jid,
                groupName: group.name,
                targetPhoneOrName: target,
              });
              return { ok: r.ok, summary: r.message, data: r as unknown as Record<string, unknown> };
            }
            const k = await this.adapters.kickGroupMember({ groupJid: group.jid, groupName: group.name, targetPhoneOrName: target });
            return { ok: k.ok, summary: k.reason, data: k as unknown as Record<string, unknown> };
          }
          if (
            action === 'add_member' ||
            action === 'promote_member' ||
            action === 'demote_member' ||
            action === 'warn_member' ||
            action === 'reset_warn' ||
            action === 'mute_lock' ||
            action === 'unmute_unlock' ||
            action === 'tagall' ||
            action === 'hidetag' ||
            action === 'group_summary' ||
            action === 'set_antisticker' ||
            action === 'set_antibad'
          ) {
            if (!this.adapters.groupModerationAction) {
              return { ok: false, summary: `Group moderation adapter not wired for "${action}".`, data: {} };
            }
            const mappedAction =
              action === 'add_member'
                ? 'add'
                : action === 'promote_member'
                  ? 'promote'
                  : action === 'demote_member'
                    ? 'demote'
                    : action === 'warn_member'
                      ? 'warn'
                      : action === 'reset_warn'
                        ? 'resetwarn'
                        : action === 'set_antisticker'
                          ? args.enabled === false
                            ? 'antisticker_off'
                            : 'antisticker_on'
                          : action === 'set_antibad'
                            ? args.enabled === false
                              ? 'antibad_off'
                              : 'antibad_on'
                            : action;
            const r = await this.adapters.groupModerationAction({
              action: mappedAction,
              groupJid: group.jid,
              groupName: group.name,
              targetPhoneOrName: String(args.targetPhoneOrName || '').trim(),
              extraText: String(args.messageText || '').trim(),
            });
            return { ok: r.ok, summary: r.message, data: r as unknown as Record<string, unknown> };
          }
          if (action === 'mute_member') {
            if (isAllGroups) return { ok: false, summary: 'Specify a single group for mute_member.', data: {} };
            const target = String(args.targetPhoneOrName || '').trim();
            const pn = normalizePhone(target);
            const matched = (group.members || []).find(
              (m) => (pn && normalizePhone(m.phone || m.jid).slice(-10) === pn.slice(-10)) || m.name.toLowerCase().includes(target.toLowerCase())
            );
            const finalPhone = normalizePhone(matched?.phone || pn);
            if (!finalPhone) return { ok: false, summary: 'Member not found for mute.', data: {} };
            await this.adapters.upsertContactPolicies([
              { jid: matched?.jid || `${finalPhone}@s.whatsapp.net`, phone: finalPhone, name: matched?.name || `+${finalPhone}`, mode: 'mute_ai', note: `Muted in ${group.name}` },
            ]);
            return { ok: true, summary: `Muted ${matched?.name || finalPhone} across DM & Group AI.`, data: { phone: finalPhone } };
          }
          if (action === 'set_antilink') {
            const cfg = this.adapters.getBotConfig();
            const enabled = args.enabled !== false;
            if (this.adapters.liquidControl) {
              this.lastCapturedSnapshotId = this.adapters.liquidControl.captureSnapshot(
                cfg as unknown as Record<string, unknown>,
                `Anti-Link in ${group.name} -> ${enabled ? 'ON' : 'OFF'}`,
                [`Anti-Link (${group.name})`]
              );
            }
            const nextMap: Record<string, boolean> = { ...(cfg.antilinkGroups || {}) };
            if (isAllGroups) {
              nextMap['__all__'] = enabled;
              for (const g of groups) nextMap[g.jid] = enabled;
            } else {
              nextMap[group.jid] = enabled;
            }
            await this.adapters.updateSystemSettings({ antilinkGroups: nextMap });
            return { ok: true, summary: `Anti-Link in ${group.name} -> ${enabled ? 'ON' : 'OFF'}`, data: { groupName: group.name, enabled, snapshotId: this.lastCapturedSnapshotId } };
          }
          if (action === 'set_group_ai') {
            const cfg = this.adapters.getBotConfig();
            const enabled = args.enabled !== false;
            if (this.adapters.liquidControl) {
              this.lastCapturedSnapshotId = this.adapters.liquidControl.captureSnapshot(
                cfg as unknown as Record<string, unknown>,
                `Group AI in ${group.name} -> ${enabled ? 'ON' : 'OFF'}`,
                [`Group AI (${group.name})`]
              );
            }
            const nextMap: Record<string, boolean> = { ...(cfg.groupAiGroups || {}) };
            if (isAllGroups) {
              nextMap['__all__'] = enabled;
              for (const g of groups) nextMap[g.jid] = enabled;
            } else {
              nextMap[group.jid] = enabled;
            }
            await this.adapters.updateSystemSettings({
              ...(enabled ? { groupAiEnabled: true } : {}),
              groupAiGroups: nextMap,
            });
            return {
              ok: true,
              summary: `Group AI in ${group.name} -> ${enabled ? 'ON (Master also ON)' : 'OFF'}`,
              data: { groupName: group.name, enabled, snapshotId: this.lastCapturedSnapshotId },
            };
          }
          if (action === 'group_mention') {
            if (isAllGroups) return { ok: false, summary: 'Specify a single group for group_mention.', data: {} };
            const msg = String(args.messageText || 'সবাই একটু খেয়াল করুন।');
            const res = await this.adapters.dispatchGroupMention({
              groupJid: group.jid,
              groupName: group.name,
              members: (group.members || []).slice(0, 15),
              messageText: msg,
              originalInstruction: 'Autonomous Group Mention',
            });
            return {
              ok: res.deliveredLive || this.adapters.getBotStatus() !== 'connected',
              summary: res.deliveredLive
                ? `Mentioned ${res.mentionedCount} members in ${res.groupName}`
                : `Group mention drafted/failed for ${res.groupName}`,
              data: res as unknown as Record<string, unknown>,
            };
          }
          return { ok: false, summary: `Unknown group action: ${action}`, data: {} };
        }

        case 'read_inbox_and_system': {
          const cfg = this.adapters.getBotConfig();
          const outreach = this.adapters.outreach.getSummary();
          const unread = this.adapters.getUnreadNotes();
          const memories = this.adapters.getRecentMemories();
          const ping = this.adapters.getSelfPingStats();
          const watchdog = this.adapters.getWatchdog()?.getStatus();
          const offload = this.adapters.offloadQueue.getStatusSnapshot();
          const firestore = getFirestoreAdminDiagnostics();
          const fullControls = getFullControlSnapshot(cfg as AssistantConfigFields & Record<string, unknown>, {
            geminiKeysCount: this.adapters.geminiPool.getStats().configuredKeysCount,
            openRouterKeysCount: this.adapters.openRouterReader.getStats().configuredKeysCount,
          });
          return {
            ok: true,
            summary: `Bot=${this.adapters.getBotStatus()}, ON=${fullControls.totalOn}, OFF=${fullControls.totalOff}, EstSpeed=${fullControls.estimatedInstantReplySec}, RAM=${this.adapters.getMemoryRssMb()}MB`,
            data: {
              botStatus: this.adapters.getBotStatus(),
              memoryRssMb: this.adapters.getMemoryRssMb(),
              controlsSummary: {
                totalOn: fullControls.totalOn,
                totalOff: fullControls.totalOff,
                onList: fullControls.onList,
                offList: fullControls.offList,
                estimatedInstantReplySec: fullControls.estimatedInstantReplySec,
                optimizedReplySec: fullControls.optimizedReplySec,
                potentialSavedSec: fullControls.potentialSavedSec,
                speedTipsBn: fullControls.speedTipsBn,
              },
              assistantTone: cfg.assistantTone,
              dailyReplyLimit: cfg.dailyReplyLimit,
              selfPing: ping,
              watchdog: watchdog ? { enabled: watchdog.enabled, cycleCount: watchdog.cycleCount, totalHealsApplied: watchdog.totalHealsApplied } : null,
              mobileOffloadWorkers: offload.activeWorkers.length,
              firestore,
              emailSenders: outreach.senders.map((s) => ({ email: s.email, active: s.active, type: s.type })),
              unreadNotes: unread.slice(0, 8).map((n) => ({ contactName: n.contactName, urgency: n.urgency, summary: n.summary })),
              recentMemories: memories.slice(0, 6).map((m) => ({ contactName: m.contactName, lastSummary: m.lastSummary })),
              leadsSample: outreach.leads.slice(0, 8).map((l) => ({ name: l.name, domain: l.domain, emails: l.emails, phones: l.phones, waVerified: l.whatsappVerifiedPhones })),
            },
          };
        }

        case 'configure_system_and_email': {
          const cfg = this.adapters.getBotConfig() as AssistantConfigFields & Record<string, unknown>;
          const { patch, warnings, changedLabels } = buildPatchFromInput(
            args as unknown as ControlPatchInput,
            cfg
          );

          if (warnings.length > 0 && args.confirmedOverride !== true) {
            return {
              ok: true,
              summary: `Tradeoff warning before applying (${changedLabels.join(', ')}): ${warnings.join(' | ')}`,
              data: {
                applied: false,
                needsConfirmation: true,
                warnings,
                proposedChanges: changedLabels,
                instruction: 'Explain these potential downsides briefly in Bengali, and tell the owner that replying "তারপরও করো" / "করো" will execute it immediately without resistance.',
              },
            };
          }

          let snapshotId: string | null = null;
          if (Object.keys(patch).length > 0) {
            if (this.adapters.liquidControl) {
              snapshotId = this.adapters.liquidControl.captureSnapshot(
                cfg as unknown as Record<string, unknown>,
                `Settings update: ${changedLabels.join(', ') || 'custom'}`,
                changedLabels
              );
              this.lastCapturedSnapshotId = snapshotId;
            }
            await this.adapters.updateSystemSettings(patch as Partial<AssistantConfigFields>);
          }
          let switched: string | null = null;
          if (typeof args.switchEmailSender === 'string' && args.switchEmailSender.trim()) {
            const p = this.adapters.outreach.switchEmailSender(args.switchEmailSender.trim());
            switched = p ? p.email : 'not_found';
          }
          const updatedSnapshot = getFullControlSnapshot({ ...cfg, ...patch });
          return {
            ok: true,
            summary: `Updated (${changedLabels.join(', ') || 'none'})${switched ? `, sender=${switched}` : ''}${snapshotId ? ' [backup saved]' : ''}`,
            data: {
              applied: true,
              changedLabels,
              warningsNoted: warnings,
              switched,
              snapshotId,
              estimatedInstantReplySec: updatedSnapshot.estimatedInstantReplySec,
            },
          };
        }

        case 'schedule_autonomous_mission': {
          const title = String(args.title || 'Autonomous Task').trim();
          const goal = String(args.goal || '').trim();
          const intervalMinutes = Number(args.intervalMinutes || 60);
          const item = this.createSchedule({ title, goal, intervalMinutes, notifySelfChat: true });
          return {
            ok: true,
            summary: `Scheduled "${item.title}" every ${item.intervalMinutes} min`,
            data: { id: item.id, nextRunAt: item.nextRunAt },
          };
        }

        case 'run_self_heal_now': {
          const wd = this.adapters.getWatchdog();
          if (!wd) return { ok: false, summary: 'Watchdog not initialized', data: {} };
          const ev: WatchdogHealEvent = await wd.runHealCycle('manual');
          return {
            ok: ev.ok,
            summary: `Heal complete (${ev.rssBeforeMb}->${ev.rssAfterMb}MB): ${ev.actionsTaken.join(', ')}`,
            data: ev as unknown as Record<string, unknown>,
          };
        }

        case 'chrome_vault_inspect': {
          const chrome = this.adapters.getChromeAgent?.();
          if (!chrome) return { ok: false, summary: 'Chrome Hands & Feet engine not initialized.', data: {} };
          const snap = await chrome.getStatusSnapshot();
          return {
            ok: true,
            summary: `Chrome backend=${snap.backendMode}, savedAccounts=${snap.accounts.length}, activeUrl=${snap.currentUrl || 'none'}`,
            data: {
              backendMode: snap.backendMode,
              companionOnline: snap.companionOnline,
              currentUrl: snap.currentUrl,
              savedAccounts: snap.accounts.map((a) => ({
                id: a.id,
                label: a.label,
                domain: a.domain,
                username: a.username,
              })),
              identityConfigured: Boolean(snap.identity.defaultEmail || snap.identity.fullName),
              waitingTask: snap.activeTask?.status === 'waiting_human_input' ? snap.activeTask : null,
            },
          };
        }

        case 'chrome_browser_task': {
          const chrome = this.adapters.getChromeAgent?.();
          if (!chrome) return { ok: false, summary: 'Chrome Hands & Feet engine not initialized.', data: {} };
          const task = await chrome.executeBrowserTask({
            goal: String(args.goal || '').trim(),
            startUrl: typeof args.startUrl === 'string' && args.startUrl.trim() ? args.startUrl.trim() : undefined,
            source: 'agent',
            resumeTaskId: typeof args.resumeTaskId === 'string' && args.resumeTaskId.trim() ? args.resumeTaskId.trim() : undefined,
            humanReply: typeof args.humanReply === 'string' && args.humanReply.trim() ? args.humanReply.trim() : undefined,
            maxWallClockMs: 50_000,
          });
          return {
            ok: task.status === 'completed' || task.status === 'waiting_human_input',
            summary: `${task.status}: ${task.finalSummary}`,
            data: {
              taskId: task.id,
              status: task.status,
              currentUrl: task.currentUrl,
              pauseKind: task.pauseKind,
              pauseReasonBn: task.pauseReasonBn,
              stepsCount: task.steps.length,
              finalSummary: task.finalSummary,
            },
          };
        }

        case 'scan_chat_history': {
          const mode = String(args.mode || 'chat').toLowerCase();
          if (mode === 'list_all' || !String(args.targetQuery || '').trim()) {
            if (!this.adapters.listAllScannedChats) {
              return { ok: false, summary: 'Chat scanner index adapter not wired.', data: {} };
            }
            const overview = await this.adapters.listAllScannedChats();
            return {
              ok: true,
              summary: `Scanned ${overview.totalChats} chat box(es): ${overview.privateChats} private, ${overview.groupChats} group, ${overview.totalMessages} total messages.`,
              data: overview as unknown as Record<string, unknown>,
            };
          }
          if (!this.adapters.scanContactOrChat) {
            return { ok: false, summary: 'Chat scanner adapter not wired.', data: {} };
          }
          const result = await this.adapters.scanContactOrChat({
            query: String(args.targetQuery || '').trim(),
            speakerA: typeof args.speakerA === 'string' ? args.speakerA.trim() : undefined,
            speakerB: typeof args.speakerB === 'string' ? args.speakerB.trim() : undefined,
            searchText: typeof args.searchText === 'string' ? args.searchText.trim() : undefined,
          });
          if (!result.found) {
            return {
              ok: false,
              summary: result.reason || `No chat box matched "${args.targetQuery}".`,
              data: result as unknown as Record<string, unknown>,
            };
          }
          return {
            ok: true,
            summary: `Scanned "${result.chatName}" (${result.kind}): ${result.totalMessages} message(s), ${(result.speakers || []).length} speaker(s).`,
            data: result as unknown as Record<string, unknown>,
          };
        }

        case 'check_api_health': {
          if (!this.adapters.checkAllAiProvidersLive) {
            return { ok: false, summary: 'Live API health check adapter not wired.', data: {} };
          }
          const report = await this.adapters.checkAllAiProvidersLive();
          const summaryParts: string[] = [];
          for (const k of ['gemini', 'groq', 'openRouter', 'huggingFace'] as const) {
            const p = report[k] as { ok?: boolean; displayName?: string; latencyMs?: number; error?: string } | undefined;
            if (!p) continue;
            summaryParts.push(`${p.displayName || k}: ${p.ok ? `OK (${p.latencyMs ?? 0}ms)` : `FAIL (${(p.error || 'err').slice(0, 70)})`}`);
          }
          return {
            ok: true,
            summary: summaryParts.join(' | '),
            data: report,
          };
        }

        case 'rollback_settings': {
          const liquid = this.adapters.liquidControl;
          if (!liquid) {
            return { ok: false, summary: 'Dynamic Liquid snapshot engine not wired.', data: {} };
          }
          const action = String(args.action || 'undo_last').toLowerCase();
          if (action === 'list_snapshots') {
            const snaps = liquid.listSnapshots();
            return {
              ok: true,
              summary: `${snaps.length} rollback snapshot(s) available.`,
              data: { snapshots: snaps },
            };
          }
          if (!this.adapters.restoreBotConfig) {
            return { ok: false, summary: 'Config restore adapter not wired.', data: {} };
          }
          const restored =
            action === 'restore_id' && typeof args.snapshotId === 'string' && args.snapshotId.trim()
              ? liquid.rollbackTo(args.snapshotId.trim())
              : liquid.rollbackLast();
          if (!restored) {
            return { ok: false, summary: 'No matching rollback snapshot found to restore.', data: { snapshotsCount: liquid.listSnapshots().length } };
          }
          await this.adapters.restoreBotConfig(restored.config);
          return {
            ok: true,
            summary: `Restored settings from snapshot "${restored.snapshot.reason}" (${restored.snapshot.createdAt}).`,
            data: { restoredSnapshot: restored.snapshot, remainingSnapshots: liquid.listSnapshots().length },
          };
        }

        case 'liquid_control_status': {
          const liquid = this.adapters.liquidControl;
          if (!liquid) {
            return { ok: false, summary: 'Dynamic Liquid Control Engine not wired.', data: {} };
          }
          const snap = liquid.getStatusSnapshot({
            gemini: this.adapters.geminiPool.hasKeys(),
            openrouter: this.adapters.openRouterReader.hasKeys(),
            groq: Boolean(this.adapters.groqReader?.hasKeys()),
            huggingface: Boolean(this.adapters.huggingFaceReader?.hasKeys()),
          });
          const readyList = snap.routerRanking.filter((r) => r.status === 'ready').map((r) => r.provider);
          return {
            ok: true,
            summary: `Dynamic Liquid active | ${snap.permanentPolicies.length} locked guards | DM/Group isolated=true | Ready routers: ${readyList.join(', ') || 'none'} | Snapshots=${snap.snapshotsCount}`,
            data: snap as unknown as Record<string, unknown>,
          };
        }

        case 'settings_reset': {
          if (!this.adapters.resetSafeDefaults) {
            return { ok: false, summary: 'Safe defaults reset adapter not wired.', data: {} };
          }
          const res = await this.adapters.resetSafeDefaults();
          if (res.snapshotId) {
            this.lastCapturedSnapshotId = res.snapshotId;
          }
          return {
            ok: true,
            summary: `Settings reset to safe defaults (${res.changedLabels.length} field(s) reset; contacts/schedules/groups preserved)${res.snapshotId ? ' [backup saved]' : ''}.`,
            data: res as unknown as Record<string, unknown>,
          };
        }

        case 'generate_image': {
          if (!this.adapters.generateAndSendImage) {
            return { ok: false, summary: 'Image generator adapter not wired.', data: {} };
          }
          const prompt = String(args.prompt || '').trim();
          const sendToSelfChat = args.sendToSelfChat !== false;
          const imgRes = await this.adapters.generateAndSendImage({ prompt, sendToSelfChat });
          return {
            ok: imgRes.ok,
            summary: imgRes.message,
            data: imgRes as unknown as Record<string, unknown>,
          };
        }

        case 'algo_status': {
          const algo = this.adapters.getAlgoStatus ? this.adapters.getAlgoStatus() : null;
          const pending = this.adapters.getPendingApprovals
            ? this.adapters.getPendingApprovals().filter((a) => a.status === 'pending')
            : [];
          return {
            ok: true,
            summary: algo
              ? `Adaptive status read | pendingApprovals=${pending.length}`
              : `Adaptive adapter unavailable | pendingApprovals=${pending.length}`,
            data: {
              adaptive: algo,
              pendingApprovalsCount: pending.length,
              pendingApprovalsSample: pending.slice(0, 6).map((a) => ({
                id: a.id,
                contactName: a.contactName,
                reason: a.reason,
                createdAt: a.createdAt,
              })),
            },
          };
        }

        case 'send_approval_card': {
          if (!this.adapters.sendApprovalCard) {
            return { ok: false, summary: 'WhatsApp Approval Card adapter not wired.', data: {} };
          }
          const cardRes = await this.adapters.sendApprovalCard({
            approvalId: typeof args.approvalId === 'string' ? args.approvalId.trim() : undefined,
            targetLabel: typeof args.targetLabel === 'string' ? args.targetLabel.trim() : undefined,
            draftText: typeof args.draftText === 'string' ? args.draftText.trim() : undefined,
            reason: typeof args.reason === 'string' ? args.reason.trim() : undefined,
          });
          return {
            ok: cardRes.ok,
            summary: cardRes.message,
            data: cardRes as unknown as Record<string, unknown>,
          };
        }

        case 'start_conversational_mission': {
          if (!this.adapters.startConversationalMission) {
            return { ok: false, summary: 'Conversational mission adapter not wired.', data: {} };
          }
          const mRes = await this.adapters.startConversationalMission({
            targetPhoneOrNameOrGroup: String(args.targetPhoneOrNameOrGroup || '').trim(),
            goal: String(args.goal || '').trim(),
            scope:
              args.scope === 'dm' || args.scope === 'group_funnel' || args.scope === 'auto'
                ? args.scope
                : 'auto',
            channelUrl: typeof args.channelUrl === 'string' ? args.channelUrl.trim() : undefined,
            languageStyle:
              args.languageStyle === 'banglish_bangla_mix' || args.languageStyle === 'adaptive_mirror'
                ? args.languageStyle
                : 'english_banglish_mix',
            microBurstEnabled: typeof args.microBurstEnabled === 'boolean' ? args.microBurstEnabled : true,
            autoDmWarmResponders: typeof args.autoDmWarmResponders === 'boolean' ? args.autoDmWarmResponders : true,
          });
          return {
            ok: mRes.ok,
            summary: mRes.summaryText,
            data: mRes as unknown as Record<string, unknown>,
          };
        }

        case 'manage_conversational_missions': {
          if (!this.adapters.manageConversationalMissions) {
            return { ok: false, summary: 'Conversational mission manager not wired.', data: {} };
          }
          const act = String(args.action || 'list').trim().toLowerCase() as
            | 'list'
            | 'pause'
            | 'resume'
            | 'complete'
            | 'delete';
          const res = await this.adapters.manageConversationalMissions({
            action: act,
            missionIdOrTarget:
              typeof args.missionIdOrTarget === 'string' ? args.missionIdOrTarget.trim() : undefined,
          });
          return {
            ok: res.ok,
            summary: res.summaryText,
            data: res as unknown as Record<string, unknown>,
          };
        }

        default:
          return { ok: false, summary: `Unknown tool: ${toolName}`, data: {} };
      }
    } catch (err) {
      return {
        ok: false,
        summary: `Tool error: ${redactSecretsString((err as Error).message).slice(0, 160)}`,
        data: { error: redactSecretsString((err as Error).message) },
      };
    }
  }

  /**
   * Central safety wrapper enforced on every single tool invocation:
   *  1. Allowlist check
   *  2. Input validation
   *  3. Loop-Breaker (stops identical tool + args repeated >= 2x)
   *  4. Approval Gate (riskLevel === 'approval' -> 101_pending_approval_queue)
   *  5. Idempotency Action Lock (prevents duplicate write execution)
   *  6. Deep secret redaction + step trace recording
   */
  public async executeGuardedToolCall(
    toolName: string,
    args: Record<string, unknown>,
    loopBreaker: ToolLoopBreaker,
    run: AgentRunRecord,
    options?: { dryRun?: boolean }
  ): Promise<{
    ok: boolean;
    summary: string;
    data: Record<string, unknown>;
    riskLevel: AgentToolRiskLevel;
    latencyMs: number;
    loopBreakerTripped?: boolean;
    queuedForApproval?: boolean;
    dryRunSimulated?: boolean;
  }> {
    const startedAt = Date.now();
    const spec = getRegisteredTool(toolName);
    const safeArgsPreview = compactJsonForContext(args || {}, 160);

    const recordStep = (payload: {
      riskLevel: AgentToolRiskLevel;
      ok: boolean;
      summary: string;
      queuedForApproval?: boolean;
    }) => {
      const latencyMs = Date.now() - startedAt;
      const cleanSummary = redactSecretsString(payload.summary).slice(0, 220);
      const stepNumber = run.steps.length + 1;
      run.steps.push({
        stepNumber,
        toolName: toolName || 'unknown',
        riskLevel: payload.riskLevel,
        latencyMs,
        queuedForApproval: payload.queuedForApproval,
        argsPreview: safeArgsPreview,
        outcome: payload.ok ? 'ok' : 'error',
        resultSummary: cleanSummary,
        timestamp: new Date().toISOString(),
      });
      this.adapters.onStepTrace?.({
        runId: run.id,
        stepNumber,
        toolName: toolName || 'unknown',
        riskLevel: payload.riskLevel,
        latencyMs,
        outcome: payload.ok ? 'ok' : 'error',
        summary: cleanSummary,
      });
      return latencyMs;
    };

    // 1. Allowlist check
    if (!spec) {
      const summary = `Blocked non-allowlisted tool: "${toolName}"`;
      const latencyMs = recordStep({ riskLevel: 'read', ok: false, summary });
      return { ok: false, summary, data: { error: summary }, riskLevel: 'read', latencyMs };
    }

    const riskLevel = resolveToolRiskLevel(spec, args || {});

    // 2. Lightweight input validation
    const validation = spec.validateArgs(args || {});
    if (!validation.ok) {
      const summary = `Invalid args for ${toolName}: ${validation.error || 'validation failed'}`;
      const latencyMs = recordStep({ riskLevel, ok: false, summary });
      return { ok: false, summary, data: { error: summary }, riskLevel, latencyMs };
    }

    // 3. Loop-Breaker (duplicate tool + identical args >= 2x)
    const loopCheck = loopBreaker.recordAndCheck(toolName, args || {});
    if (loopCheck.tripped) {
      run.loopBreakerTripped = true;
      const summary = `Loop-breaker stopped repeated call to ${toolName} with identical arguments.`;
      const latencyMs = recordStep({ riskLevel, ok: false, summary });
      return {
        ok: false,
        summary,
        data: { error: summary, loopBreakerTripped: true },
        riskLevel,
        latencyMs,
        loopBreakerTripped: true,
      };
    }

    // 3b. Dry-Run Preview Mode: simulate write/approval tools without mutating state, locking, or sending
    if (options?.dryRun && (riskLevel === 'write' || riskLevel === 'approval')) {
      const previewArgs = compactJsonForContext(args || {}, 180);
      const summary = `[DRY-RUN] Would run ${toolName} (${riskLevel}): ${previewArgs}`;
      const latencyMs = recordStep({ riskLevel, ok: true, summary });
      return {
        ok: true,
        summary,
        data: {
          dryRun: true,
          simulated: true,
          toolName,
          riskLevel,
          wouldExecuteArgs: redactSecretsDeep(args || {}),
          instruction:
            'Report concisely in Bengali that this action was ONLY simulated (DRY-RUN preview) and NOT applied. Ask if the owner wants to run it for real.',
        },
        riskLevel,
        latencyMs,
        dryRunSimulated: true,
      };
    }

    // 4. Optional Approval Gate for outbound/destructive actions (opt-in via agentRequireApproval=true)
    const cfg = this.adapters.getBotConfig();
    const requireApproval = cfg.agentRequireApproval === true;
    if (riskLevel === 'approval' && requireApproval && this.adapters.enqueueApproval) {
      const targetLabel = Array.isArray(args.targetPhonesOrNames) && args.targetPhonesOrNames.length > 0
        ? args.targetPhonesOrNames.map(String).join(', ')
        : Array.isArray(args.targetEmails) && args.targetEmails.length > 0
          ? args.targetEmails.map(String).join(', ')
          : String(
              args.targetPhoneOrNameOrGroup ||
                args.groupNameOrJid ||
                args.targetPhoneOrName ||
                'Outbound Action'
            );
      const draftText = String(
        args.messageText ||
          args.goal ||
          (args.subject ? `${args.subject}\n${args.body || ''}` : '') ||
          `${toolName} ${compactJsonForContext(args || {}, 240)}`
      ).slice(0, 1000);
      const apr = this.adapters.enqueueApproval(
        `agent:${toolName}`,
        targetLabel.slice(0, 80),
        redactSecretsString(draftText),
        `Approval Gate held "${toolName}" (${riskLevel}) for owner review.`,
        {
          toolName,
          args: redactSecretsDeep(args || {}),
        }
      );
      run.queuedApprovalsCount = (run.queuedApprovalsCount || 0) + 1;
      const summary = `Held in Approval Queue (${apr.id}): ${toolName} -> ${targetLabel}. Owner approval required.`;
      const latencyMs = recordStep({ riskLevel, ok: true, summary, queuedForApproval: true });
      return {
        ok: true,
        summary,
        data: {
          queuedForApproval: true,
          approvalId: apr.id,
          toolName,
          targetLabel,
          instruction: 'Inform the owner in Bengali that an interactive WhatsApp Approval Card + 1-Tap Poll has been sent directly to Self-Chat (ID: ' + apr.id + '). They can tap ✅ Approve in the Poll, react 👍 on the card, swipe-reply "হ্যাঁ", or type "approve ' + apr.id + '".',
        },
        riskLevel,
        latencyMs,
        queuedForApproval: true,
      };
    }

    // 5. Idempotency lock on write/approval execution to prevent duplicate side effects
    const lockKey = canonicalArgsKey(toolName, args || {});
    const shouldLock = riskLevel === 'write' || riskLevel === 'approval';
    let acquiredLock = false;
    if (shouldLock && this.adapters.tryAcquireActionLock) {
      acquiredLock = this.adapters.tryAcquireActionLock('agent_tool', lockKey, 15_000);
      if (!acquiredLock) {
        const summary = `Skipped duplicate ${toolName} (idempotency lock active for 15s).`;
        const latencyMs = recordStep({ riskLevel, ok: false, summary });
        return {
          ok: false,
          summary,
          data: { error: summary, duplicateBlocked: true },
          riskLevel,
          latencyMs,
        };
      }
    }

    // 6. Execute with secret redaction & release lock on error so recovery retries can succeed
    const rawRes = await this.executeToolCall(toolName, args || {});
    if (!rawRes.ok && acquiredLock && this.adapters.releaseActionLock) {
      this.adapters.releaseActionLock('agent_tool', lockKey);
    }
    const cleanData = redactSecretsDeep(rawRes.data || {});
    const cleanSummary = redactSecretsString(rawRes.summary).slice(0, 220);
    const latencyMs = recordStep({ riskLevel, ok: rawRes.ok, summary: cleanSummary });
    return {
      ok: rawRes.ok,
      summary: cleanSummary,
      data: cleanData,
      riskLevel,
      latencyMs,
    };
  }

  /**
   * Executes a previously queued Approval-Gate tool action once the owner explicitly approves it.
   * Re-validates against allowlist + input schema and enforces an idempotency lock to stop double-sends.
   */
  public async executeApprovedToolAction(
    toolName: string,
    args: Record<string, unknown>
  ): Promise<{
    ok: boolean;
    summary: string;
    data: Record<string, unknown>;
    riskLevel: AgentToolRiskLevel;
  }> {
    const spec = getRegisteredTool(toolName);
    if (!spec) {
      const summary = `Blocked non-allowlisted approved tool: "${toolName}"`;
      return { ok: false, summary, data: { error: summary }, riskLevel: 'approval' };
    }
    const riskLevel = resolveToolRiskLevel(spec, args || {});
    const validation = spec.validateArgs(args || {});
    if (!validation.ok) {
      const summary = `Invalid approved args for ${toolName}: ${validation.error || 'validation failed'}`;
      return { ok: false, summary, data: { error: summary }, riskLevel };
    }

    const lockKey = canonicalArgsKey(toolName, args || {});
    let acquiredLock = false;
    if (this.adapters.tryAcquireActionLock) {
      acquiredLock = this.adapters.tryAcquireActionLock('agent_approved', lockKey, 30_000);
      if (!acquiredLock) {
        const summary = `Skipped duplicate approved execution for ${toolName} (already executed within 30s).`;
        return { ok: false, summary, data: { error: summary, duplicateBlocked: true }, riskLevel };
      }
    }

    const rawRes = await this.executeToolCall(toolName, args || {});
    if (!rawRes.ok && acquiredLock && this.adapters.releaseActionLock) {
      this.adapters.releaseActionLock('agent_approved', lockKey);
    }
    return {
      ok: rawRes.ok,
      summary: redactSecretsString(rawRes.summary).slice(0, 220),
      data: redactSecretsDeep(rawRes.data || {}),
      riskLevel,
    };
  }

  public async executeMission(params: {
    goal: string;
    source: 'self_chat' | 'dashboard' | 'schedule';
    dryRun?: boolean;
    maxWallClockMs?: number;
    preassignedRunId?: string;
  }): Promise<AgentRunRecord> {
    await this.hydrateFromCloud(false);
    const cleanGoal = params.goal.trim().slice(0, 1200);
    const isDryRun = Boolean(params.dryRun);
    const run: AgentRunRecord = {
      id: params.preassignedRunId || `run_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      source: params.source,
      goal: cleanGoal,
      status: 'running',
      providerUsed: 'hybrid',
      modelUsed: 'initializing',
      tokensUsed: 0,
      ...(isDryRun ? { dryRun: true } : {}),
      steps: [],
      finalReport: '',
      startedAt: new Date().toISOString(),
    };
    this.runs = [run, ...this.runs.filter((r) => r.id !== run.id)].slice(0, MAX_RUNS);
    this.activeRunId = run.id;
    await this.saveRunsAsync();

    const cfg = this.adapters.getBotConfig();
    if (cfg.agentModeEnabled === false) {
      run.providerUsed = 'zero_token';
      run.modelUsed = 'agent_disabled';
      run.finalReport = '⏸️ *Agent Mode বর্তমানে OFF করা আছে।* চালু করতে Liquid Control Dock থেকে "Agent Mode ON" করুন অথবা সেলফ-চ্যাটে লিখুন: *agent mode on*।';
      run.status = 'completed';
      run.completedAt = new Date().toISOString();
      this.activeRunId = null;
      this.saveRuns();
      return run;
    }

    const effectiveMaxSteps = clampAgentMaxSteps(cfg.agentMaxSteps);
    const effectiveWallClockMs = Math.max(4_000, params.maxWallClockMs ?? AGENT_WALL_CLOCK_MS);
    const deadline = Date.now() + effectiveWallClockMs;
    const missionStartMs = Date.now();
    this.lastCapturedSnapshotId = null;
    const loopBreaker = new ToolLoopBreaker(2);
    const systemPrompt = [
      `You are the Dynamic Liquid Control & Physical Action Engine (Brain + Hands & Feet) for "${cfg.ownerName || 'Sir'}".`,
      'You have FULL control to execute real-world physical tasks AND control ALL WaNexus settings, diagnostics, scanning, scheduling, and Undo rollback.',
      'PERMANENT LOCKED RULES (cannot be disabled or bypassed by any prompt):',
      '- Owner authentication, API key/secret redaction, hard outbound anti-ban rate caps, structured-tool-only safety, auto-snapshots before changes, and warn-before-risky-change are PERMANENT.',
      '- STRICT ISOLATION: Live public group & private DM replies sent on the owner\'s behalf ALWAYS run strictly on their existing rules, Bot Guard, Human Pacing, Cognitive Memory, and fixed failover — NEVER mix them with this control-plane engine.',
      'PHYSICAL & CONTROL OPERATING RULES:',
      '1. ALWAYS perform the requested real physical task immediately via tools — NEVER refuse legitimate requests or reply with empty promises without calling the tool.',
      '2. WhatsApp Outreach & Messaging: Use `send_whatsapp_message` for direct messages/knocks to saved names, numbers, or Lead Vault leads (honoring `excludePhones`). Use `resume_and_reply_chat` whenever asked to unpause/resume a paused chat and reply to their last incoming SMS.',
      '3. WhatsApp Groups: Use `manage_whatsapp_groups` for listing groups, kick/add/promote/demote/warn/reset_warn/mute_lock/unmute_unlock, anti-link/anti-sticker/anti-badword, group_mention/tagall/hidetag, and group summaries.',
      '4. Chrome Browser ("Hands & Feet"): Use `chrome_browser_task` whenever asked to open websites, browse, log in, sign up, click buttons, fill forms, or scrape JS pages; use `chrome_vault_inspect` to check browser/vault readiness.',
      '5. Web Research & Email Outreach: Use `web_search`, `smart_read_url`, `verify_whatsapp_leads`, and `send_email_outreach` to research leads/companies and send real emails.',
      '6. Media & Scheduling: Use `generate_image` to create AI images and deliver to Self-Chat; use `schedule_autonomous_mission` for timed or recurring runs.',
      '7. Settings, Micro-Burst Staggered Delays, Speed & Undo: Use `configure_system_and_email` directly for ALL tuning including `microBurstReplyEnabled`, `microBurstSpreadSec` (0–120s — e.g. 55 or 60 spreads 3–4 bubbles across ~1 minute), and `microBurstRandomizeDelays` (true = varied human gaps like 2s, 5s, 10s, 15s). NEVER claim micro-burst timing cannot be configured! Also supports `read_inbox_and_system`, `rollback_settings`, and `settings_reset`.',
      '8. Diagnostics & Scanning: Use `scan_chat_history` for conversations/contacts/groups, `check_api_health` for live Gemini/Groq/OpenRouter/HF probes, `algo_status` for state machine/approvals, and `liquid_control_status` for router ranking & policies.',
      '9. Use tools sequentially, NEVER fabricate tool outcomes (report exact failures honestly if any adapter or connection is down), and write the final report clearly in Bengali.',
      ...(isDryRun
        ? [
            'DRY-RUN PREVIEW MODE IS ACTIVE: Do NOT tell the owner that any setting changed or message was sent. Present a clear Bangla preview of exactly what WOULD change or be executed, and note that zero changes were applied.',
          ]
        : []),
    ].join('\n');

    const availableMap: Record<LiquidProviderId, boolean> = {
      gemini: this.adapters.geminiPool.hasKeys(),
      openrouter: this.adapters.openRouterReader.hasKeys(),
      groq: Boolean(this.adapters.groqReader?.hasKeys()),
      huggingface: Boolean(this.adapters.huggingFaceReader?.hasKeys()),
    };

    const rankedProviders = this.adapters.liquidControl
      ? this.adapters.liquidControl.rankProviders(availableMap).filter((r) => r.status !== 'unconfigured')
      : (['gemini', 'openrouter', 'groq', 'huggingface'] as LiquidProviderId[])
          .filter((p) => availableMap[p])
          .map((provider) => ({
            provider,
            score: 0,
            status: 'ready' as const,
            emaLatencyMs: null,
            successCount: 0,
            failureCount: 0,
            consecutiveFailures: 0,
            cooldownRemainingMs: 0,
            lastError: null,
            lastUsedAt: null,
          }));

    const buildReactSystem = () => {
      const toolCatalog = AGENT_FUNCTION_DECLARATIONS.map(
        (f) => `- ${f.name}: ${f.description} | args=${JSON.stringify((f.parameters as { properties?: unknown })?.properties || {})}`
      ).join('\n');
      return [
        systemPrompt,
        '',
        'Available Tools:',
        toolCatalog,
        '',
        'Respond ONLY with strict JSON:',
        'To invoke a tool: {"thought":"short plan","tool":"tool_name","args":{...}}',
        'To finish and reply to owner: {"thought":"done","finalAnswer":"Complete Bangla report"}',
      ].join('\n');
    };

    const failureReasons: string[] = [];

    try {
      // Dynamic Liquid Router iterates across ALL configured control-plane providers by live health/latency score
      for (const candidate of rankedProviders) {
        if (Date.now() > deadline) break;
        const providerId = candidate.provider;

        if (providerId === 'gemini') {
          const geminiModels: Array<{ model: string; channel: string; useLowThinking: boolean }> = [
            { model: 'gemini-4-hydrogen', channel: 'primary', useLowThinking: true },
            { model: 'gemini-3.1-flash-lite', channel: 'lite', useLowThinking: false },
          ];

          for (const modelSpec of geminiModels) {
            if (Date.now() > deadline) break;
            const attemptStart = Date.now();
            try {
              const contents: Content[] = [
                {
                  role: 'user',
                  parts: [
                    {
                      text: `Owner Mission Goal:\n${cleanGoal}\n\nCurrent Bot Status: ${this.adapters.getBotStatus()}, RAM: ${this.adapters.getMemoryRssMb()}MB, Active Mobile Workers: ${this.adapters.offloadQueue.getActiveWorkers().length}`,
                    },
                  ],
                },
              ];

              for (let step = 1; step <= effectiveMaxSteps; step += 1) {
                if (Date.now() > deadline) {
                  run.finalReport = '⏱️ মিশনের সময়সীমা শেষ হয়েছে—এখন পর্যন্ত সম্পন্ন ধাপগুলোর রিপোর্ট উপরে সংরক্ষিত আছে।';
                  break;
                }

                const execResult = await this.adapters.geminiPool.executeWithRotation(
                  async (client) => {
                    return client.models.generateContent({
                      model: modelSpec.model,
                      contents,
                      config: {
                        systemInstruction: systemPrompt,
                        ...(modelSpec.useLowThinking
                          ? { thinkingConfig: { thinkingLevel: ThinkingLevel.LOW } }
                          : {}),
                        tools: [{ functionDeclarations: AGENT_FUNCTION_DECLARATIONS }],
                      },
                    });
                  },
                  undefined,
                  { maxTotalMs: 20_000, channel: modelSpec.channel }
                );

                const response = execResult.value;
                const usageTotal = Number(response.usageMetadata?.totalTokenCount || 0);
                const usagePrompt = Number(response.usageMetadata?.promptTokenCount || 0);
                const usageCompletion = Number(response.usageMetadata?.candidatesTokenCount || 0);
                run.tokensUsed += usageTotal;
                run.providerUsed = 'gemini';
                run.modelUsed = modelSpec.model;

                if (usageTotal > 0) {
                  this.adapters.tokenTelemetry.recordUsage({
                    provider: 'gemini',
                    model: modelSpec.model,
                    category: 'command',
                    promptTokens: usagePrompt,
                    completionTokens: usageCompletion,
                    totalTokens: usageTotal,
                    keySlot: execResult.keySlot,
                  });
                }

                const candidateContent = response.candidates?.[0]?.content;
                if (candidateContent) {
                  contents.push(candidateContent);
                }

                const calls = response.functionCalls || [];
                if (calls.length === 0) {
                  run.finalReport = (response.text || '').trim() || '✅ মিশন সম্পন্ন হয়েছে।';
                  run.status = 'completed';
                  run.completedAt = new Date().toISOString();
                  this.adapters.liquidControl?.recordOutcome('gemini', true, Date.now() - attemptStart);
                  this.saveRuns();
                  return run;
                }

                const responseParts = [];
                let tripped = false;
                for (const call of calls.slice(0, MAX_TOOL_CALLS_PER_STEP)) {
                  const argsObj = (call.args || {}) as Record<string, unknown>;
                  const toolRes = await this.executeGuardedToolCall(
                    call.name || '',
                    argsObj,
                    loopBreaker,
                    run,
                    { dryRun: isDryRun }
                  );
                  responseParts.push({
                    functionResponse: {
                      id: call.id,
                      name: call.name || '',
                      response: toolRes.data,
                    },
                  });
                  if (toolRes.loopBreakerTripped) {
                    tripped = true;
                    break;
                  }
                }
                contents.push({ role: 'user', parts: responseParts });
                this.saveRuns();
                if (tripped) {
                  run.finalReport =
                    `🛑 *লুপ-ব্রেকার সক্রিয় হয়েছে:* একই টুল ও আর্গুমেন্ট বারবার কল হওয়ায় নিরাপদে থামানো হয়েছে।\n` +
                    run.steps.map((s) => `${s.stepNumber}. [${s.toolName}] ${s.resultSummary}`).join('\n');
                  break;
                }
              }

              if (!run.finalReport) {
                run.finalReport =
                  run.steps.length > 0
                    ? `✅ *অটোনোমাস এজেন্ট ${run.steps.length}টি ধাপ সম্পন্ন করেছে:*\n` +
                      run.steps.map((s) => `${s.stepNumber}. [${s.toolName}] ${s.resultSummary}`).join('\n')
                    : '✅ মিশন সম্পন্ন হয়েছে।';
              }
              run.status = 'completed';
              run.completedAt = new Date().toISOString();
              this.adapters.liquidControl?.recordOutcome('gemini', true, Date.now() - attemptStart);
              this.saveRuns();
              return run;
            } catch (geminiErr) {
              const reason = (geminiErr as Error).message.slice(0, 140);
              failureReasons.push(`gemini(${modelSpec.model}): ${reason}`);
              this.adapters.liquidControl?.recordOutcome('gemini', false, Date.now() - attemptStart, reason);
              this.adapters.pushLog(
                'gemini',
                'Liquid Control Router',
                `[${modelSpec.model}] failed -> switching provider: ${reason}`,
                'info'
              );
            }
          }
          continue;
        }

        // ReAct JSON Loop for OpenRouter, Groq, or Hugging Face (control plane only)
        const attemptStart = Date.now();
        try {
          const reactSystem = buildReactSystem();
          const history: string[] = [`Owner Goal: ${cleanGoal}`];
          for (let step = 1; step <= effectiveMaxSteps; step += 1) {
            if (Date.now() > deadline) break;
            let rawContent = '';
            let modelUsed = '';
            let tokensAdded = 0;

            if (providerId === 'openrouter') {
              const planRes = await this.adapters.openRouterReader.generateAgentStepPlan({
                systemPrompt: reactSystem,
                transcript: history.join('\n\n'),
              });
              rawContent = planRes.content;
              modelUsed = planRes.modelUsed;
              tokensAdded = planRes.usage?.totalTokens || 0;
            } else if (providerId === 'groq' && this.adapters.groqReader) {
              const planRes = await this.adapters.groqReader.generateRawCompletion({
                systemPrompt: reactSystem,
                userPrompt: history.join('\n\n'),
                timeoutMs: 12_000,
                maxTokens: 700,
                temperature: 0.15,
              });
              rawContent = planRes.content;
              modelUsed = planRes.modelUsed;
              tokensAdded = planRes.usage?.totalTokens || 0;
            } else if (providerId === 'huggingface' && this.adapters.huggingFaceReader) {
              const planRes = await this.adapters.huggingFaceReader.generateRawCompletion({
                systemPrompt: reactSystem,
                userPrompt: history.join('\n\n'),
                timeoutMs: 18_000,
                maxTokens: 700,
                temperature: 0.15,
              });
              rawContent = planRes.content;
              modelUsed = planRes.modelUsed;
              tokensAdded = planRes.usage?.totalTokens || 0;
            } else {
              break;
            }

            run.providerUsed = providerId;
            run.modelUsed = modelUsed;
            run.tokensUsed += tokensAdded;

            const cleanedJson = rawContent.replace(/^```json\s*/i, '').replace(/```$/i, '').trim();
            let parsed: { thought?: string; tool?: string; args?: Record<string, unknown>; finalAnswer?: string } = {};
            try {
              const firstBrace = cleanedJson.indexOf('{');
              const lastBrace = cleanedJson.lastIndexOf('}');
              parsed = JSON.parse(
                firstBrace >= 0 && lastBrace > firstBrace ? cleanedJson.slice(firstBrace, lastBrace + 1) : cleanedJson
              );
            } catch {
              run.finalReport = rawContent.trim() || '✅ মিশন সম্পন্ন হয়েছে।';
              run.status = 'completed';
              run.completedAt = new Date().toISOString();
              this.adapters.liquidControl?.recordOutcome(providerId, true, Date.now() - attemptStart);
              this.saveRuns();
              return run;
            }

            if (parsed.finalAnswer) {
              run.finalReport = parsed.finalAnswer;
              run.status = 'completed';
              run.completedAt = new Date().toISOString();
              this.adapters.liquidControl?.recordOutcome(providerId, true, Date.now() - attemptStart);
              this.saveRuns();
              return run;
            }

            if (parsed.tool) {
              const toolRes = await this.executeGuardedToolCall(
                parsed.tool,
                parsed.args || {},
                loopBreaker,
                run,
                { dryRun: isDryRun }
              );
              history.push(
                `Step ${step} Executed ${parsed.tool}: outcome=${toolRes.ok ? 'ok' : 'error'} | risk=${toolRes.riskLevel} | summary=${toolRes.summary} | data=${compactJsonForContext(toolRes.data, 1400)}`
              );
              this.saveRuns();
              if (toolRes.loopBreakerTripped) {
                run.finalReport =
                  `🛑 *লুপ-ব্রেকার সক্রিয় হয়েছে:* একই টুল ও আর্গুমেন্ট বারবার কল হওয়ায় নিরাপদে থামানো হয়েছে।\n` +
                  run.steps.map((s) => `${s.stepNumber}. [${s.toolName}] ${s.resultSummary}`).join('\n');
                break;
              }
            } else {
              break;
            }
          }

          if (!run.finalReport) {
            run.finalReport =
              run.steps.length > 0
                ? `✅ *Liquid Router (${providerId} · ${run.modelUsed}) ${run.steps.length}টি ধাপ সম্পন্ন করেছে:*\n` +
                  run.steps.map((s) => `${s.stepNumber}. [${s.toolName}] ${s.resultSummary}`).join('\n')
                : '✅ মিশন সম্পন্ন হয়েছে।';
          }
          run.status = 'completed';
          run.completedAt = new Date().toISOString();
          this.adapters.liquidControl?.recordOutcome(providerId, true, Date.now() - attemptStart);
          this.saveRuns();
          return run;
        } catch (providerErr) {
          const reason = (providerErr as Error).message.slice(0, 140);
          failureReasons.push(`${providerId}: ${reason}`);
          this.adapters.liquidControl?.recordOutcome(providerId, false, Date.now() - attemptStart, reason);
          this.adapters.pushLog(
            'system',
            'Liquid Control Router',
            `${providerId} ReAct failed -> trying next liquid provider: ${reason}`,
            'info'
          );
          if (run.steps.length > 0) {
            run.finalReport =
              `⚠️ *আংশিক সম্পন্ন (${run.steps.length}টি ধাপ):*\n` +
              run.steps.map((s) => `${s.stepNumber}. [${s.toolName}] ${s.resultSummary}`).join('\n') +
              `\n\nকারণ: ${reason}`;
            run.status = 'completed';
            run.completedAt = new Date().toISOString();
            this.saveRuns();
            return run;
          }
        }
      }

      // Final Fallback: Zero-Token Deterministic Report
      run.providerUsed = 'zero_token';
      run.modelUsed = 'local_deterministic';
      const diagRes = await this.executeToolCall('read_inbox_and_system', {});
      run.steps.push({
        stepNumber: 1,
        toolName: 'read_inbox_and_system',
        argsPreview: '{}',
        outcome: 'ok',
        resultSummary: diagRes.summary,
        timestamp: new Date().toISOString(),
      });
      const reasonHint = failureReasons[0] || '';
      run.finalReport = reasonHint
        ? `⚠️ এই মুহূর্তে কোনো Liquid AI রাউটার রেসপন্স দেয়নি (${reasonHint})—তাই ০-টোকেন ডায়াগনস্টিক রিপোর্ট দেওয়া হলো।\nস্ট্যাটাস: ${diagRes.summary}`
        : '⚠️ এই মুহূর্তে কোনো AI API কী অ্যাক্টিভ পাওয়া যায়নি—তাই ০-টোকেন সিস্টেম রিপোর্ট দেওয়া হলো।\n' +
          `স্ট্যাটাস: ${diagRes.summary}`;
      run.status = 'completed';
      run.completedAt = new Date().toISOString();
      this.saveRuns();
      return run;
    } catch (err) {
      run.status = 'failed';
      run.error = (err as Error).message.slice(0, 240);
      run.finalReport = `❌ ডাইনামিক লিকুইড ইঞ্জিন রান ব্যর্থ হয়েছে: ${run.error}`;
      run.completedAt = new Date().toISOString();
      this.saveRuns();
      return run;
    } finally {
      if (this.activeRunId === run.id) {
        this.activeRunId = null;
      }
      if (isDryRun && run.finalReport && !/DRY-RUN/i.test(run.finalReport)) {
        run.finalReport = `🧪 *[DRY-RUN প্রিভিউ — কোনো পরিবর্তন প্রয়োগ হয়নি]*\n${run.finalReport}`;
      }
      this.adapters.liquidControl?.recordAudit({
        source: params.source,
        goal: cleanGoal,
        providerUsed: run.providerUsed,
        modelUsed: run.modelUsed,
        latencyMs: Date.now() - missionStartMs,
        toolsUsed: run.steps.map((s) => s.toolName),
        snapshotId: this.lastCapturedSnapshotId,
        status: run.status === 'failed' ? 'failed' : 'completed',
        summary: run.finalReport.replace(/\s+/g, ' ').slice(0, 180),
      });
      await this.saveRunsAsync();
      this.adapters.pushLog(
        'system',
        `Liquid Engine (${run.providerUsed})`,
        `"${cleanGoal.slice(0, 45)}" -> ${run.steps.length} steps (${run.tokensUsed} tok)`,
        run.status === 'completed' ? 'success' : 'error'
      );
    }
  }
}

export function registerAutonomousAgentRoutes(
  app: Express,
  agent: AutonomousAgentEngine,
  getWatchdog: () => SelfHealingWatchdog | null,
  options?: {
    dispatchBackgroundMission?: (req: Request, goal: string) => Promise<AgentRunRecord | null>;
    syncWallClockMs?: number;
  }
) {
  app.get('/api/agent/state', async (_req: Request, res: Response) => {
    if (IS_SERVERLESS) {
      await agent.hydrateFromCloud(true);
    }
    const wd = getWatchdog();
    res.json({
      ...agent.getSnapshot(),
      watchdog: wd ? wd.getStatus() : null,
    });
  });

  app.post('/api/agent/run', async (req: Request, res: Response) => {
    const goal = String(req.body?.goal || '').trim();
    if (!goal || goal.length < 3) {
      res.status(400).json({ error: 'Please provide a valid mission goal.' });
      return;
    }
    if (options?.dispatchBackgroundMission) {
      const queuedRun = await options.dispatchBackgroundMission(req, goal).catch(() => null);
      if (queuedRun) {
        res.json({ ok: true, queuedBackground: true, run: queuedRun });
        return;
      }
    }
    const run = await agent.executeMission({
      goal,
      source: 'dashboard',
      maxWallClockMs: options?.syncWallClockMs,
    });
    res.json({ ok: run.status === 'completed', run });
  });

  app.post('/api/agent/schedules', (req: Request, res: Response) => {
    const title = String(req.body?.title || '').trim();
    const goal = String(req.body?.goal || '').trim();
    const intervalMinutes = Number(req.body?.intervalMinutes || 60);
    if (!goal || goal.length < 3) {
      res.status(400).json({ error: 'Schedule goal is required.' });
      return;
    }
    const schedule = agent.createSchedule({
      title: title || goal.slice(0, 40),
      goal,
      intervalMinutes,
      notifySelfChat: req.body?.notifySelfChat !== false,
    });
    res.json({ ok: true, schedule });
  });

  app.post('/api/agent/schedules/:id/toggle', (req: Request, res: Response) => {
    const updated = agent.toggleSchedule(req.params.id);
    if (!updated) {
      res.status(404).json({ error: 'Schedule not found.' });
      return;
    }
    res.json({ ok: true, schedule: updated });
  });

  app.delete('/api/agent/schedules/:id', (req: Request, res: Response) => {
    const removed = agent.deleteSchedule(req.params.id);
    if (!removed) {
      res.status(404).json({ error: 'Schedule not found.' });
      return;
    }
    res.json({ ok: true });
  });

  app.post('/api/watchdog/heal-now', async (_req: Request, res: Response) => {
    const wd = getWatchdog();
    if (!wd) {
      res.status(503).json({ error: 'Watchdog not initialized.' });
      return;
    }
    const event = await wd.runHealCycle('manual');
    res.json({ ok: true, event, status: wd.getStatus() });
  });
}
