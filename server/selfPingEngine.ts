// ============================================================================
// WaNexus Dedicated 24/7 Self-Ping Keep-Alive Engine
// - Resolves the best external public URL (Custom > Env > Learned Cloud Host)
// - Pings lightweight /ping?_kp=... endpoint so edge proxies & Render count real traffic
// - Performs automatic fast retry (15s) + loopback diagnostic check on failure
// - Tracks latency, HTTP status, success/fail counters, and last 12 ping history
// ============================================================================

export type SelfPingTargetSource =
  | 'dashboard_custom'
  | 'env_self_ping_url'
  | 'env_render_external_url'
  | 'env_space_host'
  | 'env_app_url'
  | 'learned_public_host'
  | 'loopback_fallback';

export interface SelfPingHistoryItem {
  at: string;
  ok: boolean;
  status: number | null;
  latencyMs: number;
  targetUrl: string;
  error?: string;
}

export interface SelfPingStatusSnapshot {
  enabled: boolean;
  envDisabled: boolean;
  running: boolean;
  intervalMs: number;
  targetUrl: string;
  targetSource: SelfPingTargetSource;
  isExternalTarget: boolean;
  learnedPublicBaseUrl: string;
  customUrl: string;
  totalPings: number;
  successCount: number;
  failCount: number;
  consecutiveFailures: number;
  lastPingAt: string | null;
  lastPingOk: boolean | null;
  lastHttpStatus: number | null;
  lastLatencyMs: number | null;
  lastError: string | null;
  recentHistory: SelfPingHistoryItem[];
}

export interface SelfPingEngineOptions {
  port: number;
  enabled: boolean;
  intervalMs?: number;
  customUrl?: string;
  learnedPublicBaseUrl?: string;
  onLog?: (outcome: 'success' | 'info' | 'error', summary: string) => void;
}

const DEFAULT_INTERVAL_MS = 150_000; // 2.5 minutes (safe margin under Render 15m sleep)
const MIN_INTERVAL_MS = 60_000; // 1 minute minimum
const MAX_INTERVAL_MS = 600_000; // 10 minutes maximum

export function clampSelfPingIntervalMs(raw?: number | null): number {
  if (typeof raw !== 'number' || !Number.isFinite(raw)) return DEFAULT_INTERVAL_MS;
  return Math.max(MIN_INTERVAL_MS, Math.min(MAX_INTERVAL_MS, Math.round(raw)));
}

export function normalizeKeepAliveBaseUrl(raw?: string | null): string {
  const trimmed = String(raw || '').trim();
  if (!trimmed || trimmed === 'MY_APP_URL') return '';
  if (!/^https?:\/\/[a-z0-9.-]+/i.test(trimmed)) return '';
  try {
    const parsed = new URL(trimmed);
    return `${parsed.protocol}//${parsed.host}`;
  } catch {
    return '';
  }
}

function buildPingEndpointFromBaseOrFull(raw: string): string {
  const trimmed = raw.trim().replace(/\/+$/, '');
  try {
    const parsed = new URL(trimmed);
    if (!parsed.pathname || parsed.pathname === '/') {
      return `${parsed.origin}/ping`;
    }
    return `${parsed.origin}${parsed.pathname}`;
  } catch {
    return `${trimmed}/ping`;
  }
}

function isLocalLoopbackUrl(url: string): boolean {
  return /^https?:\/\/(127\.0\.0\.1|localhost|0\.0\.0\.0)(:|\/|$)/i.test(url.trim());
}

export class SelfPingEngine {
  private readonly port: number;
  private readonly envDisabled: boolean;
  private readonly onLog?: (outcome: 'success' | 'info' | 'error', summary: string) => void;

  private configEnabled: boolean;
  private intervalMs: number;
  private customUrl: string;
  private learnedPublicBaseUrl: string;

  private isStarted = false;
  private isShuttingDown = false;
  private isInFlight = false;
  private loopTimer: ReturnType<typeof setTimeout> | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;

