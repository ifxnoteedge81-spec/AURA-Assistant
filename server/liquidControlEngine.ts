// ============================================================================
// WaNexus Dynamic Liquid Control Engine (Control-Plane Only)
// ----------------------------------------------------------------------------
// Provides:
//   1. 7 immutable, code-enforced Permanent Safety Policies
//   2. Timestamped BotConfig rollback snapshot stack (Undo / Restore)
//   3. Dynamic Liquid Multi-Provider Router (Gemini / OpenRouter / Groq / HF)
//      STRICTLY for the Control Plane (Self-Chat & Dashboard commands).
//      Live public group & private DM messaging pipelines stay 100% isolated.
//   4. Control-Plane Audit Ring Buffer (last 30 commands)
//   5. Zero telemetry, zero hardcoded secrets
// ============================================================================

import fs from 'node:fs';
import path from 'node:path';
import { adminLoadDocument, adminSaveDocument } from './firestoreAdmin.ts';

export type LiquidProviderId = 'gemini' | 'openrouter' | 'groq' | 'huggingface';

export interface PermanentSafetyPolicy {
  readonly id:
    | 'owner_auth_lock'
    | 'secret_redaction'
    | 'outbound_anti_ban_caps'
    | 'no_arbitrary_code'
    | 'dm_group_rule_isolation'
    | 'warn_before_risky_change'
    | 'auto_snapshot_before_mutation';
  readonly title: string;
  readonly titleBn: string;
  readonly descriptionBn: string;
  readonly locked: true;
}

export const PERMANENT_SAFETY_POLICIES: readonly PermanentSafetyPolicy[] = Object.freeze([
  Object.freeze({
    id: 'owner_auth_lock' as const,
    title: 'Owner-Only Auth Lock',
    titleBn: 'ওনার অথেনটিকেশন লক',
    descriptionBn: 'কথা বলে বা কমান্ড দিয়ে ড্যাশবোর্ড পাসওয়ার্ড, JWT বা সেলফ-চ্যাট ওনার লক বন্ধ করা যাবে না।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'secret_redaction' as const,
    title: 'Secret & Key Redaction',
    titleBn: 'সিক্রেট ও API কী সুরক্ষা',
    descriptionBn: 'পাসওয়ার্ড, টোকেন ও API কী সবসময় মাস্ক করা থাকবে—কোনো রিপোর্ট বা লগে প্রকাশ হবে না।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'outbound_anti_ban_caps' as const,
    title: 'Hard Outbound Anti-Ban Caps',
    titleBn: 'স্থায়ী অ্যান্টি-ব্যান সীমা',
    descriptionBn: 'দৈনিক রিপ্লাই লিমিট (1–5000), ডিলে সীমা (0–120s) এবং কুলডাউন সীমা কোড লেভেলে ফিক্সড।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'no_arbitrary_code' as const,
    title: 'No Arbitrary Shell / Code Execution',
    titleBn: 'নিরাপদ স্ট্রাকচার্ড টুল সীমা',
    descriptionBn: 'এজেন্ট শুধু পূর্বনির্ধারিত নিরাপদ কন্ট্রোল টুল চালাতে পারবে; কোনো কাঁচা শেল/কোড চালাবে না।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'dm_group_rule_isolation' as const,
    title: 'Strict DM & Group Pipeline Isolation',
    titleBn: 'গ্রুপ ও DM রুলস সম্পূর্ণ আলাদা',
    descriptionBn: 'পাবলিক গ্রুপ ও প্রাইভেট নাম্বারের রিপ্লাই সবসময় আগের ফিক্সড রুলস, বট গার্ড ও হিউম্যান পেসিংয়েই চলবে।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'warn_before_risky_change' as const,
    title: 'Warn-Once Before Risky Changes',
    titleBn: 'ঝুঁকিপূর্ণ পরিবর্তনে সতর্কবার্তা',
    descriptionBn: 'অ্যান্টি-ব্যান বা স্পিড ঝুঁকি থাকা পরিবর্তনের আগে বাংলায় সতর্ক করে কনফার্মেশন নেবে।',
    locked: true as const,
  }),
  Object.freeze({
    id: 'auto_snapshot_before_mutation' as const,
    title: 'Auto-Snapshot & Instant Rollback',
    titleBn: 'অটো-স্ন্যাপশট ও তাৎক্ষণিক Undo',
    descriptionBn: 'প্রতিটি সেটিংস বা গ্রুপ টগল পরিবর্তনের আগে অটো ব্যাকআপ থাকবে—যেকোনো সময় আগের মতো করা যাবে।',
    locked: true as const,
  }),
]);

