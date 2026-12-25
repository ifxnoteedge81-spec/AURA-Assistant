import { useCallback, useEffect, useState } from 'react';
import {
  CheckCircle2,
  Eye,
  History,
  Lock,
  Loader2,
  RefreshCw,
  RotateCcw,
  Send,
  ShieldCheck,
  Sparkles,
  X,
  XCircle,
  Zap,
} from 'lucide-react';
import { authFetch } from '../lib/api';
import type { BotConfig } from '../types';

interface PermanentSafetyPolicy {
  id: string;
  title: string;
  titleBn: string;
  descriptionBn: string;
  locked: true;
}

interface RankedLiquidProvider {
  provider: 'gemini' | 'openrouter' | 'groq' | 'huggingface';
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

interface SnapshotSummary {
  id: string;
  createdAt: string;
  reason: string;
  changedLabels: string[];
}

interface AuditEntry {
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

interface PendingApprovalSummary {
  id: string;
  jid: string;
  contactName: string;
  draftText: string;
  reason: string;
  createdAt: string;
  status: string;
}

interface LiquidStatusResponse {
  engineName: string;
  controlPlaneMode: 'dynamic_liquid';
  dmGroupPipelineIsolated: true;
  permanentPolicies: PermanentSafetyPolicy[];
  routerRanking: RankedLiquidProvider[];
  snapshots: SnapshotSummary[];
  snapshotsCount: number;
  recentAudits: AuditEntry[];
  pendingApprovals?: PendingApprovalSummary[];
  pendingApprovalsCount?: number;
  updatedAt: string;
}

interface CommandRunResult {
  id: string;
  status: 'running' | 'completed' | 'failed';
  providerUsed: string;
  modelUsed: string;
  tokensUsed: number;
  loopBreakerTripped?: boolean;
  queuedApprovalsCount?: number;
  dryRun?: boolean;
  steps: Array<{
    stepNumber: number;
    toolName: string;
    riskLevel?: 'read' | 'write' | 'approval';
    latencyMs?: number;
    queuedForApproval?: boolean;
    outcome: 'ok' | 'error';
    resultSummary: string;
  }>;
  finalReport: string;
}

const PROVIDER_LABELS: Record<string, string> = {
  gemini: 'Google Gemini Pool',
  openrouter: 'OpenRouter Free Pool',
  groq: 'Groq Open-Source LPU',
  huggingface: 'Hugging Face Router',
};

const QUICK_COMMANDS: Array<{ label: string; prompt: string }> = [
  { label: 'API চেক', prompt: 'আমার কানেক্ট করা সব API/রাউটারগুলোর মধ্যে এখন কোনটা সচল আছে লাইভ চেক করে দাও।' },
  { label: 'কী ON/OFF?', prompt: 'বর্তমানে কোন কোন সেটিংস ON আর কোনগুলো OFF আছে এবং রিপ্লাই আরও ফাস্ট করার উপায় দেখাও।' },
  { label: 'সব চ্যাট হিসাব', prompt: 'সব চ্যাট বক্স (প্রাইভেট ও গ্রুপ) স্ক্যান করে মোট হিসাব দেখাও।' },
  { label: 'নিউরন অটো মোড', prompt: 'আমার সব নাম্বারের জন্য নিউরন ভিত্তিক অটো কুলডাউন ও হিউম্যান পেসিং অন করে দাও।' },
  { label: 'Undo আগের মতো', prompt: 'আগের সেটিংস রোলব্যাক (undo) করে আগের মতো করে দাও।' },
];

type DockTab = 'command' | 'safety' | 'audit';

export function LiquidCommandDock({
  config,
  onUpdateConfig,
  onRefreshStatus,
}: {
  config: BotConfig;
  onUpdateConfig: (patch: Partial<BotConfig>) => Promise<void>;
  onRefreshStatus: () => void;
}) {
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<DockTab>('command');
  const [goal, setGoal] = useState('');
  const [running, setRunning] = useState(false);
  const [loadingStatus, setLoadingStatus] = useState(false);
  const [rollingBackId, setRollingBackId] = useState<string | null>(null);
  const [resolvingId, setResolvingId] = useState<string | null>(null);
  const [savingConfig, setSavingConfig] = useState(false);
  const [status, setStatus] = useState<LiquidStatusResponse | null>(null);
  const [lastRun, setLastRun] = useState<CommandRunResult | null>(null);
  const [briefingText, setBriefingText] = useState<string | null>(null);
  const [loadingBriefing, setLoadingBriefing] = useState(false);
  const [feedback, setFeedback] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null);

