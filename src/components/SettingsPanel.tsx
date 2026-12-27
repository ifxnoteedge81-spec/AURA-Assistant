import React, { useCallback, useEffect, useState } from 'react';
import {
  Activity,
  Check,
  CheckCircle2,
  Copy,
  KeyRound,
  Lock,
  RefreshCw,
  Save,
  Send,
  Settings,
  Terminal,
  AlertTriangle,
  Loader2,
  Sparkles,
  XCircle,
} from 'lucide-react';
import { authFetch } from '../lib/api';
import type {
  AgentRunRecord,
  AiProvidersTestResponse,
  BotConfig,
  SystemEnvStatusResponse,
  TelegramBotStatusSnapshot,
} from '../types';

interface SettingsPanelProps {
  config: BotConfig;
  onUpdateConfig: (patch: Partial<BotConfig>) => Promise<void>;
  onLockNow: () => void;
  onRefreshStatus?: () => void;
}

export const SettingsPanel: React.FC<SettingsPanelProps> = ({
  config,
  onUpdateConfig,
  onLockNow,
  onRefreshStatus,
}) => {
  const [envStatus, setEnvStatus] = useState<SystemEnvStatusResponse | null>(null);
  const [loadingEnv, setLoadingEnv] = useState(false);

  const [ownerName, setOwnerName] = useState(config.ownerName);
  const [ownerProfession, setOwnerProfession] = useState(config.ownerProfession);
  const [ownerLocation, setOwnerLocation] = useState(config.ownerLocation);
  const [dailyLimit, setDailyLimit] = useState(config.dailyReplyLimit);
  const [cooldownSec, setCooldownSec] = useState(Math.round((config.cooldownMs || 0) / 1000));
  const [takeoverMin, setTakeoverMin] = useState(
    Math.max(1, Math.round((config.takeoverPauseMs || 1800000) / 60000))
  );
  const [microBurstSpreadSec, setMicroBurstSpreadSec] = useState(config.microBurstSpreadSec ?? 55);

  const [saving, setSaving] = useState(false);
  const [saveMsg, setSaveMsg] = useState<string | null>(null);
  const [saveErr, setSaveErr] = useState<string | null>(null);

  const [newPin, setNewPin] = useState('');
  const [pinMsg, setPinMsg] = useState<string | null>(null);
  const [pinErr, setPinErr] = useState<string | null>(null);
  const [copiedCmd, setCopiedCmd] = useState<string | null>(null);

  const [tgStatus, setTgStatus] = useState<TelegramBotStatusSnapshot | null>(null);
  const [tgBusy, setTgBusy] = useState(false);
  const [tgMsg, setTgMsg] = useState<string | null>(null);
  const [tgErr, setTgErr] = useState<string | null>(null);
  const [testingAi, setTestingAi] = useState(false);
  const [aiTestResult, setAiTestResult] = useState<AiProvidersTestResponse | null>(null);
  const [aiTestError, setAiTestError] = useState<string | null>(null);

  // Natural-language Total Settings & Scan Command Bar
  const [nlCommand, setNlCommand] = useState('');
  const [nlRunning, setNlRunning] = useState(false);
  const [nlError, setNlError] = useState<string | null>(null);
  const [nlRun, setNlRun] = useState<AgentRunRecord | null>(null);

  useEffect(() => {
    setOwnerName(config.ownerName);
    setOwnerProfession(config.ownerProfession);
    setOwnerLocation(config.ownerLocation);
    setDailyLimit(config.dailyReplyLimit);
    setCooldownSec(Math.round((config.cooldownMs || 0) / 1000));
    setTakeoverMin(Math.max(1, Math.round((config.takeoverPauseMs || 1800000) / 60000)));
    setMicroBurstSpreadSec(config.microBurstSpreadSec ?? 55);
  }, [config]);

  const loadEnvStatus = useCallback(async () => {
    setLoadingEnv(true);
    try {
      const [envRes, tgRes] = await Promise.all([
        authFetch('/api/system/env-status'),
        authFetch('/api/telegram/status'),
      ]);
      if (envRes.ok) {
        setEnvStatus((await envRes.json()) as SystemEnvStatusResponse);
      }
      if (tgRes.ok) {
        setTgStatus((await tgRes.json()) as TelegramBotStatusSnapshot);
      }
    } catch {
      // ignore transient poll failure
    } finally {
      setLoadingEnv(false);
    }
  }, []);

  useEffect(() => {
    void loadEnvStatus();
  }, [loadEnvStatus]);

  async function handleRunNaturalCommand(commandOverride?: string) {
    const goal = (commandOverride ?? nlCommand).trim();
    if (!goal || goal.length < 3) return;
    setNlRunning(true);
    setNlError(null);
    setNlRun(null);
    try {
      const res = await authFetch('/api/agent/run', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ goal }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setNlError(data.error || 'Could not execute command.');
        return;
      }
      if (data.run) setNlRun(data.run as AgentRunRecord);
      if (!commandOverride) setNlCommand('');
      onRefreshStatus?.();
      void loadEnvStatus();
    } catch (err) {
      setNlError((err as Error).message || 'Could not execute command.');
    } finally {
      setNlRunning(false);
    }
  }

  async function handleRunProviderHealthCheck() {
    setTestingAi(true);
    setAiTestError(null);
    try {
      const res = await authFetch('/api/ai/test-providers', { method: 'POST' });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || 'Provider health test failed.');
      }
      setAiTestResult(data as AiProvidersTestResponse);
      await loadEnvStatus();
    } catch (err) {
      setAiTestError((err as Error).message || 'Could not verify providers.');
    } finally {
      setTestingAi(false);
    }
  }

  async function handleSetupTelegramWebhook() {
    setTgBusy(true);
    setTgMsg(null);
    setTgErr(null);
    try {
      const res = await authFetch('/api/telegram/setup-webhook', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ baseUrl: window.location.origin }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setTgErr(data.error || 'Could not activate Telegram Webhook.');
      } else {
        setTgStatus(data.status || null);
        setTgMsg(
          `Telegram Webhook ও Mini App চালু হয়েছে! (${data.status?.botUsername ? `@${data.status.botUsername}` : 'Bot Active'})`
        );
      }
    } catch (err) {
      setTgErr((err as Error).message || 'Telegram setup failed.');
    } finally {
      setTgBusy(false);
    }
  }

  async function handleSaveRuntimeSettings(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setSaveMsg(null);
    setSaveErr(null);
    try {
      await onUpdateConfig({
        ownerName: ownerName.trim() || 'Sir',
        ownerProfession: ownerProfession.trim(),
        ownerLocation: ownerLocation.trim(),
        dailyReplyLimit: Math.max(10, Math.min(1000, Number(dailyLimit) || 120)),
        cooldownMs: Math.max(0, Math.min(300, Number(cooldownSec) || 0)) * 1000,
        takeoverPauseMs: Math.max(1, Math.min(240, Number(takeoverMin) || 30)) * 60000,
        microBurstSpreadSec: Math.max(0, Math.min(120, Math.round(Number(microBurstSpreadSec) || 0))),
      });
      setSaveMsg('Settings saved cleanly.');
    } catch (err) {
      setSaveErr((err as Error).message || 'Could not save settings.');
    } finally {
      setSaving(false);
    }
  }

  async function handleToggle(patch: Partial<BotConfig>, label: string) {
    setSaveErr(null);
    setSaveMsg(null);
    try {
      await onUpdateConfig(patch);
      setSaveMsg(`${label} updated.`);
    } catch (err) {
      setSaveErr((err as Error).message || 'Failed to update toggle.');
    }
  }

  async function handleSavePin(e: React.FormEvent) {
    e.preventDefault();
    setPinErr(null);
    setPinMsg(null);
    try {
      const res = await authFetch('/api/security/pin', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ action: 'set', pin: newPin }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setPinErr(data.error || 'Could not update PIN.');
        return;
      }
      setNewPin('');
      setPinMsg('Dashboard PIN saved.');
      void loadEnvStatus();
    } catch (err) {
      setPinErr((err as Error).message || 'Could not update PIN.');
    }
  }

  function handleCopy(id: string, text: string) {
    void navigator.clipboard?.writeText(text);
    setCopiedCmd(id);
    setTimeout(() => setCopiedCmd(null), 2000);
  }

  const termuxWizardCmd = 'bash setup-termux.sh';
  const termuxSingleVarCmd = 'bash setup-termux.sh --env-only';
  const termuxBootCmd = 'NODE_ENV=production npx tsx server.ts';

  return (
    <div className="space-y-6">
      {/* Runtime Summary Header */}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="bg-white border border-slate-200 rounded-xl p-5 space-y-1">
          <div className="text-xs font-medium text-slate-500">Runtime Environment</div>
          <div className="text-base font-semibold text-slate-900 flex items-center gap-2">
            <Settings className="w-4 h-4 text-emerald-600" />
            {envStatus?.runtime.isRender
              ? 'Render 24/7 Cloud'
              : envStatus?.runtime.isNetlify
                ? 'Netlify 24/7 + 15m Background'
                : envStatus?.runtime.isVercel
                  ? 'Vercel 24/7 Serverless'
                  : envStatus?.runtime.isTermux
                    ? 'Android Termux'
                    : envStatus?.runtime.platform || 'Node.js'}{' '}
            · {envStatus?.runtime.nodeVersion || 'v22'}
          </div>
          <div className="text-xs text-slate-600">
            {envStatus?.runtime.isRender
              ? `24/7 Node Worker · Port ${envStatus?.runtime.port || 3000} · RAM ${envStatus?.runtime.memoryMb ?? '—'} MB`
              : envStatus?.runtime.isNetlify
                ? 'HTTPS Webhook + 15m Background Worker'
                : envStatus?.runtime.isVercel
                  ? 'HTTPS Edge Webhook · Always Ready'
                  : `Port ${envStatus?.runtime.port || 3000} · RAM ${envStatus?.runtime.memoryMb ?? '—'} MB`}
          </div>
        </div>

        <div className="bg-white border border-slate-200 rounded-xl p-5 space-y-1">
          <div className="text-xs font-medium text-slate-500">AI Keys Active (Render / Env)</div>
          <div className="text-base font-semibold text-slate-900">
            Gemini: {envStatus?.geminiKeysCount ?? 0} · Groq: {envStatus?.groqKeysCount ?? 0} · OR: {envStatus?.openRouterKeysCount ?? 0} · HF: {envStatus?.huggingFaceKeysCount ?? 0}
          </div>
          <div className="text-xs text-slate-600">
            Owner Lock: {envStatus?.runtime.ownerEmail || 'ifxnoteedge81@gmail.com'}
          </div>
        </div>

        <div className="bg-white border border-slate-200 rounded-xl p-5 space-y-1">
          <div className="text-xs font-medium text-slate-500">Firestore &amp; Keep-Alive</div>
          <div className="text-base font-semibold text-slate-900">
            DB: {envStatus?.firestore.configuredProjectId || 'gen-lang-client-0860563178'}
          </div>
          <div className="text-xs text-slate-600">
            Self-Ping:{' '}
            {envStatus?.runtime.selfPingEnabled
              ? `Active (Every ${Number(((envStatus.runtime.selfPingIntervalMs || 150000) / 60000).toFixed(1))}m · ${
                  envStatus.runtime.selfPingIsExternal ? 'External' : 'Loopback'
                })`
              : 'Off'}
          </div>
        </div>
      </div>

      {/* Natural-Language Total Settings & Scan Command Bar */}
      <section className="bg-white border border-emerald-200 rounded-xl p-5 space-y-3">
        <div className="flex items-start justify-between gap-3 flex-wrap">
          <div>
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <Sparkles className="w-4 h-4 text-emerald-600" />
              Natural-Language Control Console (লিখেই সব সেটিংস, API চেক ও চ্যাট স্ক্যান করুন)
            </h2>
            <p className="text-xs text-slate-500 mt-0.5">
              আলাদা সেটিংস খোঁজা ছাড়াই যেকোনো নির্দেশ বাংলা বা ইংরেজিতে লিখুন—নাম্বার ধরে চ্যাট স্ক্যান, লাইভ API/রাউটার চেক, গ্রুপ অন/অফ বা নিউরন অটো মোড সবই এখান থেকে হবে।
            </p>
          </div>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            void handleRunNaturalCommand();
          }}
          className="flex flex-col sm:flex-row gap-2"
        >
          <input
            type="text"
            value={nlCommand}
            onChange={(e) => setNlCommand(e.target.value)}
            placeholder="যেমন: 017xxxxxxxx নাম্বারের সব কনভার্সেশন স্ক্যান করে দাও, অথবা কোন কোন API সচল আছে দেখো..."
            className="flex-1 px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50 focus:outline-none focus:ring-2 focus:ring-emerald-500/30 focus:border-emerald-500"
          />
          <button
            type="submit"
            disabled={nlRunning || nlCommand.trim().length < 3}
            className="px-4 py-2 text-xs font-semibold rounded-lg bg-emerald-600 text-white hover:bg-emerald-700 disabled:opacity-60 inline-flex items-center justify-center gap-1.5 whitespace-nowrap cursor-pointer"
          >
            {nlRunning ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Send className="w-3.5 h-3.5" />}
            {nlRunning ? 'Executing...' : 'Run Command'}
          </button>
        </form>

        <div className="flex flex-wrap gap-1.5">
          {[
            'কোন কোন API ও রাউটার এখন সচল আছে লাইভ চেক করে দাও',
            'সব প্রাইভেট ও গ্রুপ কুলডাউন অটো নিউরন মোডে সেট করে দাও',
            'সব চ্যাট বক্সে মোট কতগুলো মেসেজ আছে দেখাও',
            'আমার বর্তমান সব সেটিংসের কোনটা ON আর কোনটা OFF আছে জানাও',
          ].map((preset) => (
            <button
              key={preset}
              type="button"
              disabled={nlRunning}
              onClick={() => {
                setNlCommand(preset);
                void handleRunNaturalCommand(preset);
              }}
              className="px-2.5 py-1 text-[11px] rounded-md bg-slate-100 text-slate-700 hover:bg-emerald-50 hover:text-emerald-800 border border-slate-200/80 cursor-pointer disabled:opacity-50"
            >
              {preset}
            </button>
          ))}
        </div>

        {nlError && (
          <div className="text-xs text-red-700 bg-red-50 border border-red-200 rounded-lg px-3 py-2">
            {nlError}
          </div>
        )}

        {nlRun && (
          <div className="bg-slate-50 border border-slate-200 rounded-lg p-3.5 space-y-2">
            <div className="flex items-center justify-between gap-2 text-[11px] text-slate-600">
              <span className="font-semibold text-slate-900">
                {nlRun.status === 'completed' ? 'Command Executed' : nlRun.status}
              </span>
              <span>
                {nlRun.steps.length} tool step(s) · {nlRun.providerUsed}
              </span>
            </div>
            <div className="text-xs text-slate-800 whitespace-pre-wrap leading-relaxed">
              {nlRun.finalReport || nlRun.error || 'Done.'}
            </div>
            {nlRun.steps.length > 0 && (
              <div className="pt-1 border-t border-slate-200 space-y-1">
                {nlRun.steps.map((s) => (
                  <div key={`${s.stepNumber}-${s.toolName}`} className="text-[11px] text-slate-500">
                    <span className="font-mono text-emerald-700">{s.toolName}</span>: {s.resultSummary}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left: Bot & Dashboard Operational Settings */}
        <section className="lg:col-span-6 bg-white border border-slate-200 rounded-xl p-6 space-y-5">
          <div className="flex items-center justify-between border-b border-slate-200 pb-4">
            <div>
              <h2 className="text-base font-semibold text-slate-900">Dashboard &amp; Bot Settings</h2>
              <p className="text-xs text-slate-500 mt-0.5">
                Adjust owner profile, reply safety caps, and automation switches live.
              </p>
            </div>
            <button
              type="button"
              onClick={onLockNow}
              className="px-3 py-1.5 text-xs font-medium bg-slate-900 text-white rounded-lg hover:bg-slate-800 flex items-center gap-1.5 cursor-pointer"
            >
              <Lock className="w-3.5 h-3.5" />
              Lock
            </button>
          </div>

          <form onSubmit={handleSaveRuntimeSettings} className="space-y-4">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Owner Name</label>
                <input
                  type="text"
                  value={ownerName}
                  onChange={(e) => setOwnerName(e.target.value)}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Location</label>
                <input
                  type="text"
                  value={ownerLocation}
                  onChange={(e) => setOwnerLocation(e.target.value)}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Profession / Role</label>
              <input
                type="text"
                value={ownerProfession}
                onChange={(e) => setOwnerProfession(e.target.value)}
                className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
              />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Daily Reply Cap</label>
                <input
                  type="number"
                  min={10}
                  max={1000}
                  value={dailyLimit}
                  onChange={(e) => setDailyLimit(Number(e.target.value))}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">
                  DM Cooldown (sec){config.dmCooldownAuto !== false ? ' · Auto 1s–120s Active' : ''}
                </label>
                <input
                  type="number"
                  min={0}
                  max={300}
                  value={cooldownSec}
                  onChange={(e) => setCooldownSec(Number(e.target.value))}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Takeover Pause (min)</label>
                <input
                  type="number"
                  min={1}
                  max={240}
                  value={takeoverMin}
                  onChange={(e) => setTakeoverMin(Number(e.target.value))}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Bubble Spread (sec · 0-120)</label>
                <input
                  type="number"
                  min={0}
                  max={120}
                  value={microBurstSpreadSec}
                  onChange={(e) => setMicroBurstSpreadSec(Number(e.target.value))}
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 bg-slate-50"
                />
              </div>
            </div>

            <button
              type="submit"
              disabled={saving}
              className="px-4 py-2 rounded-lg bg-emerald-600 text-white text-xs font-semibold hover:bg-emerald-700 disabled:opacity-50 flex items-center gap-1.5 cursor-pointer"
            >
              <Save className="w-3.5 h-3.5" />
              {saving ? 'Saving...' : 'Save Runtime Settings'}
            </button>
          </form>

          {/* Quick Automation & Separate Bot/AI Switches */}
          <div className="pt-4 border-t border-slate-200 space-y-2.5 text-xs">
            {[
              {
                key: 'botGuardEnabled' as const,
                label: 'Bot Guard Machine (Anti-Link / Sticker / BadWord)',
                value: config.botGuardEnabled !== false,
              },
              {
                key: 'botModerationReplyEnabled' as const,
                label: 'Group Guard Public Warning Replies (OFF = Silent Delete)',
                value: config.botModerationReplyEnabled !== false,
              },
              {
                key: 'autoreply' as const,
                label: 'Private Inbox Auto-Reply (DM)',
                value: config.autoreply,
              },
              {
                key: 'botStaticFallbackEnabled' as const,
                label: 'Static / Offline Bot Fallback Replies',
                value: config.botStaticFallbackEnabled !== false,
              },
              {
                key: 'callAutoReplyEnabled' as const,
                label: 'Incoming Call Busy Auto-Reply',
                value: config.callAutoReplyEnabled !== false,
              },
              {
                key: 'aiAssistantEnabled' as const,
                label: 'Multi-AI Smart Replies Brain',
                value: config.aiAssistantEnabled,
              },
              {
                key: 'selfChatCopilotEnabled' as const,
                label: 'WhatsApp Self-Chat Command Copilot',
                value: config.selfChatCopilotEnabled,
              },
              {
                key: 'dmCooldownAuto' as const,
                label: 'DM Smart Auto Cooldown (1s–120s by Conversation Depth)',
                value: config.dmCooldownAuto !== false,
              },
              {
                key: 'groupCooldownAuto' as const,
                label: 'Group Smart Auto Cooldown (1s–120s by Flow & Debate)',
                value: config.groupCooldownAuto !== false,
              },
              {
                key: 'humanTypingEnabled' as const,
                label: 'Human-Like Typing & Anti-Ban Presence',
                value: config.humanTypingEnabled,
              },
              {
                key: 'microBurstReplyEnabled' as const,
                label: 'Human Micro-Burst Split Bubbles (ছোট ভাঙা বাক্যে চ্যাট)',
                value: config.microBurstReplyEnabled !== false,
              },
              {
                key: 'microBurstRandomizeDelays' as const,
                label: 'Randomized Human Bubble Delays (অসম র‍্যান্ডম ডিলে: ২s, ৫s, ১০s, ১৫s)',
                value: config.microBurstRandomizeDelays !== false,
              },
              {
                key: 'storyAutoReadEnabled' as const,
                label: 'Status / Story Auto-Read',
                value: config.storyAutoReadEnabled,
              },
            ].map((item) => (
              <div key={item.key} className="flex items-center justify-between gap-3">
                <span className="font-medium text-slate-800">{item.label}</span>
                <button
                  type="button"
                  onClick={() => void handleToggle({ [item.key]: !item.value }, item.label)}
                  className={`px-3 py-1.5 rounded-lg font-medium border cursor-pointer shrink-0 ${
                    item.value
                      ? 'bg-emerald-600 text-white border-emerald-600'
                      : 'bg-white text-slate-700 border-slate-200 hover:bg-slate-50'
                  }`}
                >
                  {item.value ? 'ON' : 'OFF'}
                </button>
              </div>
            ))}
          </div>

          {saveErr && (
            <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-xs text-red-700">{saveErr}</div>
          )}
          {saveMsg && (
            <div className="p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-xs text-emerald-800 flex items-center gap-1.5">
              <Check className="w-3.5 h-3.5" />
              {saveMsg}
            </div>
          )}

          {/* Quick 2FA PIN */}
          <form onSubmit={handleSavePin} className="pt-4 border-t border-slate-200 space-y-2.5">
            <label className="block text-xs font-medium text-slate-700 flex items-center gap-1.5">
              <KeyRound className="w-3.5 h-3.5 text-emerald-600" />
              Update Dashboard Access PIN (4–8 digits)
            </label>
            <div className="flex gap-2">
              <input
                type="password"
                inputMode="numeric"
                value={newPin}
                onChange={(e) => setNewPin(e.target.value)}
                placeholder="e.g. 482910"
                className="flex-1 px-3 py-2 text-xs font-mono rounded-lg border border-slate-200 bg-slate-50"
              />
              <button
                type="submit"
                disabled={!newPin.trim()}
                className="px-3.5 py-2 rounded-lg bg-slate-900 text-white text-xs font-medium hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
              >
                Save PIN
              </button>
            </div>
            {pinErr && <div className="text-xs text-red-600">{pinErr}</div>}
            {pinMsg && <div className="text-xs text-emerald-700">{pinMsg}</div>}
          </form>
        </section>

        {/* Right: Termux Interactive Env Wizard & Readiness Status */}
        <section className="lg:col-span-6 space-y-6">
          {/* Environment Variables Readiness Card */}
          <div className="bg-white border border-slate-200 rounded-xl p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-4">
              <div>
                <h2 className="text-base font-semibold text-slate-900">Environment Variables &amp; Live AI Test</h2>
                <p className="text-xs text-slate-500 mt-0.5">
                  Secret keys stay safely inside Render / <span className="font-mono">.env</span> (never exposed to browser).
                </p>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => void handleRunProviderHealthCheck()}
                  disabled={testingAi}
                  className="px-3 py-1.5 text-xs font-semibold bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-60 flex items-center gap-1.5 cursor-pointer"
                >
                  <Activity className={`w-3.5 h-3.5 ${testingAi ? 'animate-pulse' : ''}`} />
                  {testingAi ? 'Testing...' : 'Test Groq & HF Live'}
                </button>
                <button
                  type="button"
                  onClick={loadEnvStatus}
                  disabled={loadingEnv}
                  className="p-2 border border-slate-200 rounded-lg text-slate-600 hover:bg-slate-50 cursor-pointer"
                  title="Refresh Environment Status"
                >
                  <RefreshCw className={`w-4 h-4 ${loadingEnv ? 'animate-spin' : ''}`} />
                </button>
              </div>
            </div>

            {aiTestError && (
              <div className="p-3 rounded-lg bg-red-50 border border-red-200 text-xs text-red-700">
                {aiTestError}
              </div>
            )}

            {aiTestResult && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-xs">
                {[
                  aiTestResult.gemini,
                  aiTestResult.groq,
                  aiTestResult.openRouter,
                  aiTestResult.huggingFace,
                ].map((p) => (
                  <div
                    key={p.providerId}
                    className={`p-2.5 rounded-lg border ${
                      p.ok ? 'bg-emerald-50 border-emerald-200' : 'bg-slate-50 border-slate-200'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2 font-semibold text-slate-900">
                      <span>{p.displayName}</span>
                      {p.ok ? (
                        <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600 shrink-0" />
                      ) : (
                        <XCircle className="w-3.5 h-3.5 text-red-500 shrink-0" />
                      )}
                    </div>
                    <div className="mt-1 font-mono text-[11px] text-slate-600 break-words whitespace-normal leading-snug">
                      {p.ok ? `OK · ${p.latencyMs}ms · ${p.testedModel}` : p.error || 'Not configured'}
                    </div>
                  </div>
                ))}
              </div>
            )}

            <div className="divide-y divide-slate-100 text-xs">
              {(envStatus?.envItems || []).map((item) => (
                <div key={item.key} className="py-2.5 flex items-center justify-between gap-3">
                  <div>
                    <div className="font-mono font-semibold text-slate-900">{item.key}</div>
                    <div className="text-[11px] text-slate-500">
                      {item.category} · {item.detail}
                    </div>
                  </div>
                  <span
                    className={`inline-flex items-center gap-1 px-2 py-0.5 rounded font-medium ${
                      item.configured
                        ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                        : 'bg-amber-50 text-amber-700 border border-amber-200'
                    }`}
                  >
                    {item.configured ? (
                      <>
                        <CheckCircle2 className="w-3 h-3" /> Configured
                      </>
                    ) : (
                      <>
                        <AlertTriangle className="w-3 h-3" /> Not Set
                      </>
                    )}
                  </span>
                </div>
              ))}
            </div>
          </div>

          {/* Telegram 24/7 Bot & Vercel Webhook Activation Card */}
          <div className="bg-white border border-slate-200 rounded-xl p-6 space-y-4">
            <div className="flex items-center justify-between gap-3">
              <div className="flex items-center gap-2">
                <Send className="w-4 h-4 text-emerald-600" />
                <h2 className="text-base font-semibold text-slate-900">
                  Telegram 24/7 Bot &amp; Mini App (Render / Cloud)
                </h2>
              </div>
              <span
                className={`text-xs font-semibold px-2 py-0.5 rounded border ${
                  tgStatus?.configured
                    ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                    : 'bg-amber-50 text-amber-700 border-amber-200'
                }`}
              >
                {tgStatus?.configured
                  ? tgStatus.botUsername
                    ? `@${tgStatus.botUsername}`
                    : 'Token Active'
                  : 'Token Not Set'}
              </span>
            </div>

            <p className="text-xs text-slate-600 leading-relaxed">
              Render / Cloud Environment Variables-এ <span className="font-mono">TELEGRAM_BOT_TOKEN</span> সেট করার পর নিচের বাটনে চাপলেই
              টেলিগ্রাম Webhook, কমান্ড মেনু (/agent, /imagine, /search) ও লাইভ Mini App চালু হয়ে যাবে।
            </p>

            <div className="rounded-lg bg-slate-50 border border-slate-200 p-3 text-xs text-slate-700 space-y-1">
              <div>
                Webhook URL:{' '}
                <span className="font-mono text-slate-900 break-all">
                  {tgStatus?.webhookUrl || `${window.location.origin}/api/telegram/webhook`}
                </span>
              </div>
              <div>
                Tracked Chats: <span className="font-semibold">{tgStatus?.trackedChatsCount ?? 0}</span> ·
                Image Gen: <span className="font-semibold text-emerald-700">Ready</span>
              </div>
              {tgStatus?.lastWebhookError && (
                <div className="text-amber-700">Last Notice: {tgStatus.lastWebhookError}</div>
              )}
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-xs">
              <label className="flex items-center justify-between gap-2 p-2.5 rounded-lg border border-slate-200 bg-slate-50 cursor-pointer">
                <div>
                  <div className="font-medium text-slate-800">Instant Inline Reply (&lt;10s)</div>
                  <div className="text-[11px] text-slate-500">Skip background queue for chat</div>
                </div>
                <input
                  type="checkbox"
                  checked={config.telegramInlineInstantMode !== false}
                  onChange={(e) => void onUpdateConfig({ telegramInlineInstantMode: e.target.checked })}
                  className="h-4 w-4 accent-emerald-600"
                />
              </label>

              <label className="flex items-center justify-between gap-2 p-2.5 rounded-lg border border-slate-200 bg-slate-50 cursor-pointer">
                <div>
                  <div className="font-medium text-slate-800">Fast Reply Mode (1–5s)</div>
                  <div className="text-[11px] text-slate-500">Low thinking latency</div>
                </div>
                <input
                  type="checkbox"
                  checked={config.fastReplyMode !== false}
                  onChange={(e) => void onUpdateConfig({ fastReplyMode: e.target.checked })}
                  className="h-4 w-4 accent-emerald-600"
                />
              </label>
            </div>

            <button
              type="button"
              onClick={() => void handleSetupTelegramWebhook()}
              disabled={tgBusy || !tgStatus?.configured}
              className="w-full sm:w-auto px-4 py-2 rounded-lg bg-emerald-600 text-white text-xs font-semibold hover:bg-emerald-700 disabled:opacity-50 flex items-center justify-center gap-2 cursor-pointer"
            >
              <Send className="w-3.5 h-3.5" />
              {tgBusy ? 'Activating Webhook...' : 'Activate Telegram Webhook & Mini App'}
            </button>

            {tgErr && <div className="text-xs text-red-600">{tgErr}</div>}
            {tgMsg && <div className="text-xs text-emerald-700">{tgMsg}</div>}
          </div>

          {/* Termux One-by-One Env Setup Wizard Guide */}
          <div className="bg-white border border-slate-200 rounded-xl p-6 space-y-4">
            <div className="flex items-center gap-2">
              <Terminal className="w-4 h-4 text-emerald-600" />
              <h2 className="text-base font-semibold text-slate-900">
                Termux Env Wizard (একটা একটা করে কী সেট করুন)
              </h2>
            </div>
            <p className="text-xs text-slate-600 leading-relaxed">
              মোবাইল ফোনে <span className="font-mono">nano</span> এডিট করার ঝামেলা ছাড়াই Termux-এর ভেতর একটি একটি করে সব
              Environment Variable সেট করতে নিচের কমান্ডটি চালান:
            </p>

            {[
              {
                id: 'wizard',
                title: '১. Termux-এ স্টেপ-বাই-স্টেপ সব কী সেট ও সার্ভার চালু:',
                cmd: termuxWizardCmd,
              },
              {
                id: 'single',
                title: '২. শুধু যেকোনো ১টি নির্দিষ্ট ভেরিয়েবল পরিবর্তন করতে:',
                cmd: termuxSingleVarCmd,
              },
              {
                id: 'start',
                title: '৩. পরবর্তীতে শুধু সার্ভার স্টার্ট করতে (Dashboard -> http://localhost:3000):',
                cmd: termuxBootCmd,
              },
            ].map((block) => (
              <div key={block.id} className="space-y-1.5">
                <div className="text-xs font-medium text-slate-800">{block.title}</div>
                <div className="flex items-center justify-between gap-2 rounded-lg bg-slate-900 text-slate-100 px-3 py-2 font-mono text-xs">
                  <span className="truncate">{block.cmd}</span>
                  <button
                    type="button"
                    onClick={() => handleCopy(block.id, block.cmd)}
                    className="px-2 py-1 rounded bg-slate-800 hover:bg-slate-700 text-[11px] flex items-center gap-1 shrink-0 cursor-pointer"
                  >
                    {copiedCmd === block.id ? <Check className="w-3 h-3 text-emerald-400" /> : <Copy className="w-3 h-3" />}
                    {copiedCmd === block.id ? 'Copied' : 'Copy'}
                  </button>
                </div>
              </div>
            ))}
          </div>
        </section>
      </div>
    </div>
  );
};