export interface LiquidConfigSnapshot {
  id: string;
  createdAt: string;
  reason: string;
  changedLabels: string[];
  config: Record<string, unknown>;
}

export interface LiquidConfigSnapshotSummary {
  id: string;
  createdAt: string;
  reason: string;
  changedLabels: string[];
}

export interface LiquidProviderMetrics {
  provider: LiquidProviderId;
  emaLatencyMs: number | null;
  successCount: number;
  failureCount: number;
  consecutiveFailures: number;
  cooldownUntilMs: number;
  lastError: string | null;
  lastUsedAt: string | null;
}

export interface RankedLiquidProvider {
  provider: LiquidProviderId;
  score: number;
  status: 'ready' | 'degraded' | 'cooldown' | 'unconfigured';
  emaLatencyMs: number | null;
  successCount: number;
  failureCount: number;
  consecutiveFailures: number;
  cooldownRemainingMs: number;
  lastError: string | null;
  lastUsedAt: string | null;
}

export interface LiquidAuditEntry {
  id: string;
  timestamp: string;
  source: 'self_chat' | 'dashboard' | 'schedule';
  goal: string;
  providerUsed: string;
  modelUsed: string;
  latencyMs: number;
  toolsUsed: string[];
  snapshotId: string | null;
  status: 'completed' | 'failed';
  summary: string;
}

export interface LiquidControlStatusSnapshot {
  engineName: string;
  controlPlaneMode: 'dynamic_liquid';
  dmGroupPipelineIsolated: true;
  permanentPolicies: readonly PermanentSafetyPolicy[];
  routerRanking: RankedLiquidProvider[];
  snapshots: LiquidConfigSnapshotSummary[];
  snapshotsCount: number;
  recentAudits: LiquidAuditEntry[];
  updatedAt: string;
}

const IS_SERVERLESS = Boolean(
  process.env.VERCEL ||
    process.env.NETLIFY ||
    process.env.AWS_LAMBDA_FUNCTION_NAME ||
    process.env.LAMBDA_TASK_ROOT
);
const RUNTIME_DIR = IS_SERVERLESS ? '/tmp' : '.';
const DEFAULT_SNAPSHOTS_FILE = path.resolve(RUNTIME_DIR, 'bot-liquid-snapshots.json');
const MAX_SNAPSHOTS = 12;
const MAX_AUDITS = 30;
const EMA_ALPHA = 0.35;

// Base preference prioritizes Gemini for native function-calling accuracy,
// then OpenRouter, Groq, and Hugging Face for resilient dynamic failover.
const BASE_PRIORITY_SCORE: Record<LiquidProviderId, number> = {
  gemini: 100,
  openrouter: 82,
  groq: 78,
  huggingface: 68,
};

const ALL_PROVIDERS: readonly LiquidProviderId[] = [
  'gemini',
  'openrouter',
  'groq',
  'huggingface',
];

function deepCloneJson<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

function classifyCooldownMs(consecutiveFailures: number, errorText?: string): number {
  const err = String(errorText || '').toLowerCase();
  if (/401|unauthorized|invalid api key|bad credentials/.test(err)) {
    return 10 * 60_000; // 10 min
  }
  if (/402|payment required|insufficient|credit/.test(err)) {
    return 15 * 60_000; // 15 min
  }
  if (/403|forbidden|permission/.test(err)) {
    return 8 * 60_000; // 8 min
  }
  if (/429|rate limit|quota|resource_exhausted/.test(err)) {
    return Math.min(5 * 60_000, 45_000 * Math.max(1, consecutiveFailures));
  }
  // Transient errors: 20s -> 40s -> 80s -> max 3 min
  return Math.min(3 * 60_000, 20_000 * Math.pow(2, Math.max(0, consecutiveFailures - 1)));
}