  private totalPings = 0;
  private successCount = 0;
  private failCount = 0;
  private consecutiveFailures = 0;
  private lastPingAt: string | null = null;
  private lastPingOk: boolean | null = null;
  private lastHttpStatus: number | null = null;
  private lastLatencyMs: number | null = null;
  private lastError: string | null = null;
  private recentHistory: SelfPingHistoryItem[] = [];

  constructor(opts: SelfPingEngineOptions) {
    this.port = opts.port;
    this.envDisabled = process.env.ENABLE_SELF_PING === 'false';
    this.configEnabled = !this.envDisabled && opts.enabled !== false;
    this.intervalMs = clampSelfPingIntervalMs(opts.intervalMs);
    this.customUrl = normalizeKeepAliveBaseUrl(opts.customUrl);
    this.learnedPublicBaseUrl = normalizeKeepAliveBaseUrl(opts.learnedPublicBaseUrl);
    this.onLog = opts.onLog;
  }

  public isEnabled(): boolean {
    return !this.envDisabled && this.configEnabled;
  }

  public setLearnedPublicBaseUrl(rawUrl: string): boolean {
    const clean = normalizeKeepAliveBaseUrl(rawUrl);
    if (!clean || isLocalLoopbackUrl(clean) || clean === this.learnedPublicBaseUrl) {
      return false;
    }
    this.learnedPublicBaseUrl = clean;
    return true;
  }

  public getLearnedPublicBaseUrl(): string {
    return this.learnedPublicBaseUrl;
  }

  public configure(next: { enabled?: boolean; intervalMs?: number; customUrl?: string }): void {
    if (typeof next.enabled === 'boolean') {
      this.configEnabled = !this.envDisabled && next.enabled;
    }
    if (typeof next.intervalMs === 'number') {
      this.intervalMs = clampSelfPingIntervalMs(next.intervalMs);
    }
    if (typeof next.customUrl === 'string') {
      this.customUrl = next.customUrl.trim() ? normalizeKeepAliveBaseUrl(next.customUrl) : '';
    }

    if (this.isStarted && !this.isShuttingDown) {
      this.clearTimers();
      if (this.isEnabled()) {
        this.scheduleNext(4_000);
      }
    }
  }

  public resolveTarget(): {
    targetUrl: string;
    targetSource: SelfPingTargetSource;
    isExternalTarget: boolean;
  } {
    if (this.customUrl) {
      const targetUrl = buildPingEndpointFromBaseOrFull(this.customUrl);
      return {
        targetUrl,
        targetSource: 'dashboard_custom',
        isExternalTarget: !isLocalLoopbackUrl(targetUrl),
      };
    }

    const explicitEnv = process.env.SELF_PING_URL?.trim();
    if (explicitEnv && /^https?:\/\//i.test(explicitEnv)) {
      const targetUrl = buildPingEndpointFromBaseOrFull(explicitEnv);
      return {
        targetUrl,
        targetSource: 'env_self_ping_url',
        isExternalTarget: !isLocalLoopbackUrl(targetUrl),
      };
    }

    const renderExternal = normalizeKeepAliveBaseUrl(process.env.RENDER_EXTERNAL_URL);
    if (renderExternal) {
      return {
        targetUrl: `${renderExternal}/ping`,
        targetSource: 'env_render_external_url',
        isExternalTarget: true,
      };
    }

    const spaceHostRaw = process.env.SPACE_HOST?.trim();
    if (spaceHostRaw) {
      const spaceBase = normalizeKeepAliveBaseUrl(
        /^https?:\/\//i.test(spaceHostRaw) ? spaceHostRaw : `https://${spaceHostRaw}`
      );
      if (spaceBase) {
        return {
          targetUrl: `${spaceBase}/ping`,
          targetSource: 'env_space_host',
          isExternalTarget: true,
        };
      }
    }

    if (this.learnedPublicBaseUrl && !isLocalLoopbackUrl(this.learnedPublicBaseUrl)) {
      return {
        targetUrl: `${this.learnedPublicBaseUrl}/ping`,
        targetSource: 'learned_public_host',
        isExternalTarget: true,
      };
    }

    const appUrl = normalizeKeepAliveBaseUrl(process.env.APP_URL);
    if (appUrl && !isLocalLoopbackUrl(appUrl)) {
      return {
        targetUrl: `${appUrl}/ping`,
        targetSource: 'env_app_url',
        isExternalTarget: true,
      };
    }

    return {
      targetUrl: `http://127.0.0.1:${this.port}/ping`,
      targetSource: 'loopback_fallback',
      isExternalTarget: false,
    };
  }

