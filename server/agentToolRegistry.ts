// ============================================================================
// WaNexus Central Allowlisted Agent Tool Registry & Safety Guards
// ----------------------------------------------------------------------------
// Provides:
//   1. Allowlist + riskLevel ('read' | 'write' | 'approval') for all 19 tools
//   2. Lightweight schema / input validation (zero external dependencies)
//   3. Loop-Breaker (stops identical tool + args repeated >= 2x in a run)
//   4. Deep secret / API key / token redaction for outputs, args, and audit logs
//   5. Compact JSON output capping (keeps Groq/HF free tokens & Termux RAM tiny)
//   6. Deterministic canonical action keys for Idempotency Locks
// ============================================================================

export type AgentToolRiskLevel = 'read' | 'write' | 'approval';

export interface AgentToolValidationResult {
  ok: boolean;
  error?: string;
}

export interface AgentToolSpec {
  readonly name: string;
  readonly riskLevel: AgentToolRiskLevel;
  readonly description: string;
  readonly validateArgs: (args: Record<string, unknown>) => AgentToolValidationResult;
  readonly resolveRiskLevel?: (args: Record<string, unknown>) => AgentToolRiskLevel;
}

export const MAX_TOOL_CALLS_PER_STEP = 2;
export const MAX_CONTEXT_OUTPUT_CHARS = 1_600;
export const DEFAULT_AGENT_MAX_STEPS = 5;
export const MIN_AGENT_MAX_STEPS = 2;
export const MAX_AGENT_MAX_STEPS = 6;
export const DEFAULT_AGENT_WALL_CLOCK_MS = 28_000;

const SECRET_KEY_NAME_RE = /(?:api[-_]?key|secret|token|password|passwd|cookie|session[-_]?key|authorization|bearer|private[-_]?key|credential)/i;

const SECRET_VALUE_PATTERNS: Array<{ re: RegExp; replacement: string }> = [
  { re: /AIza[0-9A-Za-z_\-]{20,}/g, replacement: '[REDACTED_GEMINI_KEY]' },
  { re: /gsk_[0-9A-Za-z_\-]{16,}/g, replacement: '[REDACTED_GROQ_KEY]' },
  { re: /hf_[0-9A-Za-z]{16,}/g, replacement: '[REDACTED_HF_TOKEN]' },
  { re: /sk-or-v1-[0-9A-Za-z]{16,}/g, replacement: '[REDACTED_OR_KEY]' },
  { re: /sk-[0-9A-Za-z_\-]{20,}/g, replacement: '[REDACTED_API_KEY]' },
  { re: /(Bearer\s+)[A-Za-z0-9._\-]{12,}/gi, replacement: '$1[REDACTED_TOKEN]' },
  { re: /(mongodb(?:\+srv)?:\/\/[^:\s]+:)[^@\s]+/gi, replacement: '$1[REDACTED]' },
  { re: /(postgres(?:ql)?:\/\/[^:\s]+:)[^@\s]+/gi, replacement: '$1[REDACTED]' },
];

export function redactSecretsString(input: string): string {
  let out = String(input || '');
  for (const { re, replacement } of SECRET_VALUE_PATTERNS) {
    out = out.replace(re, replacement);
  }
  return out;
}

export function redactSecretsDeep<T>(value: T, depth = 0): T {
  if (depth > 6 || value === null || value === undefined) return value;
  if (typeof value === 'string') {
    return redactSecretsString(value) as unknown as T;
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return value;
  }
  if (Array.isArray(value)) {
    return value.slice(0, 40).map((item) => redactSecretsDeep(item, depth + 1)) as unknown as T;
  }
  if (typeof value === 'object') {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value as Record<string, unknown>)) {
      if (SECRET_KEY_NAME_RE.test(k) && typeof v === 'string' && v.trim().length > 0) {
        out[k] = '[REDACTED]';
      } else {
        out[k] = redactSecretsDeep(v, depth + 1);
      }
    }
    return out as T;
  }
  return String(value) as unknown as T;
}