export class LiquidControlEngine {
  private readonly snapshotsFilePath: string;
  private readonly disableDiskIo: boolean;
  private readonly disableCloudIo: boolean;
  private snapshots: LiquidConfigSnapshot[] = [];
  private audits: LiquidAuditEntry[] = [];
  private metrics: Record<LiquidProviderId, LiquidProviderMetrics>;
  private lastCloudHydrateAtMs = 0;

  constructor(options?: {
    snapshotsFilePath?: string;
    disableDiskIo?: boolean;
    disableCloudIo?: boolean;
  }) {
    this.snapshotsFilePath = options?.snapshotsFilePath || DEFAULT_SNAPSHOTS_FILE;
    this.disableDiskIo = Boolean(options?.disableDiskIo);
    this.disableCloudIo = Boolean(options?.disableCloudIo ?? options?.disableDiskIo);
    this.metrics = {
      gemini: this.createEmptyMetric('gemini'),
      openrouter: this.createEmptyMetric('openrouter'),
      groq: this.createEmptyMetric('groq'),
      huggingface: this.createEmptyMetric('huggingface'),
    };
    if (!this.disableDiskIo) {
      this.loadFromDisk();
    }
  }

  private createEmptyMetric(provider: LiquidProviderId): LiquidProviderMetrics {
    return {
      provider,
      emaLatencyMs: null,
      successCount: 0,
      failureCount: 0,
      consecutiveFailures: 0,
      cooldownUntilMs: 0,
      lastError: null,
      lastUsedAt: null,
    };
  }

  private loadFromDisk() {
    try {
      if (!fs.existsSync(this.snapshotsFilePath)) return;
      const parsed = JSON.parse(fs.readFileSync(this.snapshotsFilePath, 'utf8'));
      if (Array.isArray(parsed?.snapshots)) {
        this.snapshots = parsed.snapshots
          .filter(
            (s: unknown): s is LiquidConfigSnapshot =>
              Boolean(s && typeof s === 'object' && typeof (s as LiquidConfigSnapshot).id === 'string' && (s as LiquidConfigSnapshot).config)
          )
          .slice(0, MAX_SNAPSHOTS);
      }
      if (Array.isArray(parsed?.audits)) {
        this.audits = parsed.audits
          .filter((a: unknown): a is LiquidAuditEntry => Boolean(a && typeof a === 'object' && typeof (a as LiquidAuditEntry).id === 'string'))
          .slice(0, MAX_AUDITS);
      }
    } catch {
      this.snapshots = [];
      this.audits = [];
    }
  }

  public persistNow() {
    if (!this.disableDiskIo) {
      try {
        fs.writeFileSync(
          this.snapshotsFilePath,
          JSON.stringify(
            {
              snapshots: this.snapshots.slice(0, MAX_SNAPSHOTS),
              audits: this.audits.slice(0, MAX_AUDITS),
              updatedAt: new Date().toISOString(),
            },
            null,
            2
          ),
          'utf8'
        );
      } catch {
        // ignore disk errors on read-only environments
      }
    }
    if (!this.disableCloudIo) {
      void adminSaveDocument('bot_liquid_control', 'primary', {
        snapshots: this.snapshots.slice(0, MAX_SNAPSHOTS),
        audits: this.audits.slice(0, MAX_AUDITS),
        updatedAt: new Date().toISOString(),
      }).catch(() => false);
    }
  }