  public start(): void {
    if (this.isStarted) return;
    this.isStarted = true;
    this.isShuttingDown = false;
    if (!this.isEnabled()) {
      console.log('[SelfPingEngine] Disabled (ENABLE_SELF_PING=false or dashboard switch OFF).');
      return;
    }
    const resolved = this.resolveTarget();
    console.log(
      `[SelfPingEngine] Started: target=${resolved.targetUrl} (${resolved.targetSource}) every ${Math.round(this.intervalMs / 1000)}s.`
    );
    // Initial warmup ping after 10s
    this.scheduleNext(10_000);
  }

  public stop(): void {
    this.isShuttingDown = true;
    this.isStarted = false;
    this.clearTimers();
  }

  public async pingNow(forceEvenIfPaused = false): Promise<SelfPingHistoryItem> {
    return this.executePing({ isRetry: false, force: forceEvenIfPaused, reschedule: false });
  }

  public getSnapshot(): SelfPingStatusSnapshot {
    const resolved = this.resolveTarget();
    return {
      enabled: this.isEnabled(),
      envDisabled: this.envDisabled,
      running: this.isStarted && this.isEnabled() && !this.isShuttingDown,
      intervalMs: this.intervalMs,
      targetUrl: resolved.targetUrl,
      targetSource: resolved.targetSource,
      isExternalTarget: resolved.isExternalTarget,
      learnedPublicBaseUrl: this.learnedPublicBaseUrl,
      customUrl: this.customUrl,
      totalPings: this.totalPings,
      successCount: this.successCount,
      failCount: this.failCount,
      consecutiveFailures: this.consecutiveFailures,
      lastPingAt: this.lastPingAt,
      lastPingOk: this.lastPingOk,
      lastHttpStatus: this.lastHttpStatus,
      lastLatencyMs: this.lastLatencyMs,
      lastError: this.lastError,
      recentHistory: [...this.recentHistory],
    };
  }

  private clearTimers(): void {
    if (this.loopTimer) {
      clearTimeout(this.loopTimer);
      this.loopTimer = null;
    }
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
  }

  private scheduleNext(overrideMs?: number): void {
    if (this.isShuttingDown || !this.isEnabled()) return;
    if (this.loopTimer) {
      clearTimeout(this.loopTimer);
      this.loopTimer = null;
    }
    const jitter = overrideMs ? 0 : Math.round((Math.random() - 0.5) * 12_000); // ±6s
    const delayMs = Math.max(5_000, (overrideMs ?? this.intervalMs) + jitter);
    this.loopTimer = setTimeout(() => {
      this.loopTimer = null;
      void this.executePing({ isRetry: false, force: false, reschedule: true });
    }, delayMs);
  }

  private recordHistory(item: SelfPingHistoryItem): void {
    this.recentHistory.unshift(item);
    if (this.recentHistory.length > 12) {
      this.recentHistory.length = 12;
    }
  }