export function compactJsonForContext(value: unknown, maxChars = MAX_CONTEXT_OUTPUT_CHARS): string {
  const safe = redactSecretsDeep(value);
  let serialized = '';
  try {
    serialized = JSON.stringify(safe);
  } catch {
    serialized = redactSecretsString(String(value));
  }
  if (serialized.length <= maxChars) return serialized;
  return `${serialized.slice(0, Math.max(80, maxChars - 18))}...[truncated]`;
}

function stableSortValue(value: unknown, depth = 0): unknown {
  if (depth > 5 || value === null || value === undefined) return value;
  if (Array.isArray(value)) return value.map((item) => stableSortValue(item, depth + 1));
  if (typeof value === 'object') {
    const sorted: Record<string, unknown> = {};
    for (const key of Object.keys(value as Record<string, unknown>).sort()) {
      sorted[key] = stableSortValue((value as Record<string, unknown>)[key], depth + 1);
    }
    return sorted;
  }
  return value;
}

export function canonicalArgsKey(toolName: string, args: Record<string, unknown>): string {
  try {
    return `${toolName}:${JSON.stringify(stableSortValue(args || {}))}`;
  } catch {
    return `${toolName}:{}`;
  }
}

export class ToolLoopBreaker {
  private readonly counts = new Map<string, number>();
  private readonly maxRepeats: number;

  constructor(maxRepeats = 2) {
    this.maxRepeats = Math.max(2, maxRepeats);
  }

  /**
   * Returns `{ tripped: true, key, count }` when the exact same tool + args
   * is attempted `maxRepeats` times or more inside a single agent mission.
   */
  public recordAndCheck(toolName: string, args: Record<string, unknown>): {
    tripped: boolean;
    key: string;
    count: number;
  } {
    const key = canonicalArgsKey(toolName, args);
    const next = (this.counts.get(key) || 0) + 1;
    this.counts.set(key, next);
    return {
      tripped: next >= this.maxRepeats,
      key,
      count: next,
    };
  }

  public getSeenCount(toolName: string, args: Record<string, unknown>): number {
    return this.counts.get(canonicalArgsKey(toolName, args)) || 0;
  }
}

const okValidation: AgentToolValidationResult = { ok: true };
const isNonEmptyStr = (v: unknown) => typeof v === 'string' && v.trim().length > 0;