  const loadLiquidStatus = useCallback(async () => {
    setLoadingStatus(true);
    try {
      const res = await authFetch('/api/liquid/status');
      if (res.ok) {
        const data = (await res.json()) as LiquidStatusResponse;
        setStatus(data);
      }
    } catch {
      // keep existing snapshot
    } finally {
      setLoadingStatus(false);
    }
  }, []);

  useEffect(() => {
    if (!open) return;
    void loadLiquidStatus();
  }, [open, loadLiquidStatus]);

  async function runCommand(promptOverride?: string, dryRun = false) {
    const cleanGoal = (promptOverride ?? goal).trim();
    if (!cleanGoal || running) return;
    setRunning(true);
    setFeedback(null);
    setBriefingText(null);
    setTab('command');
    if (promptOverride) {
      setGoal(promptOverride);
    }
    try {
      const res = await authFetch('/api/liquid/command', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ goal: cleanGoal, source: 'dashboard', dryRun }),
      });
      const data = await res.json().catch(() => ({}));
      if (data.liquidStatus) {
        setStatus(data.liquidStatus as LiquidStatusResponse);
      }
      if (!res.ok) {
        setFeedback({ kind: 'error', text: data.error || 'কমান্ড চালানো যায়নি।' });
        return;
      }
      if (data.run) {
        setLastRun(data.run as CommandRunResult);
      }
      if (!dryRun) {
        setGoal('');
      }
      onRefreshStatus();
    } catch (err) {
      setFeedback({ kind: 'error', text: (err as Error).message || 'নেটওয়ার্ক ত্রুটি।' });
    } finally {
      setRunning(false);
    }
  }

  async function handleFetchBriefing() {
    if (loadingBriefing) return;
    setLoadingBriefing(true);
    setFeedback(null);
    setTab('command');
    try {
      const res = await authFetch('/api/liquid/briefing');
      const data = await res.json().catch(() => ({}));
      if (!res.ok || !data.briefing) {
        setFeedback({ kind: 'error', text: data.error || 'ব্রিফিং লোড হয়নি।' });
        return;
      }
      setBriefingText(String(data.briefing));
    } catch (err) {
      setFeedback({ kind: 'error', text: (err as Error).message || 'নেটওয়ার্ক ত্রুটি।' });
    } finally {
      setLoadingBriefing(false);
    }
  }

  async function handleRollback(snapshotId?: string) {
    if (rollingBackId) return;
    setRollingBackId(snapshotId || '__last__');
    setFeedback(null);
    try {
      const res = await authFetch('/api/liquid/rollback', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(snapshotId ? { snapshotId } : {}),
      });
      const data = await res.json().catch(() => ({}));
      if (data.liquidStatus) {
        setStatus(data.liquidStatus as LiquidStatusResponse);
      }
      if (!res.ok) {
        setFeedback({ kind: 'error', text: data.error || 'রোলব্যাক করা যায়নি।' });
        return;
      }
      setFeedback({
        kind: 'ok',
        text: `আগের সেটিংস ফিরিয়ে আনা হয়েছে (${data.restored?.reason || 'Undo'})।`,
      });
      onRefreshStatus();
    } catch (err) {
      setFeedback({ kind: 'error', text: (err as Error).message || 'রোলব্যাক ব্যর্থ হয়েছে।' });
    } finally {
      setRollingBackId(null);
    }
  }

  const formatTime = (iso: string) => {
    try {
      return new Date(iso).toLocaleString('en-GB', {
        timeZone: 'Asia/Dhaka',
        hour: '2-digit',
        minute: '2-digit',
        day: '2-digit',
        month: 'short',
      });
    } catch {
      return iso;
    }
  };

  async function handleResolveApproval(id: string, approve: boolean) {
    if (resolvingId) return;
    setResolvingId(id);
    setFeedback(null);
    try {
      const res = await authFetch(`/api/liquid/approvals/${encodeURIComponent(id)}/resolve`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ approve }),
      });
      const data = await res.json().catch(() => ({}));
      if (data.liquidStatus) {
        setStatus(data.liquidStatus as LiquidStatusResponse);
      }
      if (!res.ok) {
        setFeedback({ kind: 'error', text: data.error || 'অ্যাপ্রুভাল আপডেট হয়নি।' });
        return;
      }
      setFeedback({
        kind: approve && data.executionOk === false ? 'error' : 'ok',
        text: approve
          ? data.executionSummary
            ? `${data.executionOk === false ? 'অনুমোদিত কিন্তু কার্যকর হয়নি' : 'অনুমোদিত ও বাস্তবায়িত'} (${id}): ${data.executionSummary}`
            : `অনুমোদিত হয়েছে (${id})${data.delivered ? ' ও পাঠানো হয়েছে।' : '।'}`
          : `বাতিল করা হয়েছে (${id})।`,
      });
      onRefreshStatus();
    } catch (err) {
      setFeedback({ kind: 'error', text: (err as Error).message || 'নেটওয়ার্ক ত্রুটি।' });
    } finally {
      setResolvingId(null);
    }
  }

  async function handleAgentConfigChange(patch: Partial<BotConfig>) {
    if (savingConfig) return;
    setSavingConfig(true);
    setFeedback(null);
    try {
      await onUpdateConfig(patch);
      void loadLiquidStatus();
    } catch (err) {
      setFeedback({ kind: 'error', text: (err as Error).message || 'সেটিংস সেভ হয়নি।' });
    } finally {
      setSavingConfig(false);
    }
  }

  const pendingCount = status?.pendingApprovalsCount || 0;
  const agentModeEnabled = config.agentModeEnabled !== false;
  const agentMaxSteps = Math.max(2, Math.min(6, Number(config.agentMaxSteps ?? 5)));
  const agentRequireApproval = config.agentRequireApproval !== false;
  const dailyBriefingEnabled = config.dailyBriefingEnabled !== false;

  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="fixed bottom-5 right-5 z-40 flex items-center gap-2 rounded-full bg-slate-900 px-4 py-2.5 text-xs font-semibold text-white shadow-lg border border-slate-700/60 hover:bg-slate-800 transition-colors cursor-pointer"
        title="Open Dynamic Liquid Control Engine"
      >
        <span className="h-2 w-2 rounded-full bg-emerald-400" />
        <Sparkles className="w-3.5 h-3.5 text-emerald-300" />
        <span>Liquid Control</span>
        <span className="rounded bg-emerald-500/20 px-1.5 py-0.5 text-[10px] font-mono text-emerald-200">
          {status?.permanentPolicies?.length || 7} Guards
        </span>
        {pendingCount > 0 && (
          <span className="rounded bg-amber-400 px-1.5 py-0.5 text-[10px] font-mono font-bold text-slate-950">
            {pendingCount} Pending
          </span>
        )}
      </button>
    );
  }

  return (
    <div className="fixed bottom-4 right-4 z-50 w-[min(94vw,440px)] max-h-[82vh] flex flex-col rounded-2xl bg-white border border-slate-200 shadow-2xl overflow-hidden">
      {/* Header */}
      <div className="px-4 py-3 bg-slate-900 text-white flex items-center justify-between gap-2 shrink-0">
        <div className="flex items-center gap-2 min-w-0">
          <div className="h-7 w-7 rounded-lg bg-emerald-500/20 border border-emerald-400/30 flex items-center justify-center shrink-0">
            <Sparkles className="w-4 h-4 text-emerald-300" />
          </div>
          <div className="min-w-0">
            <div className="text-xs font-bold tracking-tight truncate">
              Dynamic Liquid Control Engine
            </div>
            <div className="text-[10px] text-slate-300 truncate">
              Control Plane + Self-Chat · DM/Group Isolated
            </div>
          </div>
        </div>
        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={() => void loadLiquidStatus()}
            disabled={loadingStatus}
            className="p-1.5 rounded-lg text-slate-300 hover:text-white hover:bg-white/10 cursor-pointer disabled:opacity-50"
            title="Refresh Liquid Engine status"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loadingStatus ? 'animate-spin' : ''}`} />
          </button>
          <button
            type="button"
            onClick={() => setOpen(false)}
            className="p-1.5 rounded-lg text-slate-300 hover:text-white hover:bg-white/10 cursor-pointer"
            title="Minimize"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Tabs */}
      <div className="px-3 pt-2.5 pb-2 bg-slate-50 border-b border-slate-200 flex items-center gap-1 shrink-0">
        <button
          type="button"
          onClick={() => setTab('command')}
          className={`flex-1 py-1.5 px-2.5 rounded-lg text-[11px] font-semibold flex items-center justify-center gap-1.5 cursor-pointer transition-colors ${
            tab === 'command'
              ? 'bg-white text-slate-900 border border-slate-200 shadow-xs'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <Zap className="w-3.5 h-3.5 text-emerald-600" />
          Command
        </button>
        <button
          type="button"
          onClick={() => setTab('safety')}
          className={`flex-1 py-1.5 px-2.5 rounded-lg text-[11px] font-semibold flex items-center justify-center gap-1.5 cursor-pointer transition-colors ${
            tab === 'safety'
              ? 'bg-white text-slate-900 border border-slate-200 shadow-xs'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <ShieldCheck className="w-3.5 h-3.5 text-emerald-600" />
          Safety &amp; Router
        </button>
        <button
          type="button"
          onClick={() => setTab('audit')}
          className={`flex-1 py-1.5 px-2.5 rounded-lg text-[11px] font-semibold flex items-center justify-center gap-1.5 cursor-pointer transition-colors ${
            tab === 'audit'
              ? 'bg-white text-slate-900 border border-slate-200 shadow-xs'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <History className="w-3.5 h-3.5 text-emerald-600" />
          Undo &amp; Audit
          {status && status.snapshotsCount > 0 && (
            <span className="font-mono text-[10px] text-emerald-700">
              {status.snapshotsCount}
            </span>
          )}
        </button>
      </div>

      {/* Body */}
      <div className="flex-1 overflow-y-auto p-3.5 space-y-3 text-xs">
        {feedback && (
          <div
            className={`p-2.5 rounded-xl border flex items-start gap-2 ${
              feedback.kind === 'ok'
                ? 'bg-emerald-50 border-emerald-200 text-emerald-800'
                : 'bg-red-50 border-red-200 text-red-700'
            }`}
          >
            {feedback.kind === 'ok' ? (
              <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
            ) : (
              <XCircle className="w-4 h-4 shrink-0 mt-0.5" />
            )}
            <span className="leading-relaxed">{feedback.text}</span>
          </div>
        )}

        {tab === 'command' && (
          <>
            <div className="text-[11px] text-slate-600 leading-relaxed bg-slate-50 border border-slate-200 rounded-xl p-2.5">
              যে কোনো ট্যাব থেকেই বাংলায় বা ইংরেজিতে কথা বলে পুরো কন্ট্রোল প্যানেল নিয়ন্ত্রণ করুন—সেটিংস, চ্যাট স্ক্যান, API লাইভ চেক, প্ল্যানিং বা Undo। পাবলিক গ্রুপ ও DM রুলস সম্পূর্ণ আলাদা ও সুরক্ষিত থাকবে।
            </div>

            <div className="flex flex-wrap gap-1.5">
              <button
                type="button"
                disabled={loadingBriefing}
                onClick={() => void handleFetchBriefing()}
                className="px-2.5 py-1 rounded-full text-[11px] font-medium bg-sky-50 text-sky-800 border border-sky-200 hover:bg-sky-100 disabled:opacity-50 cursor-pointer"
              >
                {loadingBriefing ? 'লোড হচ্ছে...' : 'ব্রিফিং'}
              </button>
              {QUICK_COMMANDS.map((chip) => (
                <button
                  key={chip.label}
                  type="button"
                  disabled={running}
                  onClick={() => void runCommand(chip.prompt)}
                  className="px-2.5 py-1 rounded-full text-[11px] font-medium bg-emerald-50 text-emerald-800 border border-emerald-200 hover:bg-emerald-100 disabled:opacity-50 cursor-pointer"
                >
                  {chip.label}
                </button>
              ))}
            </div>

            <form
              onSubmit={(e) => {
                e.preventDefault();
                void runCommand();
              }}
              className="space-y-2"
            >
              <textarea
                value={goal}
                onChange={(e) => setGoal(e.target.value)}
                rows={3}
                placeholder="যেমন: 017... নাম্বারের সাথে সব কথা স্ক্যান করে দাও / কোন API সচল চেক করো / সব নাম্বারে নিউরন মোড অন করো..."
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-900 placeholder:text-slate-400 focus:outline-none focus:border-emerald-500 resize-none"
              />
              <div className="flex items-center justify-between gap-2">
                <button
                  type="button"
                  onClick={() => void handleRollback()}
                  disabled={Boolean(rollingBackId) || !status || status.snapshotsCount === 0}
                  className="px-2.5 py-1.5 rounded-lg text-[11px] font-medium text-slate-700 bg-white border border-slate-200 hover:bg-slate-50 flex items-center gap-1 disabled:opacity-40 cursor-pointer"
                  title="Undo last control-plane change"
                >
                  <RotateCcw className="w-3.5 h-3.5" />
                  Undo Last
                </button>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    disabled={running || !goal.trim()}
                    onClick={() => void runCommand(undefined, true)}
                    className="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold bg-amber-50 text-amber-800 border border-amber-200 hover:bg-amber-100 flex items-center gap-1 disabled:opacity-50 cursor-pointer"
                    title="Simulate what would change without applying"
                  >
                    <Eye className="w-3.5 h-3.5" />
                    Preview
                  </button>
                  <button
                    type="submit"
                    disabled={running || !goal.trim()}
                    className="px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-emerald-600 text-white hover:bg-emerald-700 flex items-center gap-1.5 disabled:opacity-50 cursor-pointer"
                  >
                    {running ? (
                      <>
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        চলছে...
                      </>
                    ) : (
                      <>
                        <Send className="w-3.5 h-3.5" />
                        Run Command
                      </>
                    )}
                  </button>
                </div>
              </div>
            </form>

            {briefingText && (
              <div className="rounded-xl border border-sky-200 bg-sky-50/70 p-3 space-y-1.5">
                <div className="flex items-center justify-between text-[10px] font-mono font-semibold text-sky-800 uppercase">
                  <span>Zero-Token Daily Briefing</span>
                  <button
                    type="button"
                    onClick={() => setBriefingText(null)}
                    className="text-sky-700 hover:text-sky-900 cursor-pointer"
                  >
                    Close
                  </button>
                </div>
                <div className="text-xs text-slate-800 whitespace-pre-wrap leading-relaxed">
                  {briefingText}
                </div>
              </div>
            )}

            {lastRun && (
              <div
                className={`rounded-xl border p-3 space-y-2 ${
                  lastRun.dryRun
                    ? 'border-amber-200 bg-amber-50/50'
                    : 'border-slate-200 bg-slate-50'
                }`}
              >
                <div className="flex items-center justify-between gap-2 text-[10px] font-mono text-slate-600">
                  <span className="font-semibold text-emerald-700 uppercase flex items-center gap-1.5">
                    {lastRun.dryRun && (
                      <span className="px-1.5 py-0.5 rounded bg-amber-200 text-amber-900">
                        DRY-RUN
                      </span>
                    )}
                    <span>
                      {lastRun.providerUsed} · {lastRun.modelUsed}
                    </span>
                  </span>
                  <span>
                    {lastRun.steps.length} step(s) · {lastRun.tokensUsed} tok
                  </span>
                </div>
                <div className="text-xs text-slate-800 whitespace-pre-wrap leading-relaxed max-h-56 overflow-y-auto">
                  {lastRun.finalReport}
                </div>
                {lastRun.steps.length > 0 && (
                  <div className="pt-2 border-t border-slate-200 space-y-1">
                    <div className="text-[10px] font-semibold text-slate-500 uppercase tracking-wide">
                      Steps Executed ({lastRun.steps.length})
                      {lastRun.loopBreakerTripped ? ' · Loop-Breaker Stopped' : ''}
                    </div>
                    {lastRun.steps.map((s) => (
                      <div key={s.stepNumber} className="text-[10px] font-mono text-slate-600 flex items-center gap-1.5 min-w-0">
                        <span
                          className={`px-1 py-0.5 rounded uppercase shrink-0 ${
                            s.queuedForApproval
                              ? 'bg-amber-100 text-amber-800'
                              : s.outcome === 'ok'
                                ? 'bg-emerald-100 text-emerald-800'
                                : 'bg-red-100 text-red-700'
                          }`}
                        >
                          {s.queuedForApproval ? 'approval' : s.riskLevel || s.outcome}
                        </span>
                        <span className="truncate">
                          {s.stepNumber}. [{s.toolName}] {s.latencyMs !== undefined ? `${s.latencyMs}ms · ` : ''}{s.resultSummary}
                        </span>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            )}
          </>
        )}

        {tab === 'safety' && (
          <div className="space-y-3">
            <div className="p-2.5 rounded-xl bg-white border border-slate-200 space-y-2.5">
              <div className="text-[11px] font-semibold text-slate-800 uppercase tracking-wide">
                Bounded Agentic Controls
              </div>
              <div className="flex items-center justify-between gap-2">
                <div>
                  <div className="text-[11px] font-medium text-slate-900">Agent Mode</div>
                  <div className="text-[10px] text-slate-500">Multi-step bounded loop</div>
                </div>
                <button
                  type="button"
                  disabled={savingConfig}
                  onClick={() => void handleAgentConfigChange({ agentModeEnabled: !agentModeEnabled })}
                  className={`px-3 py-1 rounded-lg text-[10px] font-bold uppercase cursor-pointer ${
                    agentModeEnabled
                      ? 'bg-emerald-600 text-white hover:bg-emerald-700'
                      : 'bg-slate-200 text-slate-700 hover:bg-slate-300'
                  }`}
                >
                  {agentModeEnabled ? 'ON' : 'OFF'}
                </button>
              </div>
              <div className="flex items-center justify-between gap-2">
                <div>
                  <div className="text-[11px] font-medium text-slate-900">Approval Gate (101)</div>
                  <div className="text-[10px] text-slate-500">Hold outbound / kick tools</div>
                </div>
                <button
                  type="button"
                  disabled={savingConfig}
                  onClick={() => void handleAgentConfigChange({ agentRequireApproval: !agentRequireApproval })}
                  className={`px-3 py-1 rounded-lg text-[10px] font-bold uppercase cursor-pointer ${
                    agentRequireApproval
                      ? 'bg-emerald-600 text-white hover:bg-emerald-700'
                      : 'bg-amber-500 text-white hover:bg-amber-600'
                  }`}
                >
                  {agentRequireApproval ? 'ON' : 'OFF'}
                </button>
              </div>
              <div className="flex items-center justify-between gap-2">
                <div>
                  <div className="text-[11px] font-medium text-slate-900">Max Steps / Mission</div>
                  <div className="text-[10px] text-slate-500">Loop bound (2–6 steps)</div>
                </div>
                <div className="flex items-center gap-1">
                  {[2, 3, 4, 5, 6].map((n) => (
                    <button
                      key={n}
                      type="button"
                      disabled={savingConfig}
                      onClick={() => void handleAgentConfigChange({ agentMaxSteps: n })}
                      className={`w-6 h-6 rounded-md text-[11px] font-mono font-semibold cursor-pointer ${
                        agentMaxSteps === n
                          ? 'bg-slate-900 text-white'
                          : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                      }`}
                    >
                      {n}
                    </button>
                  ))}
                </div>
              </div>
              <div className="flex items-center justify-between gap-2">
                <div>
                  <div className="text-[11px] font-medium text-slate-900">Daily Briefing (09:00 / 22:00)</div>
                  <div className="text-[10px] text-slate-500">Zero-token Self-Chat summary (Dhaka)</div>
                </div>
                <button
                  type="button"
                  disabled={savingConfig}
                  onClick={() => void handleAgentConfigChange({ dailyBriefingEnabled: !dailyBriefingEnabled })}
                  className={`px-3 py-1 rounded-lg text-[10px] font-bold uppercase cursor-pointer ${
                    dailyBriefingEnabled
                      ? 'bg-emerald-600 text-white hover:bg-emerald-700'
                      : 'bg-slate-200 text-slate-700 hover:bg-slate-300'
                  }`}
                >
                  {dailyBriefingEnabled ? 'ON' : 'OFF'}
                </button>
              </div>
            </div>

            <div className="p-2.5 rounded-xl bg-emerald-50 border border-emerald-200 text-emerald-900 space-y-1">
              <div className="flex items-center gap-1.5 font-semibold text-xs">
                <Lock className="w-3.5 h-3.5 text-emerald-700" />
                DM ও Group রুলস সম্পূর্ণ আলাদা (Isolated)
              </div>
              <div className="text-[11px] leading-relaxed text-emerald-800">
                পাবলিক গ্রুপ ও প্রাইভেট নাম্বারে মেসেজ পাঠানো সবসময় আগের ফিক্সড রুলস, অ্যান্টি-ব্যান, বট গার্ড ও হিউম্যান পেসিংয়েই চলবে। ডাইনামিক লিকুইড ইঞ্জিন শুধু আপনার কন্ট্রোল প্যানেল ও সেলফ-চ্যাটে কাজ করে।
              </div>
            </div>

            <div className="space-y-1.5">
              <div className="text-[11px] font-semibold text-slate-700 uppercase tracking-wide">
                Permanent Locked Guards ({status?.permanentPolicies.length || 0})
              </div>
              {(status?.permanentPolicies || []).map((pol) => (
                <div
                  key={pol.id}
                  className="p-2.5 rounded-xl border border-slate-200 bg-white space-y-0.5"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-semibold text-slate-900 text-[11px]">
                      {pol.titleBn}
                    </span>
                    <span className="px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 text-[10px] font-mono flex items-center gap-1">
                      <Lock className="w-2.5 h-2.5" />
                      LOCKED
                    </span>
                  </div>
                  <div className="text-[11px] text-slate-600 leading-relaxed">
                    {pol.descriptionBn}
                  </div>
                </div>
              ))}
            </div>

            <div className="space-y-1.5">
              <div className="text-[11px] font-semibold text-slate-700 uppercase tracking-wide">
                Control-Plane Liquid Router Ranking
              </div>
              {(status?.routerRanking || []).map((r, idx) => (
                <div
                  key={r.provider}
                  className="p-2.5 rounded-xl border border-slate-200 bg-slate-50 flex items-center justify-between gap-2"
                >
                  <div className="min-w-0">
                    <div className="text-[11px] font-semibold text-slate-900 truncate">
                      #{idx + 1} {PROVIDER_LABELS[r.provider] || r.provider}
                    </div>
                    <div className="text-[10px] font-mono text-slate-500">
                      OK:{r.successCount} · Fail:{r.failureCount}
                      {r.emaLatencyMs !== null ? ` · ${r.emaLatencyMs}ms` : ''}
                      {r.cooldownRemainingMs > 0
                        ? ` · wait ${Math.ceil(r.cooldownRemainingMs / 1000)}s`
                        : ''}
                    </div>
                    {r.lastError && (
                      <div className="text-[10px] text-red-600 truncate max-w-[260px]" title={r.lastError}>
                        {r.lastError}
                      </div>
                    )}
                  </div>
                  <span
                    className={`px-2 py-0.5 rounded text-[10px] font-mono uppercase shrink-0 ${
                      r.status === 'ready'
                        ? 'bg-emerald-100 text-emerald-800'
                        : r.status === 'degraded'
                          ? 'bg-amber-100 text-amber-800'
                          : r.status === 'cooldown'
                            ? 'bg-red-100 text-red-700'
                            : 'bg-slate-200 text-slate-600'
                    }`}
                  >
                    {r.status}
                  </span>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'audit' && (
          <div className="space-y-3">
            <div className="space-y-1.5">
              <div className="text-[11px] font-semibold text-slate-700 uppercase tracking-wide flex items-center justify-between">
                <span>Pending Approval Queue (101)</span>
                <span className="font-mono text-amber-700">{pendingCount}</span>
              </div>
              {!status?.pendingApprovals || status.pendingApprovals.length === 0 ? (
                <div className="p-2.5 rounded-xl border border-dashed border-slate-300 text-slate-500 text-[11px] text-center">
                  কোনো পেন্ডিং অ্যাপ্রুভাল নেই।
                </div>
              ) : (
                <div className="space-y-1.5">
                  {status.pendingApprovals.map((apr) => (
                    <div
                      key={apr.id}
                      className="p-2.5 rounded-xl border border-amber-200 bg-amber-50/70 space-y-1.5"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-[11px] font-semibold text-slate-900 truncate">
                          {apr.contactName}
                        </span>
                        <span className="text-[10px] font-mono text-amber-800 shrink-0">
                          {apr.id}
                        </span>
                      </div>
                      <div className="text-[11px] text-slate-700 line-clamp-2 whitespace-pre-wrap">
                        {apr.draftText}
                      </div>
                      <div className="text-[10px] text-slate-500">{apr.reason}</div>
                      <div className="flex items-center gap-1.5 pt-0.5">
                        <button
                          type="button"
                          disabled={resolvingId === apr.id}
                          onClick={() => void handleResolveApproval(apr.id, true)}
                          className="px-2.5 py-1 rounded-lg text-[10px] font-semibold bg-emerald-600 text-white hover:bg-emerald-700 disabled:opacity-50 cursor-pointer"
                        >
                          Approve
                        </button>
                        <button
                          type="button"
                          disabled={resolvingId === apr.id}
                          onClick={() => void handleResolveApproval(apr.id, false)}
                          className="px-2.5 py-1 rounded-lg text-[10px] font-semibold bg-white border border-red-200 text-red-700 hover:bg-red-50 disabled:opacity-50 cursor-pointer"
                        >
                          Reject
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="flex items-center justify-between gap-2 pt-1">
              <div className="text-[11px] font-semibold text-slate-700 uppercase tracking-wide">
                Auto-Snapshots ({status?.snapshotsCount || 0})
              </div>
              <button
                type="button"
                onClick={() => void handleRollback()}
                disabled={Boolean(rollingBackId) || !status || status.snapshotsCount === 0}
                className="px-2.5 py-1 rounded-lg text-[11px] font-semibold bg-slate-900 text-white hover:bg-slate-800 flex items-center gap-1 disabled:opacity-40 cursor-pointer"
              >
                <RotateCcw className="w-3 h-3" />
                Undo Last
              </button>
            </div>

            {!status || status.snapshots.length === 0 ? (
              <div className="p-3 rounded-xl border border-dashed border-slate-300 text-slate-500 text-[11px] text-center">
                এখনো কোনো রোলব্যাক স্ন্যাপশট নেই। কমান্ড দিয়ে সেটিংস বদলালে অটো ব্যাকআপ এখানে জমা হবে।
              </div>
            ) : (
              <div className="space-y-1.5">
                {status.snapshots.map((snap) => (
                  <div
                    key={snap.id}
                    className="p-2.5 rounded-xl border border-slate-200 bg-white flex items-center justify-between gap-2"
                  >
                    <div className="min-w-0">
                      <div className="text-[11px] font-medium text-slate-900 truncate">
                        {snap.reason}
                      </div>
                      <div className="text-[10px] font-mono text-slate-500">
                        {formatTime(snap.createdAt)}
                      </div>
                    </div>
                    <button
                      type="button"
                      disabled={Boolean(rollingBackId)}
                      onClick={() => void handleRollback(snap.id)}
                      className="px-2.5 py-1 rounded-lg text-[10px] font-semibold bg-emerald-50 text-emerald-800 border border-emerald-200 hover:bg-emerald-100 shrink-0 disabled:opacity-50 cursor-pointer"
                    >
                      {rollingBackId === snap.id ? 'Restoring...' : 'Restore'}
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div className="space-y-1.5 pt-1">
              <div className="text-[11px] font-semibold text-slate-700 uppercase tracking-wide">
                Recent Control Audit ({status?.recentAudits.length || 0})
              </div>
              {!status || status.recentAudits.length === 0 ? (
                <div className="p-3 rounded-xl border border-dashed border-slate-300 text-slate-500 text-[11px] text-center">
                  কোনো কন্ট্রোল কমান্ড লগ নেই।
                </div>
              ) : (
                <div className="space-y-1.5">
                  {status.recentAudits.map((aud) => (
                    <div
                      key={aud.id}
                      className="p-2.5 rounded-xl border border-slate-200 bg-slate-50 space-y-1"
                    >
                      <div className="flex items-center justify-between gap-2 text-[10px] font-mono text-slate-500">
                        <span className="uppercase">
                          {aud.source} · {aud.providerUsed}
                        </span>
                        <span>
                          {aud.latencyMs}ms · {formatTime(aud.timestamp)}
                        </span>
                      </div>
                      <div className="text-[11px] font-medium text-slate-900 truncate">
                        {aud.goal}
                      </div>
                      <div className="text-[10px] text-slate-600 line-clamp-2">
                        {aud.summary}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