  /**
   * Restores Undo snapshots & recent audits from Firestore after Render restarts/redeploys.
   * Merges cleanly by unique ID so neither local nor cloud history is lost.
   */
  public async hydrateFromCloud(force = false): Promise<{
    restoredSnapshots: number;
    restoredAudits: number;
  }> {
    if (this.disableCloudIo) {
      return { restoredSnapshots: 0, restoredAudits: 0 };
    }
    const now = Date.now();
    if (!force && now - this.lastCloudHydrateAtMs < 60_000) {
      return { restoredSnapshots: 0, restoredAudits: 0 };
    }
    this.lastCloudHydrateAtMs = now;
    try {
      const doc = await adminLoadDocument<{
        snapshots?: LiquidConfigSnapshot[];
        audits?: LiquidAuditEntry[];
      }>('bot_liquid_control', 'primary');
      if (!doc) return { restoredSnapshots: 0, restoredAudits: 0 };

      let restoredSnapshots = 0;
      if (Array.isArray(doc.snapshots)) {
        const seenSnap = new Set(this.snapshots.map((s) => s.id));
        const merged = [...this.snapshots];
        for (const s of doc.snapshots) {
          if (s && typeof s.id === 'string' && s.config && !seenSnap.has(s.id)) {
            seenSnap.add(s.id);
            merged.push(s);
            restoredSnapshots += 1;
          }
        }
        this.snapshots = merged
          .sort((a, b) => Date.parse(b.createdAt || '') - Date.parse(a.createdAt || ''))
          .slice(0, MAX_SNAPSHOTS);
      }

      let restoredAudits = 0;
      if (Array.isArray(doc.audits)) {
        const seenAud = new Set(this.audits.map((a) => a.id));
        const mergedAud = [...this.audits];
        for (const a of doc.audits) {
          if (a && typeof a.id === 'string' && !seenAud.has(a.id)) {
            seenAud.add(a.id);
            mergedAud.push(a);
            restoredAudits += 1;
          }
        }
        this.audits = mergedAud
          .sort((a, b) => Date.parse(b.timestamp || '') - Date.parse(a.timestamp || ''))
          .slice(0, MAX_AUDITS);
      }

      if ((restoredSnapshots > 0 || restoredAudits > 0) && !this.disableDiskIo) {
        try {
          fs.writeFileSync(
            this.snapshotsFilePath,
            JSON.stringify(
              {
                snapshots: this.snapshots,
                audits: this.audits,
                updatedAt: new Date().toISOString(),
              },
              null,
              2
            ),
            'utf8'
          );
        } catch {
          // ignore
        }
      }
      return { restoredSnapshots, restoredAudits };
    } catch {
      return { restoredSnapshots: 0, restoredAudits: 0 };
    }
  }

  public getPermanentPolicies(): readonly PermanentSafetyPolicy[] {
    return PERMANENT_SAFETY_POLICIES;
  }