export const AGENT_TOOL_REGISTRY: Readonly<Record<string, AgentToolSpec>> = Object.freeze({
  web_search: {
    name: 'web_search',
    riskLevel: 'read',
    description: 'Search live web and extract leads',
    validateArgs: (args) =>
      isNonEmptyStr(args.query) ? okValidation : { ok: false, error: 'query string is required' },
  },
  smart_read_url: {
    name: 'smart_read_url',
    riskLevel: 'read',
    description: 'Read emails, phones & text from URL(s)',
    validateArgs: (args) => {
      if (!Array.isArray(args.urls) || args.urls.length === 0) {
        return { ok: false, error: 'urls non-empty array is required' };
      }
      const allHttp = args.urls.every((u) => typeof u === 'string' && /^https?:\/\//i.test(u.trim()));
      return allHttp ? okValidation : { ok: false, error: 'all urls must start with http:// or https://' };
    },
  },
  verify_whatsapp_leads: {
    name: 'verify_whatsapp_leads',
    riskLevel: 'read',
    description: 'Verify collected Lead Vault phones on WhatsApp',
    validateArgs: () => okValidation,
  },
  send_whatsapp_message: {
    name: 'send_whatsapp_message',
    riskLevel: 'approval',
    description: 'Send history-aware staggered outbound WhatsApp message (approval-gated)',
    validateArgs: (args) =>
      isNonEmptyStr(args.messageText) ? okValidation : { ok: false, error: 'messageText string is required' },
  },
  resume_and_reply_chat: {
    name: 'resume_and_reply_chat',
    riskLevel: 'approval',
    description: 'Unpause a chat takeover and craft/send a context-continuous reply to the contact last incoming SMS',
    validateArgs: (args) =>
      args && typeof args === 'object' ? okValidation : { ok: false, error: 'args object required' },
    resolveRiskLevel: (args) => (args.replyToLastSms === false ? 'write' : 'approval'),
  },
  send_email_outreach: {
    name: 'send_email_outreach',
    riskLevel: 'approval',
    description: 'Send outbound email outreach (approval-gated)',
    validateArgs: (args) =>
      isNonEmptyStr(args.subject) && isNonEmptyStr(args.body)
        ? okValidation
        : { ok: false, error: 'subject and body strings are required' },
  },
  manage_whatsapp_groups: {
    name: 'manage_whatsapp_groups',
    riskLevel: 'write',
    description: 'List or perform physical moderation & settings actions on WhatsApp groups',
    validateArgs: (args) => {
      const action = String(args.action || '').trim();
      const allowed = new Set([
        'list',
        'kick_member',
        'add_member',
        'promote_member',
        'demote_member',
        'warn_member',
        'reset_warn',
        'mute_lock',
        'unmute_unlock',
        'mute_member',
        'set_antilink',
        'set_antisticker',
        'set_antibad',
        'set_group_ai',
        'group_mention',
        'tagall',
        'hidetag',
        'group_summary',
      ]);
      if (!allowed.has(action)) {
        return { ok: false, error: `invalid group action "${action}"` };
      }
      if (action !== 'list' && !isNonEmptyStr(args.groupNameOrJid)) {
        return { ok: false, error: 'groupNameOrJid is required for this group action' };
      }
      return okValidation;
    },
    resolveRiskLevel: (args) => {
      const action = String(args.action || 'list').trim().toLowerCase();
      if (action === 'list' || action === 'group_summary') return 'read';
      if (
        action === 'kick_member' ||
        action === 'demote_member' ||
        action === 'mute_lock' ||
        action === 'group_mention' ||
        action === 'tagall' ||
        action === 'hidetag'
      ) {
        return 'approval';
      }
      return 'write';
    },
  },
  read_inbox_and_system: {
    name: 'read_inbox_and_system',
    riskLevel: 'read',
    description: 'Read settings ON/OFF, unread notes, memories, RAM & diagnostics',
    validateArgs: () => okValidation,
  },
  configure_system_and_email: {
    name: 'configure_system_and_email',
    riskLevel: 'write',
    description: 'Update dashboard settings or switch email sender profile',
    validateArgs: (args) =>
      args && typeof args === 'object' ? okValidation : { ok: false, error: 'settings object required' },
  },
  settings_reset: {
    name: 'settings_reset',
    riskLevel: 'write',
    description: 'Reset tuning settings to safe defaults while preserving contacts, schedules & groups',
    validateArgs: () => okValidation,
  },
  scan_chat_history: {
    name: 'scan_chat_history',
    riskLevel: 'read',
    description: 'Scan private or group chat boxes, speakers, links & amounts',
    validateArgs: () => okValidation,
  },
  check_api_health: {
    name: 'check_api_health',
    riskLevel: 'read',
    description: 'Run live API health checks across Gemini, Groq, OpenRouter & HF',
    validateArgs: () => okValidation,
  },
  algo_status: {
    name: 'algo_status',
    riskLevel: 'read',
    description: 'Inspect adaptive state machine, decision traces, override rate & idempotency metrics',
    validateArgs: () => okValidation,
  },
  send_approval_card: {
    name: 'send_approval_card',
    riskLevel: 'write',
    description: 'Send an interactive WhatsApp Approval Card + 1-Tap Poll to owner Self-Chat for an action or pending approval ID',
    validateArgs: (args) =>
      isNonEmptyStr(args.approvalId) || (isNonEmptyStr(args.targetLabel) && isNonEmptyStr(args.draftText))
        ? okValidation
        : { ok: false, error: 'approvalId OR (targetLabel and draftText) is required' },
  },
  generate_image: {
    name: 'generate_image',
    riskLevel: 'write',
    description: 'Generate an AI image via Hugging Face FLUX.1-schnell and send to owner Self-Chat',
    validateArgs: (args) =>
      isNonEmptyStr(args.prompt) ? okValidation : { ok: false, error: 'prompt string is required' },
  },
  schedule_autonomous_mission: {
    name: 'schedule_autonomous_mission',
    riskLevel: 'write',
    description: 'Create a recurring autonomous task schedule',
    validateArgs: (args) =>
      isNonEmptyStr(args.goal) ? okValidation : { ok: false, error: 'goal string is required' },
  },
  run_self_heal_now: {
    name: 'run_self_heal_now',
    riskLevel: 'write',
    description: 'Run watchdog RAM/socket self-heal immediately',
    validateArgs: () => okValidation,
  },
  chrome_browser_task: {
    name: 'chrome_browser_task',
    riskLevel: 'write',
    description: 'Execute a Chrome browser automation task',
    validateArgs: (args) =>
      isNonEmptyStr(args.goal) ? okValidation : { ok: false, error: 'goal string is required' },
  },
  chrome_vault_inspect: {
    name: 'chrome_vault_inspect',
    riskLevel: 'read',
    description: 'Inspect Chrome status and masked vault labels',
    validateArgs: () => okValidation,
  },
  rollback_settings: {
    name: 'rollback_settings',
    riskLevel: 'write',
    description: 'Undo / restore previous settings snapshot',
    validateArgs: () => okValidation,
    resolveRiskLevel: (args) =>
      String(args.action || 'undo_last').toLowerCase() === 'list_snapshots' ? 'read' : 'write',
  },
  liquid_control_status: {
    name: 'liquid_control_status',
    riskLevel: 'read',
    description: 'Inspect Dynamic Liquid policies, router ranking, snapshots & audits',
    validateArgs: () => okValidation,
  },
  start_conversational_mission: {
    name: 'start_conversational_mission',
    riskLevel: 'approval',
    description:
      'Scan prior chat history for a contact or group, send a contextual first-person English+Banglish opener knock, and run an ongoing goal-pursuit mission in short broken micro-burst sentences',
    validateArgs: (args) =>
      isNonEmptyStr(args.targetPhoneOrNameOrGroup) && isNonEmptyStr(args.goal)
        ? okValidation
        : { ok: false, error: 'targetPhoneOrNameOrGroup and goal strings are required' },
  },
  manage_conversational_missions: {
    name: 'manage_conversational_missions',
    riskLevel: 'write',
    description: 'List, pause, resume, complete, or delete active conversational chat missions',
    validateArgs: (args) => {
      const act = String(args.action || 'list').trim().toLowerCase();
      if (!new Set(['list', 'pause', 'resume', 'complete', 'delete']).has(act)) {
        return { ok: false, error: `invalid mission action "${act}"` };
      }
      if (act !== 'list' && !isNonEmptyStr(args.missionIdOrTarget)) {
        return { ok: false, error: 'missionIdOrTarget is required for pause/resume/complete/delete' };
      }
      return okValidation;
    },
    resolveRiskLevel: (args) =>
      String(args.action || 'list').trim().toLowerCase() === 'list' ? 'read' : 'write',
  },
});

export function getRegisteredTool(toolName: string): AgentToolSpec | null {
  const key = String(toolName || '').trim();
  return Object.prototype.hasOwnProperty.call(AGENT_TOOL_REGISTRY, key)
    ? AGENT_TOOL_REGISTRY[key]
    : null;
}

export function resolveToolRiskLevel(
  spec: AgentToolSpec,
  args: Record<string, unknown>
): AgentToolRiskLevel {
  return spec.resolveRiskLevel ? spec.resolveRiskLevel(args) : spec.riskLevel;
}

export function clampAgentMaxSteps(raw: unknown): number {
  const num = Number(raw);
  if (!Number.isFinite(num)) return DEFAULT_AGENT_MAX_STEPS;
  return Math.max(MIN_AGENT_MAX_STEPS, Math.min(MAX_AGENT_MAX_STEPS, Math.round(num)));
}