  private async executePing(opts: {
    isRetry: boolean;
    force: boolean;
    reschedule: boolean;
  }): Promise<SelfPingHistoryItem> {
    if (this.isShuttingDown) {
      return {
        at: new Date().toISOString(),
        ok: false,
        status: null,
        latencyMs: 0,
        targetUrl: this.resolveTarget().targetUrl,
        error: 'Server shutting down',
      };
    }

    if (!opts.force && !this.isEnabled()) {
      return {
        at: new Date().toISOString(),
        ok: false,
        status: null,
        latencyMs: 0,
        targetUrl: this.resolveTarget().targetUrl,
        error: 'Self-Ping Engine paused',
      };
    }

    if (this.isInFlight) {
      return (
        this.recentHistory[0] || {
          at: new Date().toISOString(),
          ok: true,
          status: 200,
          latencyMs: 0,
          targetUrl: this.resolveTarget().targetUrl,
        }
      );
    }

    this.isInFlight = true;
    const { targetUrl, isExternalTarget } = this.resolveTarget();
    const sep = targetUrl.includes('?') ? '&' : '?';
    const pingUrlWithBust = `${targetUrl}${sep}_kp=${Date.now()}`;
    const startedAt = Date.now();
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 12_000);

    try {
      const resp = await fetch(pingUrlWithBust, {
        method: 'GET',
        signal: controller.signal,
        headers: {
          'User-Agent': 'WaNexus-SelfPingEngine/3.0',
          'Cache-Control': 'no-store, no-cache',
          'X-Self-Ping': '1',
        },
      });
      const latencyMs = Math.max(1, Date.now() - startedAt);
      const nowIso = new Date().toISOString();

      this.totalPings += 1;
      this.lastPingAt = nowIso;
      this.lastHttpStatus = resp.status;
      this.lastLatencyMs = latencyMs;

      if (!resp.ok) {
        throw new Error(`HTTP ${resp.status}`);
      }

      // Consume tiny body cleanly so socket returns to pool
      await resp.text().catch(() => '');

      this.successCount += 1;
      this.lastPingOk = true;
      this.lastError = null;
      const recovered = this.consecutiveFailures > 0;
      this.consecutiveFailures = 0;

      const entry: SelfPingHistoryItem = {
        at: nowIso,
        ok: true,
        status: resp.status,
        latencyMs,
        targetUrl,
      };
      this.recordHistory(entry);

      if (recovered || this.totalPings === 1) {
        this.onLog?.(
          'success',
          `Self-Ping Engine OK (${resp.status} · ${latencyMs}ms -> ${targetUrl})`
        );
      }
      return entry;
    } catch (err) {
      const latencyMs = Math.max(1, Date.now() - startedAt);
      const nowIso = new Date().toISOString();
      const errMsg =
        (err as Error)?.name === 'AbortError'
          ? 'Timeout (12s)'
          : (err as Error)?.message || 'Network error';

      this.totalPings += 1;
      this.failCount += 1;
      this.consecutiveFailures += 1;
      this.lastPingAt = nowIso;
      this.lastPingOk = false;
      this.lastLatencyMs = latencyMs;
      this.lastError = errMsg.slice(0, 180);

      const entry: SelfPingHistoryItem = {
        at: nowIso,
        ok: false,
        status: this.lastHttpStatus,
        latencyMs,
        targetUrl,
        error: this.lastError,
      };
      this.recordHistory(entry);

      console.warn(`[SelfPingEngine] Ping failed (${targetUrl}): ${this.lastError}`);
      if (this.consecutiveFailures === 1 || this.consecutiveFailures % 3 === 0) {
        this.onLog?.(
          'error',
          `Self-Ping failed (#${this.consecutiveFailures} · ${targetUrl}): ${this.lastError}`
        );
      }

      // Secondary loopback check so local Express stays confirmed responsive
      if (isExternalTarget) {
        void fetch(`http://127.0.0.1:${this.port}/ping`, {
          headers: { 'X-Self-Ping': '1' },
        }).catch(() => {});
      }

      if (!opts.isRetry && !this.isShuttingDown && !this.retryTimer && this.isEnabled()) {
        this.retryTimer = setTimeout(() => {
          this.retryTimer = null;
          void this.executePing({ isRetry: true, force: false, reschedule: false });
        }, 15_000);
      }
      return entry;
    } finally {
      clearTimeout(timeoutId);
      this.isInFlight = false;
      if (opts.reschedule) {
        this.scheduleNext();
      }
    }
  }
}