  /**
   * Saves a timestamped copy of BotConfig before any control-plane mutation.
   */
  public captureSnapshot(
    prevConfig: Record<string, unknown>,
    reason: string,
    changedLabels: string[] = []
  ): string {
    const id = `snap_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
    const entry: LiquidConfigSnapshot = {
      id,
      createdAt: new Date().toISOString(),
      reason: String(reason || 'Control-plane update').slice(0, 140),
      changedLabels: changedLabels.slice(0, 20),
      config: deepCloneJson(prevConfig),
    };
    this.snapshots = [entry, ...this.snapshots].slice(0, MAX_SNAPSHOTS);
    this.persistNow();
    return id;
  }

  public listSnapshots(): LiquidConfigSnapshotSummary[] {
    return this.snapshots.map((s) => ({
      id: s.id,
      createdAt: s.createdAt,
      reason: s.reason,
      changedLabels: s.changedLabels,
    }));
  }

  /**
   * Pops and returns the most recent snapshot so sequential Undos walk backwards cleanly.
   */
  public rollbackLast(): { snapshot: LiquidConfigSnapshotSummary; config: Record<string, unknown> } | null {
    if (this.snapshots.length === 0) return null;
    const [latest, ...rest] = this.snapshots;
    this.snapshots = rest;
    this.persistNow();
    return {
      snapshot: {
        id: latest.id,
        createdAt: latest.createdAt,
        reason: latest.reason,
        changedLabels: latest.changedLabels,
      },
      config: deepCloneJson(latest.config),
    };
  }

  /**
   * Restores a specific snapshot by ID and drops newer snapshots above it.
   */
  public rollbackTo(
    snapshotId: string
  ): { snapshot: LiquidConfigSnapshotSummary; config: Record<string, unknown> } | null {
    const idx = this.snapshots.findIndex((s) => s.id === snapshotId);
    if (idx < 0) return null;
    const target = this.snapshots[idx];
    this.snapshots = this.snapshots.slice(idx + 1);
    this.persistNow();
    return {
      snapshot: {
        id: target.id,
        createdAt: target.createdAt,
        reason: target.reason,
        changedLabels: target.changedLabels,
      },
      config: deepCloneJson(target.config),
    };
  }

  /**
   * Records a real control-plane execution outcome for dynamic scoring.
   */
  public recordOutcome(
    provider: LiquidProviderId,
    ok: boolean,
    latencyMs: number,
    errorText?: string
  ) {
    const m = this.metrics[provider];
    const safeLatency = Math.max(0, Math.round(latencyMs || 0));
    m.lastUsedAt = new Date().toISOString();

    if (ok) {
      m.successCount += 1;
      m.consecutiveFailures = 0;
      m.cooldownUntilMs = 0;
      m.lastError = null;
      m.emaLatencyMs =
        m.emaLatencyMs === null
          ? safeLatency
          : Math.round(m.emaLatencyMs * (1 - EMA_ALPHA) + safeLatency * EMA_ALPHA);
    } else {
      m.failureCount += 1;
      m.consecutiveFailures += 1;
      m.lastError = String(errorText || 'Unknown error').slice(0, 180);
      const cooldownMs = classifyCooldownMs(m.consecutiveFailures, m.lastError);
      m.cooldownUntilMs = Date.now() + cooldownMs;
    }
  }

  private computeProviderRank(
    provider: LiquidProviderId,
    isConfigured: boolean,
    nowMs: number
  ): RankedLiquidProvider {
    const m = this.metrics[provider];
    const cooldownRemainingMs = Math.max(0, m.cooldownUntilMs - nowMs);
    if (!isConfigured) {
      return {
        provider,
        score: -999,
        status: 'unconfigured',
        emaLatencyMs: m.emaLatencyMs,
        successCount: m.successCount,
        failureCount: m.failureCount,
        consecutiveFailures: m.consecutiveFailures,
        cooldownRemainingMs: 0,
        lastError: m.lastError,
        lastUsedAt: m.lastUsedAt,
      };
    }

    let score = BASE_PRIORITY_SCORE[provider];
    if (cooldownRemainingMs > 0) {
      score -= 120;
    }
    if (m.consecutiveFailures > 0) {
      score -= Math.min(60, m.consecutiveFailures * 18);
    }
    const total = m.successCount + m.failureCount;
    if (total >= 2) {
      const successRate = m.successCount / total;
      score += Math.round((successRate - 0.5) * 20);
    }
    if (m.emaLatencyMs !== null) {
      // Penalize noticeably slow responses without over-reacting to normal variation
      const latencyPenalty = Math.min(25, Math.floor(Math.max(0, m.emaLatencyMs - 1800) / 800) * 3);
      score -= latencyPenalty;
    }

    const status: RankedLiquidProvider['status'] =
      cooldownRemainingMs > 0
        ? 'cooldown'
        : m.consecutiveFailures > 0
          ? 'degraded'
          : 'ready';

    return {
      provider,
      score,
      status,
      emaLatencyMs: m.emaLatencyMs,
      successCount: m.successCount,
      failureCount: m.failureCount,
      consecutiveFailures: m.consecutiveFailures,
      cooldownRemainingMs,
      lastError: m.lastError,
      lastUsedAt: m.lastUsedAt,
    };
  }

  /**
   * Dynamically ranks available control-plane providers.
   * Providers in cooldown remain at the back as last-resort fallbacks before deterministic 0-token mode.
   */
  public rankProviders(available: Partial<Record<LiquidProviderId, boolean>>): RankedLiquidProvider[] {
    const nowMs = Date.now();
    return ALL_PROVIDERS.map((p) => this.computeProviderRank(p, Boolean(available[p]), nowMs)).sort(
      (a, b) => b.score - a.score
    );
  }

  public recordAudit(entry: Omit<LiquidAuditEntry, 'id' | 'timestamp'>): LiquidAuditEntry {
    const full: LiquidAuditEntry = {
      id: `aud_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      timestamp: new Date().toISOString(),
      source: entry.source,
      goal: String(entry.goal || '').slice(0, 200),
      providerUsed: entry.providerUsed,
      modelUsed: entry.modelUsed,
      latencyMs: Math.max(0, Math.round(entry.latencyMs || 0)),
      toolsUsed: entry.toolsUsed.slice(0, 12),
      snapshotId: entry.snapshotId,
      status: entry.status,
      summary: String(entry.summary || '').slice(0, 220),
    };
    this.audits = [full, ...this.audits].slice(0, MAX_AUDITS);
    this.persistNow();
    return full;
  }

  public getStatusSnapshot(
    available: Partial<Record<LiquidProviderId, boolean>>
  ): LiquidControlStatusSnapshot {
    return {
      engineName: 'Dynamic Liquid Control Engine',
      controlPlaneMode: 'dynamic_liquid',
      dmGroupPipelineIsolated: true,
      permanentPolicies: PERMANENT_SAFETY_POLICIES,
      routerRanking: this.rankProviders(available),
      snapshots: this.listSnapshots(),
      snapshotsCount: this.snapshots.length,
      recentAudits: this.audits.slice(0, 20),
      updatedAt: new Date().toISOString(),
    };
  }
}

