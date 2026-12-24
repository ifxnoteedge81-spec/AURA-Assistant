import { useEffect, useState } from 'react';
import {
  Activity,
  Brain,
  Check,
  CheckCircle2,
  Copy,
  Database,
  KeyRound,
  LogOut,
  Mic,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Smartphone,
  Sparkles,
  Trash2,
  XCircle,
} from 'lucide-react';
import { authFetch } from '../lib/api';
import type { AiProvidersTestResponse, BotConfig, BotStatusResponse } from '../types';

interface PairingOverviewProps {
  botState: BotStatusResponse;
  onRefresh: () => Promise<void>;
  onPair: (phoneNumber: string) => Promise<void>;
  onDisconnect: () => Promise<void>;
  onResetSession: () => Promise<void>;
  onToggleAutoreply: (enabled: boolean) => Promise<void>;
  onUpdateConfig: (patch: Partial<BotConfig>) => Promise<void>;
  onNavigate: (section: 'simulator' | 'rules' | 'source') => void;
}

export function PairingOverview({
  botState,
  onRefresh,
  onPair,
  onDisconnect,
  onResetSession,
  onToggleAutoreply,
  onUpdateConfig,
  onNavigate,
}: PairingOverviewProps) {
  const [phoneInput, setPhoneInput] = useState(botState.pairingPhone || '');
  const [isPairing, setIsPairing] = useState(false);
  const [pairError, setPairError] = useState<string | null>(null);
  const [copiedCode, setCopiedCode] = useState(false);
  const [testingProviders, setTestingProviders] = useState(false);
  const [providerTestResult, setProviderTestResult] = useState<AiProvidersTestResponse | null>(null);
  const [providerTestError, setProviderTestError] = useState<string | null>(null);
  const [busySwitch, setBusySwitch] = useState<string | null>(null);

  useEffect(() => {
    if (!phoneInput && botState.pairingPhone) {
      setPhoneInput(botState.pairingPhone);
    }
  }, [botState.pairingPhone, phoneInput]);

  const activeGroupCount = Object.values(botState.config.antilinkGroups).filter(Boolean).length;
  const activeProvidersCount = [
    botState.geminiConfigured,
    Boolean(botState.groqConfigured),
    Boolean(botState.openRouterConfigured),
    Boolean(botState.huggingFaceConfigured),
  ].filter(Boolean).length;

  async function handlePairSubmit(e: React.FormEvent) {
    e.preventDefault();
    setPairError(null);
    setIsPairing(true);
    try {
      await onPair(phoneInput);
    } catch (err) {
      setPairError((err as Error).message);
    } finally {
      setIsPairing(false);
    }
  }

  async function handleCopyPairingCode() {
    if (!botState.pairingCode) return;
    await navigator.clipboard.writeText(botState.pairingCode.replace(/-/g, ''));
    setCopiedCode(true);
    setTimeout(() => setCopiedCode(false), 1800);
  }

  async function handleTestProvidersLive() {
    setTestingProviders(true);
    setProviderTestError(null);
    try {
      const res = await authFetch('/api/ai/test-providers', { method: 'POST' });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || 'Provider live test failed.');
      }
      setProviderTestResult(data as AiProvidersTestResponse);
      await onRefresh();
    } catch (err) {
      setProviderTestError((err as Error).message || 'Could not test AI providers.');
    } finally {
      setTestingProviders(false);
    }
  }

  async function handleQuickToggle(key: string, patch: Partial<BotConfig>) {
    setBusySwitch(key);
    setPairError(null);
    try {
      await onUpdateConfig(patch);
    } catch (err) {
      setPairError((err as Error).message || 'Could not update setting.');
    } finally {
      setBusySwitch(null);
    }
  }

  const statusMeta = {
    disconnected: { label: 'Disconnected', tone: 'text-slate-700' },
    connecting: { label: 'Connecting to WhatsApp', tone: 'text-amber-700' },
    awaiting_pairing: { label: 'Awaiting 8-Digit Pairing', tone: 'text-amber-700' },
    connected: { label: 'Connected & Online', tone: 'text-emerald-700' },
  }[botState.status];

  const botGuardOn = botState.config.botGuardEnabled !== false;
  const silentModOn = botState.config.botModerationReplyEnabled === false;
  const staticReplyOn = botState.config.botStaticFallbackEnabled !== false;
  const aiBrainOn = botState.config.aiAssistantEnabled;
  const callReplyOn = botState.config.callAutoReplyEnabled !== false;

  return (
    <div className="space-y-8">
      {/* Top Metric Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 border border-slate-200 bg-white rounded-xl divide-y sm:divide-y-0 sm:divide-x divide-slate-200">
        <div className="p-5">
          <div className="text-xs font-medium text-slate-500">Socket State</div>
          <div className={`mt-1.5 text-lg font-semibold ${statusMeta.tone}`}>
            {statusMeta.label}
          </div>
          <div className="mt-1 text-xs text-slate-500 font-mono tabular-nums truncate">
            {botState.connectedUser || (botState.sessionExists ? 'Saved MultiFileAuthState' : 'No saved session')}
          </div>
        </div>

        <div className="p-5">
          <div className="text-xs font-medium text-slate-500">4-Provider Multi-AI Pool</div>
          <div className="mt-1.5 text-lg font-semibold text-slate-900">
            {activeProvidersCount > 0 ? `${activeProvidersCount}/4 Providers Active` : 'API Key Missing'}
          </div>
          <div className="mt-1 text-xs text-slate-500 font-mono truncate">
            {[
              botState.geminiConfigured ? 'Gemini' : null,
              botState.groqConfigured ? 'Groq' : null,
              botState.openRouterConfigured ? 'OpenRouter' : null,
              botState.huggingFaceConfigured ? 'HuggingFace' : null,
            ]
              .filter(Boolean)
              .join(' · ') || 'Configure Render Secrets'}
          </div>
        </div>

        <div className="p-5">
          <div className="text-xs font-medium text-slate-500">Bot Guard Machine</div>
          <div className="mt-1.5 flex items-center justify-between gap-2">
            <span className={`text-lg font-semibold tabular-nums ${botGuardOn ? 'text-emerald-700' : 'text-slate-600'}`}>
              {botGuardOn ? `${activeGroupCount} Groups` : 'Guard OFF'}
            </span>
            <button
              type="button"
              disabled={busySwitch === 'botGuard'}
              onClick={() => void handleQuickToggle('botGuard', { botGuardEnabled: !botGuardOn })}
              className={`px-2.5 py-1 text-xs font-medium rounded-lg border transition-colors cursor-pointer ${
                botGuardOn
                  ? 'bg-emerald-600 text-white border-emerald-600 hover:bg-emerald-700'
                  : 'bg-white text-slate-700 border-slate-200 hover:bg-slate-50'
              }`}
            >
              {botGuardOn ? 'Guard ON' : 'Guard OFF'}
            </button>
          </div>
          <div className="mt-1 text-xs text-slate-500 font-mono">
            {silentModOn ? 'Silent Delete (No Chat Warning)' : 'Anti-Link / Sticker / BadWord'}
          </div>
        </div>

        <div className="p-5">
          <div className="text-xs font-medium text-slate-500">Private Auto-Reply</div>
          <div className="mt-1.5 flex items-center justify-between gap-3">
            <span className={`text-lg font-semibold ${botState.config.autoreply ? 'text-emerald-700' : 'text-slate-700'}`}>
              {botState.config.autoreply ? 'Active (ON)' : 'Standby (OFF)'}
            </span>
            <button
              type="button"
              onClick={async () => {
                setPairError(null);
                try {
                  await onToggleAutoreply(!botState.config.autoreply);
                } catch (err) {
                  setPairError((err as Error).message || 'Could not update auto-reply setting.');
                }
              }}
              className={`px-3 py-1.5 text-xs font-medium rounded-lg border transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                botState.config.autoreply
                  ? 'bg-emerald-600 text-white border-emerald-600 hover:bg-emerald-700'
                  : 'bg-white text-slate-700 border-slate-200 hover:bg-slate-50'
              }`}
            >
              {botState.config.autoreply ? 'Turn Off' : 'Turn On'}
            </button>
          </div>
          <div className="mt-1 text-xs text-slate-500 font-mono">
            {aiBrainOn ? 'AI Brain ON' : 'AI OFF'} ·{' '}
            {botState.config.dmCooldownAuto !== false
              ? 'Cooldown: Auto (1s-120s)'
              : `Cooldown: ${Math.round((botState.config.cooldownMs || 0) / 1000)}s`}{' '}
            · {staticReplyOn ? 'Bot Reply ON' : 'Bot Reply OFF'}
          </div>
        </div>
      </div>

      {/* Independent Bot Machine vs Auto-Reply Quick Control Bar */}
      <section className="bg-white border border-slate-200 rounded-xl p-5">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200">
          <div>
            <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
              <ShieldCheck className="w-4 h-4 text-emerald-600" />
              Separate Machine Controls: Bot Guard vs Auto-Reply vs AI Brain
            </h2>
            <p className="text-xs text-slate-600 mt-0.5">
              অ্যান্টি-লিঙ্ক, অ্যান্টি-স্টিকার ও গ্রুপ গার্ড চালু রেখেই চাইলে সব বট রিপ্লাই আলাদা করে বন্ধ রাখতে পারবেন—কোনো ফিচার মুছে যাবে না।
            </p>
          </div>
          <button
            type="button"
            onClick={() => onNavigate('rules')}
            className="text-xs font-medium text-emerald-700 hover:text-emerald-800 cursor-pointer"
          >
            Open Full Rules &rarr;
          </button>
        </div>

        <div className="mt-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3 text-xs">
          <div className="p-3 rounded-lg border border-slate-200 bg-slate-50 flex flex-col justify-between gap-2.5">
            <div>
              <div className="font-semibold text-slate-900">1. Bot Guard Machine</div>
              <div className="text-[11px] text-slate-500 mt-0.5">Anti-Link, Sticker &amp; BadWord delete</div>
            </div>
            <button
              type="button"
              disabled={busySwitch === 'g'}
              onClick={() => void handleQuickToggle('g', { botGuardEnabled: !botGuardOn })}
              className={`w-full py-1.5 rounded-md font-semibold border cursor-pointer ${
                botGuardOn ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-white text-slate-700 border-slate-300'
              }`}
            >
              {botGuardOn ? 'ON' : 'OFF'}
            </button>
          </div>

          <div className="p-3 rounded-lg border border-slate-200 bg-slate-50 flex flex-col justify-between gap-2.5">
            <div>
              <div className="font-semibold text-slate-900">2. Guard Chat Warning</div>
              <div className="text-[11px] text-slate-500 mt-0.5">
                {silentModOn ? 'Silent Delete (No Reply)' : 'Posts warning after delete'}
              </div>
            </div>
            <button
              type="button"
              disabled={busySwitch === 'mr'}
              onClick={() => void handleQuickToggle('mr', { botModerationReplyEnabled: silentModOn })}
              className={`w-full py-1.5 rounded-md font-semibold border cursor-pointer ${
                !silentModOn ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-amber-600 text-white border-amber-600'
              }`}
            >
              {!silentModOn ? 'Warning ON' : 'Silent Delete'}
            </button>
          </div>

          <div className="p-3 rounded-lg border border-slate-200 bg-slate-50 flex flex-col justify-between gap-2.5">
            <div>
              <div className="font-semibold text-slate-900">3. Static/Offline Bot Reply</div>
              <div className="text-[11px] text-slate-500 mt-0.5">Template reply when AI is OFF/down</div>
            </div>
            <button
              type="button"
              disabled={busySwitch === 'sr'}
              onClick={() => void handleQuickToggle('sr', { botStaticFallbackEnabled: !staticReplyOn })}
              className={`w-full py-1.5 rounded-md font-semibold border cursor-pointer ${
                staticReplyOn ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-white text-slate-700 border-slate-300'
              }`}
            >
              {staticReplyOn ? 'ON' : 'OFF (Silent)'}
            </button>
          </div>

          <div className="p-3 rounded-lg border border-slate-200 bg-slate-50 flex flex-col justify-between gap-2.5">
            <div>
              <div className="font-semibold text-slate-900">4. AI Smart Brain</div>
              <div className="text-[11px] text-slate-500 mt-0.5">Gemini / Groq / OpenRouter / HF</div>
            </div>
            <button
              type="button"
              disabled={busySwitch === 'ai'}
              onClick={() => void handleQuickToggle('ai', { aiAssistantEnabled: !aiBrainOn })}
              className={`w-full py-1.5 rounded-md font-semibold border cursor-pointer ${
                aiBrainOn ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-white text-slate-700 border-slate-300'
              }`}
            >
              {aiBrainOn ? 'ON' : 'OFF'}
            </button>
          </div>

          <div className="p-3 rounded-lg border border-slate-200 bg-slate-50 flex flex-col justify-between gap-2.5">
            <div>
              <div className="font-semibold text-slate-900">5. Call Auto-Reply</div>
              <div className="text-[11px] text-slate-500 mt-0.5">Busy SMS on incoming WA call</div>
            </div>
            <button
              type="button"
              disabled={busySwitch === 'cr'}
              onClick={() => void handleQuickToggle('cr', { callAutoReplyEnabled: !callReplyOn })}
              className={`w-full py-1.5 rounded-md font-semibold border cursor-pointer ${
                callReplyOn ? 'bg-emerald-600 text-white border-emerald-600' : 'bg-white text-slate-700 border-slate-300'
              }`}
            >
              {callReplyOn ? 'ON' : 'OFF'}
            </button>
          </div>
        </div>
      </section>

      {/* Main Split: Pairing Code Workbench + Capabilities Overview */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-stretch">
        <section className="lg:col-span-7 bg-white border border-slate-200 rounded-xl p-6 flex flex-col justify-between">
          <div>
            <div className="flex items-start justify-between gap-4">
              <div>
                <h2 className="text-lg font-semibold text-slate-900">
                  WhatsApp 8-Digit Pairing Code Login
                </h2>
                <p className="mt-1 text-sm text-slate-600">
                  Connect your WhatsApp account using Baileys <span className="font-mono text-xs text-slate-800">MultiFileAuthState</span> and phone-number pairing without QR scanning.
                </p>
              </div>
              <button
                type="button"
                onClick={onRefresh}
                className="p-2 text-slate-500 hover:text-slate-900 border border-slate-200 rounded-lg hover:bg-slate-50 transition-colors cursor-pointer shrink-0"
                title="Refresh status"
              >
                <RefreshCw className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handlePairSubmit} className="mt-6 space-y-4">
              <div>
                <label htmlFor="pairing-phone" className="block text-sm font-medium text-slate-700">
                  WhatsApp Phone Number (Country code + number, digits only)
                </label>
                <div className="mt-2 flex flex-col sm:flex-row gap-3">
                  <div className="relative flex-1">
                    <Smartphone className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
                    <input
                      id="pairing-phone"
                      type="text"
                      value={phoneInput}
                      onChange={(e) => setPhoneInput(e.target.value)}
                      placeholder="e.g. 8801712345678"
                      className="w-full pl-10 pr-4 py-2.5 text-sm font-mono bg-white border border-slate-200 rounded-lg text-slate-900 placeholder:text-slate-400 focus:outline-none focus:ring-2 focus:ring-emerald-600/20 focus:border-emerald-600"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={isPairing || botState.status === 'connected'}
                    className="px-4 py-2.5 text-sm font-medium bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-50 disabled:cursor-not-allowed transition-colors whitespace-nowrap shrink-0 flex items-center justify-center gap-2 cursor-pointer"
                  >
                    <KeyRound className="w-4 h-4" />
                    {isPairing ? 'Requesting Code...' : 'Generate Pairing Code'}
                  </button>
                </div>
              </div>
            </form>

            {(pairError || botState.lastError) && (
              <div className="mt-4 p-3.5 rounded-lg border border-red-200 bg-red-50 text-sm text-red-700">
                {pairError || botState.lastError}
              </div>
            )}

            {botState.pairingCode && (
              <div className="mt-6 p-5 rounded-xl border border-emerald-200 bg-emerald-50/60">
                <div className="flex flex-wrap items-center justify-between gap-4">
                  <div>
                    <div className="text-xs font-medium text-emerald-800">
                      8-Digit Linking Code
                    </div>
                    <div className="mt-1 text-3xl font-mono font-semibold tracking-widest text-slate-900 tabular-nums">
                      {botState.pairingCode}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={handleCopyPairingCode}
                    className="px-3.5 py-2 text-xs font-medium bg-white text-slate-800 border border-slate-200 rounded-lg hover:bg-slate-50 flex items-center gap-1.5 cursor-pointer whitespace-nowrap shrink-0"
                  >
                    {copiedCode ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
                    {copiedCode ? 'Copied' : 'Copy Code'}
                  </button>
                </div>
                <ol className="mt-4 text-xs text-slate-700 space-y-1 list-decimal list-inside">
                  <li>Open WhatsApp on your phone and tap <strong>Linked Devices</strong>.</li>
                  <li>Tap <strong>Link a Device</strong> and choose <strong>Link with phone number instead</strong>.</li>
                  <li>Enter the 8-digit code shown above before it expires.</li>
                </ol>
              </div>
            )}
          </div>

          <div className="mt-6 pt-5 border-t border-slate-200 flex flex-wrap items-center justify-between gap-3">
            <div className="text-xs text-slate-500">
              Session folder: <span className="font-mono text-slate-700">./auth_info_baileys</span>
            </div>
            <div className="flex items-center gap-2">
              {botState.status !== 'disconnected' && (
                <button
                  type="button"
                  onClick={onDisconnect}
                  className="px-3 py-1.5 text-xs font-medium text-slate-700 bg-white border border-slate-200 rounded-lg hover:bg-slate-50 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
                >
                  <LogOut className="w-3.5 h-3.5" />
                  Disconnect
                </button>
              )}
              <button
                type="button"
                onClick={onResetSession}
                className="px-3 py-1.5 text-xs font-medium text-red-700 bg-white border border-slate-200 rounded-lg hover:bg-red-50 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <Trash2 className="w-3.5 h-3.5" />
                Reset Session
              </button>
            </div>
          </div>
        </section>

        {/* Feature Summary & Latest Runtime Upgrades */}
        <section className="lg:col-span-5 bg-white border border-slate-200 rounded-xl p-6 flex flex-col justify-between">
          <div>
            <h2 className="text-lg font-semibold text-slate-900">
              Upgraded Runtime Stack
            </h2>
            <p className="mt-1 text-sm text-slate-600">
              Live modules active across Baileys, Cognitive Memory, Voice Whisper &amp; Storage.
            </p>

            <div className="mt-4 divide-y divide-slate-200 text-xs">
              <div className="py-3 flex items-start justify-between gap-3">
                <div className="flex items-start gap-2.5">
                  <Mic className="w-4 h-4 text-emerald-600 shrink-0 mt-0.5" />
                  <div>
                    <div className="font-medium text-slate-900">Groq Whisper Voice Notes</div>
                    <div className="text-slate-500">
                      {botState.antiBanGuards?.whisperVoice.available
                        ? `Active (${botState.antiBanGuards.whisperVoice.model}) · ${botState.antiBanGuards.whisperVoice.transcriptionsCount} transcribed`
                        : 'Add GROQ_API_KEY in Render Secrets'}
                    </div>
                  </div>
                </div>
                <span className={`font-mono font-semibold ${botState.antiBanGuards?.whisperVoice.available ? 'text-emerald-700' : 'text-amber-700'}`}>
                  {botState.antiBanGuards?.whisperVoice.available ? 'READY' : 'OFF'}
                </span>
              </div>

              <div className="py-3 flex items-start justify-between gap-3">
                <div className="flex items-start gap-2.5">
                  <Brain className="w-4 h-4 text-emerald-600 shrink-0 mt-0.5" />
                  <div>
                    <div className="font-medium text-slate-900">4-Layer Cognitive &amp; Style Brain</div>
                    <div className="text-slate-500">
                      {botState.cognitiveMemory
                        ? `${botState.cognitiveMemory.activeFacts} facts · ${botState.cognitiveMemory.openEpisodes} open episodes`
                        : 'Episodic + Bi-Temporal Facts'}{' '}
                      {botState.adaptiveLearning ? `· ${botState.adaptiveLearning.avgConfidence}% conf` : ''}
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate('simulator')}
                  className="font-medium text-emerald-700 hover:text-emerald-800 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  Simulate
                </button>
              </div>

              <div className="py-3 flex items-start justify-between gap-3">
                <div className="flex items-start gap-2.5">
                  <ShieldAlert className="w-4 h-4 text-emerald-600 shrink-0 mt-0.5" />
                  <div>
                    <div className="font-medium text-slate-900">Anti-Ban Pacing &amp; Rate Guards</div>
                    <div className="text-slate-500">
                      {botState.antiBanGuards
                        ? `${botState.antiBanGuards.rateLimiter.globalCount60s}/${botState.antiBanGuards.rateLimiter.globalMax60s} min · ${botState.antiBanGuards.similarityGuard.variationsApplied} deduped`
                        : 'Gaussian Jitter + Similarity Guard'}
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate('rules')}
                  className="font-medium text-emerald-700 hover:text-emerald-800 whitespace-nowrap shrink-0 cursor-pointer"
                >
                  Rules
                </button>
              </div>

              <div className="py-3 flex items-start justify-between gap-3">
                <div className="flex items-start gap-2.5">
                  <Database className="w-4 h-4 text-emerald-600 shrink-0 mt-0.5" />
                  <div>
                    <div className="font-medium text-slate-900">PostgreSQL + Firestore Sync</div>
                    <div className="text-slate-500">
                      PG: {botState.postgres?.connected ? 'Connected' : botState.postgres?.configured ? 'Configured' : 'Local JSON'} · FS: {botState.firestoreAdminMode || 'client'}
                    </div>
                  </div>
                </div>
                <span className="font-mono text-slate-700">{botState.memoryCount ?? 0} chats</span>
              </div>
            </div>
          </div>

          <div className="mt-5 pt-4 border-t border-slate-200 flex items-center justify-between gap-3">
            <span className="text-xs text-slate-500">
              Render Persistent Cloud Stack
            </span>
            <button
              type="button"
              onClick={() => onNavigate('source')}
              className="px-3.5 py-2 text-xs font-medium bg-slate-900 text-white rounded-lg hover:bg-slate-800 transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              View Bot Files
            </button>
          </div>
        </section>
      </div>

      {/* Live 4-Provider AI Pool, Health Verification & Token Monitor */}
      {botState.tokenTelemetry && (
        <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
          <div className="px-6 py-4 border-b border-slate-200 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
                <Sparkles className="w-4 h-4 text-emerald-600" />
                Live 4-Provider AI Pool &amp; Groq / Hugging Face Verification
              </h2>
              <p className="text-xs text-slate-500">
                Real measured tokens &amp; live connection checks across Gemini, Groq LPU, OpenRouter &amp; Hugging Face ({botState.tokenTelemetry.date}).
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-3">
              {botState.tokenTelemetry.lastCall && (
                <div className="text-xs font-mono text-slate-600 tabular-nums">
                  Last: {botState.tokenTelemetry.lastCall.provider} ({botState.tokenTelemetry.lastCall.totalTokens.toLocaleString()} tok)
                </div>
              )}
              <button
                type="button"
                onClick={() => void handleTestProvidersLive()}
                disabled={testingProviders}
                className="px-3.5 py-2 text-xs font-semibold bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-60 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <Activity className={`w-3.5 h-3.5 ${testingProviders ? 'animate-pulse' : ''}`} />
                {testingProviders ? 'Testing 4 Providers...' : 'Test Groq, HF, Gemini & OpenRouter Live'}
              </button>
            </div>
          </div>

          {providerTestError && (
            <div className="px-6 py-3 bg-red-50 border-b border-red-200 text-xs text-red-700">
              {providerTestError}
            </div>
          )}

          {providerTestResult && (
            <div className="px-6 py-4 bg-slate-50 border-b border-slate-200 space-y-2">
              <div className="flex items-center justify-between text-xs">
                <span className="font-semibold text-slate-800">
                  Live Provider Verification Results ({new Date(providerTestResult.testedAt).toLocaleTimeString()})
                </span>
                <span className="text-[11px] text-slate-500 font-mono">Real API /chat/completions ping</span>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
                {[
                  providerTestResult.gemini,
                  providerTestResult.groq,
                  providerTestResult.openRouter,
                  providerTestResult.huggingFace,
                ].map((item) => (
                  <div
                    key={item.providerId}
                    className={`p-3 rounded-lg border ${
                      item.ok
                        ? 'bg-emerald-50/60 border-emerald-200'
                        : item.configuredKeysCount > 0
                          ? 'bg-red-50 border-red-200'
                          : 'bg-white border-slate-200'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-semibold text-slate-900">{item.displayName}</span>
                      {item.ok ? (
                        <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
                      ) : (
                        <XCircle className={`w-4 h-4 shrink-0 ${item.configuredKeysCount > 0 ? 'text-red-600' : 'text-slate-400'}`} />
                      )}
                    </div>
                    <div className="mt-1 font-mono text-[11px] text-slate-700 break-words whitespace-normal leading-snug">
                      {item.ok
                        ? `LIVE OK · ${item.latencyMs}ms · ${item.testedModel}`
                        : item.error || 'Not configured'}
                    </div>
                    {typeof item.discoveredModelsCount === 'number' && item.discoveredModelsCount > 0 && (
                      <div className="mt-0.5 text-[11px] text-slate-500 font-mono">
                        {item.discoveredModelsCount} auto models discovered
                      </div>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 divide-y sm:divide-y-0 sm:divide-x divide-slate-200 border-b border-slate-200">
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Tokens Used Today</div>
              <div className="mt-1.5 text-xl font-semibold text-slate-900 font-mono tabular-nums">
                {botState.tokenTelemetry.todayTotalTokens.toLocaleString()}
              </div>
              <div className="mt-1 text-[11px] text-slate-500 font-mono tabular-nums">
                In: {botState.tokenTelemetry.todayPromptTokens.toLocaleString()} · Out:{' '}
                {botState.tokenTelemetry.todayCompletionTokens.toLocaleString()} ({botState.tokenTelemetry.todayTotalCalls}{' '}
                calls)
              </div>
            </div>

            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Avg Tokens / Message</div>
              <div className="mt-1.5 text-xl font-semibold text-slate-900 font-mono tabular-nums">
                {botState.tokenTelemetry.avgTokensOverall !== null
                  ? `${botState.tokenTelemetry.avgTokensOverall.toLocaleString()} tok`
                  : '—'}
              </div>
              <div className="mt-1 text-[11px] text-slate-500 font-mono tabular-nums">
                Group:{' '}
                {botState.tokenTelemetry.avgTokensPerGroupMsg !== null
                  ? `${botState.tokenTelemetry.avgTokensPerGroupMsg} tok`
                  : 'n/a'}{' '}
                · DM:{' '}
                {botState.tokenTelemetry.avgTokensPerDmMsg !== null
                  ? `${botState.tokenTelemetry.avgTokensPerDmMsg} tok`
                  : 'n/a'}
              </div>
            </div>

            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">WhatsApp Anti-Ban Safe Cap</div>
              <div className="mt-1.5 text-xl font-semibold text-emerald-700 font-mono tabular-nums">
                {botState.tokenTelemetry.whatsappSafeCap.remaining.toLocaleString()} msgs left
              </div>
              <div className="mt-1 text-[11px] text-slate-500 font-mono tabular-nums">
                Sent today: {botState.tokenTelemetry.whatsappSafeCap.usedToday} /{' '}
                {botState.tokenTelemetry.whatsappSafeCap.limit} replies
              </div>
            </div>

            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Gemini Pool Est. Capacity Left</div>
              <div className="mt-1.5 text-xl font-semibold text-slate-900 font-mono tabular-nums">
                ~{botState.tokenTelemetry.geminiPool.estimatedGroupMsgsLeft.toLocaleString()} group msgs
              </div>
              <div className="mt-1 text-[11px] text-slate-500 font-mono tabular-nums">
                ~{botState.tokenTelemetry.geminiPool.estimatedDmMsgsLeft.toLocaleString()} DM ·{' '}
                {botState.tokenTelemetry.geminiPool.readyKeysCount}/
                {botState.tokenTelemetry.geminiPool.configuredKeysCount} keys ready
              </div>
            </div>
          </div>

          {/* 4 Providers Detailed Status */}
          <div className="px-6 py-4 bg-slate-50/60 space-y-4 text-xs">
            <div>
              <div className="font-medium text-slate-700 mb-2">
                1. Gemini Key Slots ({botState.tokenTelemetry.geminiPool.remainingTokensToday.toLocaleString()} est. tokens /{' '}
                {botState.tokenTelemetry.geminiPool.remainingRpdToday.toLocaleString()} RPD left)
              </div>
              {botState.tokenTelemetry.geminiPool.slots.length === 0 ? (
                <div className="text-slate-500">No Gemini API keys configured.</div>
              ) : (
                <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-5 gap-2">
                  {botState.tokenTelemetry.geminiPool.slots.map((s) => (
                    <div
                      key={s.slot}
                      className="px-3 py-2 bg-white border border-slate-200 rounded-lg space-y-0.5"
                      title={s.lastError || undefined}
                    >
                      <div className="flex items-center justify-between font-mono text-[11px]">
                        <span className="font-semibold text-slate-800">Key #{s.slot}</span>
                        <span
                          className={
                            s.status === 'ready'
                              ? 'text-emerald-700'
                              : s.status === 'cooldown'
                                ? 'text-amber-700'
                                : 'text-red-700'
                          }
                        >
                          {s.status === 'ready'
                            ? 'Ready'
                            : s.status === 'cooldown'
                              ? `${Math.max(s.primaryCooldownSec, s.liteCooldownSec)}s`
                              : 'Exhausted'}
                        </span>
                      </div>
                      <div className="text-[11px] font-mono text-slate-500 tabular-nums">
                        {s.requestsToday} req · {s.tokensToday.toLocaleString()} tok
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              {/* Groq Pool Card */}
              <div className="p-3.5 bg-white border border-slate-200 rounded-lg space-y-1.5 font-mono text-[11px] text-slate-600 tabular-nums">
                <div className="flex items-center justify-between font-sans text-xs font-semibold text-slate-900">
                  <span>2. Groq (Open-Source LPU + Whisper)</span>
                  <span className={botState.groqConfigured ? 'text-emerald-700' : 'text-amber-700'}>
                    {botState.groqConfigured ? `${botState.groqStats?.configuredKeysCount ?? 1} Key` : 'Not Set'}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Active Model</span>
                  <span className="text-slate-900 truncate max-w-[165px]">
                    {botState.tokenTelemetry.groq?.activeModel || botState.groqStats?.activeModel || '—'}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Discovered / Today</span>
                  <span className="text-slate-900">
                    {botState.tokenTelemetry.groq?.discoveredModelsCount ?? botState.groqStats?.discoveredModelsCount ?? 0} models ·{' '}
                    {botState.tokenTelemetry.groq?.requestsToday ?? 0} req (
                    {(botState.tokenTelemetry.groq?.tokensToday ?? 0).toLocaleString()} tok)
                  </span>
                </div>
                {botState.groqStats?.lastError && (
                  <div className="text-red-600 break-words whitespace-normal leading-snug" title={botState.groqStats.lastError}>
                    Err: {botState.groqStats.lastError}
                  </div>
                )}
              </div>

              {/* OpenRouter Pool Card */}
              <div className="p-3.5 bg-white border border-slate-200 rounded-lg space-y-1.5 font-mono text-[11px] text-slate-600 tabular-nums">
                <div className="flex items-center justify-between font-sans text-xs font-semibold text-slate-900">
                  <span>3. OpenRouter Free Reserve</span>
                  <span className={botState.openRouterConfigured ? 'text-emerald-700' : 'text-amber-700'}>
                    {botState.openRouterConfigured ? `${botState.tokenTelemetry.openRouter.configuredKeysCount} Key` : 'Not Set'}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Active Free Model</span>
                  <span className="text-slate-900 truncate max-w-[165px]">
                    {botState.tokenTelemetry.openRouter.activeFreeModel}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Pool / Today</span>
                  <span className="text-slate-900">
                    {botState.tokenTelemetry.openRouter.discoveredFreeModelsCount} models ·{' '}
                    {botState.tokenTelemetry.openRouter.requestsToday} req (
                    {botState.tokenTelemetry.openRouter.tokensToday.toLocaleString()} tok)
                  </span>
                </div>
                {botState.tokenTelemetry.openRouter.keyMeta.limitRemaining !== null && (
                  <div className="flex justify-between gap-2">
                    <span>Limit Remaining</span>
                    <span className="text-emerald-700">
                      ${botState.tokenTelemetry.openRouter.keyMeta.limitRemaining.toFixed(4)}
                    </span>
                  </div>
                )}
                {botState.openRouterStats?.lastError && (
                  <div className="text-red-600 break-words whitespace-normal leading-snug" title={botState.openRouterStats.lastError}>
                    Err: {botState.openRouterStats.lastError}
                  </div>
                )}
              </div>

              {/* Hugging Face Pool Card */}
              <div className="p-3.5 bg-white border border-slate-200 rounded-lg space-y-1.5 font-mono text-[11px] text-slate-600 tabular-nums">
                <div className="flex items-center justify-between font-sans text-xs font-semibold text-slate-900">
                  <span>4. Hugging Face (Router + FLUX)</span>
                  <span className={botState.huggingFaceConfigured ? 'text-emerald-700' : 'text-amber-700'}>
                    {botState.huggingFaceConfigured ? `${botState.huggingFaceStats?.configuredKeysCount ?? 1} Token` : 'Not Set'}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Active Model</span>
                  <span className="text-slate-900 truncate max-w-[165px]">
                    {botState.tokenTelemetry.huggingFace?.activeModel || botState.huggingFaceStats?.activeModel || '—'}
                  </span>
                </div>
                <div className="flex justify-between gap-2">
                  <span>Discovered / Today</span>
                  <span className="text-slate-900">
                    {botState.tokenTelemetry.huggingFace?.discoveredModelsCount ?? botState.huggingFaceStats?.discoveredModelsCount ?? 0} models ·{' '}
                    {botState.tokenTelemetry.huggingFace?.requestsToday ?? 0} req (
                    {(botState.tokenTelemetry.huggingFace?.tokensToday ?? 0).toLocaleString()} tok)
                  </span>
                </div>
                {botState.huggingFaceStats?.lastError && (
                  <div className="text-red-600 break-words whitespace-normal leading-snug" title={botState.huggingFaceStats.lastError}>
                    Err: {botState.huggingFaceStats.lastError}
                  </div>
                )}
              </div>
            </div>
          </div>

          {botState.tokenTelemetry.zeroTokenMedia && (
            <div className="px-6 py-3.5 border-t border-slate-200 bg-white flex flex-wrap items-center justify-between gap-3 text-xs">
              <div className="font-medium text-slate-800">
                Zero-Token Story, Sticker, Photo &amp; Video Reader
              </div>
              <div className="flex flex-wrap items-center gap-x-4 gap-y-1 font-mono text-[11px] text-slate-600 tabular-nums">
                <span>
                  Reads today:{' '}
                  <strong className="text-slate-900">
                    {botState.tokenTelemetry.zeroTokenMedia.totalReadsToday}
                  </strong>
                </span>
                <span>
                  Photos: {botState.tokenTelemetry.zeroTokenMedia.photoReads} · Videos:{' '}
                  {botState.tokenTelemetry.zeroTokenMedia.videoReads} · Stickers:{' '}
                  {botState.tokenTelemetry.zeroTokenMedia.stickerReads} · Stories:{' '}
                  {botState.tokenTelemetry.zeroTokenMedia.storyReads}
                </span>
                <span className="text-emerald-700 font-semibold">
                  0 API tokens spent reading media ({botState.tokenTelemetry.zeroTokenMedia.zeroTokenRepliesToday} 0-tok SMS replies)
                </span>
              </div>
            </div>
          )}
        </section>
      )}

      {/* Live Event Log Table */}
      <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
        <div className="px-6 py-4 border-b border-slate-200 flex items-center justify-between gap-4">
          <div>
            <h2 className="text-base font-semibold text-slate-900">Recent Bot Activity</h2>
            <p className="text-xs text-slate-500">Live events from Baileys socket and Command Simulator</p>
          </div>
          <span className="text-xs font-mono text-slate-500 tabular-nums">
            {botState.logs.length} {botState.logs.length === 1 ? 'event' : 'events'}
          </span>
        </div>

        {botState.logs.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            No events recorded yet. Test a command in the Simulator or pair a WhatsApp device.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="border-b border-slate-200 bg-slate-50/70 text-xs font-medium text-slate-500">
                  <th className="py-2.5 px-6">Time</th>
                  <th className="py-2.5 px-4">Module</th>
                  <th className="py-2.5 px-4">Actor</th>
                  <th className="py-2.5 px-4">Summary</th>
                  <th className="py-2.5 px-6 text-right">Outcome</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 text-sm">
                {botState.logs.slice(0, 12).map((entry) => {
                  const outcomeColor =
                    entry.outcome === 'success'
                      ? 'text-emerald-700'
                      : entry.outcome === 'blocked'
                        ? 'text-amber-700'
                        : entry.outcome === 'error'
                          ? 'text-red-700'
                          : 'text-slate-600';
                  return (
                    <tr key={entry.id} className="hover:bg-slate-50/70 transition-colors">
                      <td className="py-2.5 px-6 text-xs font-mono text-slate-500 tabular-nums whitespace-nowrap">
                        {new Date(entry.timestamp).toLocaleTimeString()}
                      </td>
                      <td className="py-2.5 px-4 text-xs font-mono text-slate-700 whitespace-nowrap">
                        {entry.category}
                      </td>
                      <td className="py-2.5 px-4 text-xs text-slate-700 whitespace-nowrap">
                        {entry.actor}
                      </td>
                      <td className="py-2.5 px-4 text-xs text-slate-800 max-w-md truncate">
                        {entry.summary}
                      </td>
                      <td className={`py-2.5 px-6 text-xs font-medium text-right whitespace-nowrap ${outcomeColor}`}>
                        {entry.outcome}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