export function getDhakaBriefingSlot(now: Date = new Date()): {
  dateKey: string;
  slot: 'morning' | 'night' | null;
} {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Dhaka',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    hour12: false,
  }).formatToParts(now);
  const year = parts.find((p) => p.type === 'year')?.value || '1970';
  const month = parts.find((p) => p.type === 'month')?.value || '01';
  const day = parts.find((p) => p.type === 'day')?.value || '01';
  const rawHour = Number(parts.find((p) => p.type === 'hour')?.value || '0');
  const hour = rawHour === 24 ? 0 : rawHour;
  const dateKey = `${year}-${month}-${day}`;
  if (hour === 9) return { dateKey, slot: 'morning' };
  if (hour === 22) return { dateKey, slot: 'night' };
  return { dateKey, slot: null };
}

export function formatZeroTokenDailyBriefing(params: {
  slotLabel: 'morning' | 'night' | 'manual';
  botStatus: string;
  dailyReplyCount: number;
  dailyReplyLimit: number;
  unreadNotesCount: number;
  pendingApprovalsCount: number;
  memoryRssMb: number;
  selfPingOk: boolean | null;
  snapshotsCount: number;
  routerRanking: RankedLiquidProvider[];
  dhakaTimeText?: string;
}): string {
  const header =
    params.slotLabel === 'morning'
      ? '🌅 *সকালের ডেইলি ব্রিফিং (০-টোকেন)*'
      : params.slotLabel === 'night'
        ? '🌙 *রাতের ডেইলি ব্রিফিং (০-টোকেন)*'
        : '📊 *তাৎক্ষণিক সিস্টেম ব্রিফিং (০-টোকেন)*';
  const readyRouters = params.routerRanking
    .filter((r) => r.status === 'ready')
    .map((r) => r.provider);
  const downRouters = params.routerRanking
    .filter((r) => r.status === 'cooldown' || r.status === 'degraded')
    .map((r) => `${r.provider}(${r.status})`);
  const pingLabel =
    params.selfPingOk === true
      ? 'OK'
      : params.selfPingOk === false
        ? 'WARN'
        : 'Pending';
  return [
    header,
    params.dhakaTimeText ? `🕒 সময় (ঢাকা): *${params.dhakaTimeText}*` : '',
    `• WhatsApp: *${params.botStatus}* · RAM: *${params.memoryRssMb} MB* · Self-Ping: *${pingLabel}*`,
    `• আজকের রিপ্লাই: *${params.dailyReplyCount}/${params.dailyReplyLimit}*`,
    `• আনরিড নোট: *${params.unreadNotesCount}টি* · পেন্ডিং অ্যাপ্রুভাল: *${params.pendingApprovalsCount}টি*`,
    `• সচল রাউটার: *${readyRouters.length > 0 ? readyRouters.join(', ') : 'কোনোটি নেই'}*`,
    downRouters.length > 0 ? `• ধীর/কুলডাউনে: *${downRouters.join(', ')}*` : '',
    `• Undo ব্যাকআপ: *${params.snapshotsCount}টি*`,
    params.pendingApprovalsCount > 0
      ? '👉 পেন্ডিং দেখতে লিখুন *pending*'
      : '',
  ]
    .filter(Boolean)
    .join('\n');
}
