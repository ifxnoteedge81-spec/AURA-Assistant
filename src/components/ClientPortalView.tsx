import { useCallback, useEffect, useRef, useState } from 'react';
import { KeyRound, Lock, ShieldAlert, Smartphone } from 'lucide-react';
import type { ClientBotItem, ClientKnownGroup } from '../types';
import { ClientBotControlsEditor } from './ClientBotControlsEditor';

interface ClientPortalViewProps {
  botId: string;
  accessKey: string;
}

const LOCAL_MEMORY_PREFIX = 'wa_client_local_mem_';

interface ClientLocalBackup {
  deviceMemoryOnly: boolean;
  moderateAllGroups: boolean;
  defaultModeration: ClientBotItem['defaultModeration'];
  groupRules: ClientBotItem['groupRules'];
  savedReplyEnabled: boolean;
  savedReplyMessage: string;
  savedReplyCooldownMs: number;
  keywordReplies: ClientBotItem['keywordReplies'];
  savedAt: string;
}

export function ClientPortalView({ botId, accessKey }: ClientPortalViewProps) {
  const [bot, setBot] = useState<ClientBotItem | null>(null);
  const [loading, setLoading] = useState(true);
  const [errorState, setErrorState] = useState<{ code: string; message: string; clientName?: string } | null>(null);
  const [pinInput, setPinInput] = useState('');
  const [pinSubmitting, setPinSubmitting] = useState(false);
  const [pinError, setPinError] = useState<string | null>(null);
  const [localBackupAvailable, setLocalBackupAvailable] = useState(false);
  // Keep verified Owner Lock PIN strictly in React memory (never persisted in localStorage)
  const ownerPinRef = useRef('');

  const backupStorageKey = `${LOCAL_MEMORY_PREFIX}${botId}`;

  useEffect(() => {
    try {
      setLocalBackupAvailable(Boolean(localStorage.getItem(backupStorageKey)));
    } catch {
      setLocalBackupAvailable(false);
    }
  }, [backupStorageKey]);

  const portalFetch = useCallback(
    async (suffix = '', init?: RequestInit) => {
      const headers = new Headers(init?.headers || {});
      headers.set('x-client-access-key', accessKey);
      if (ownerPinRef.current) {
        headers.set('x-client-owner-pin', ownerPinRef.current);
      }
      return fetch(`/api/client-portal/${encodeURIComponent(botId)}${suffix}`, {
        ...init,
        headers,
      });
    },
    [botId, accessKey]
  );

  const persistPhoneLocalMemory = useCallback(
    (nextBot: ClientBotItem) => {
      if (!nextBot.deviceMemoryOnly) return;
      try {
        const snapshot: ClientLocalBackup = {
          deviceMemoryOnly: Boolean(nextBot.deviceMemoryOnly),
          moderateAllGroups: nextBot.moderateAllGroups,
          defaultModeration: nextBot.defaultModeration,
          groupRules: nextBot.groupRules,
          savedReplyEnabled: nextBot.savedReplyEnabled,
          savedReplyMessage: nextBot.savedReplyMessage,
          savedReplyCooldownMs: nextBot.savedReplyCooldownMs,
          keywordReplies: nextBot.keywordReplies,
          savedAt: new Date().toISOString(),
        };
        localStorage.setItem(backupStorageKey, JSON.stringify(snapshot));
        setLocalBackupAvailable(true);
      } catch {
        // ignore storage quota errors
      }
    },
    [backupStorageKey]
  );

  const loadPortal = useCallback(async () => {
    try {
      const res = await portalFetch('');
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setErrorState({
          code: String(data.code || res.status),
          message: String(data.error || 'Access denied.'),
          clientName: typeof data.clientName === 'string' ? data.clientName : undefined,
        });
        return;
      }
      setErrorState(null);
      const nextBot = data.bot as ClientBotItem;
      setBot(nextBot);
      persistPhoneLocalMemory(nextBot);
    } catch {
      setErrorState({ code: 'NETWORK', message: 'Unable to reach bot server.' });
    } finally {
      setLoading(false);
    }
  }, [portalFetch, persistPhoneLocalMemory]);

  useEffect(() => {
    void loadPortal();
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        void loadPortal();
      }
    }, 5000);
    return () => clearInterval(timer);
  }, [loadPortal]);

  async function handleUnlockPin(e: React.FormEvent) {
    e.preventDefault();
    const clean = pinInput.trim();
    if (!clean) return;
    setPinSubmitting(true);
    setPinError(null);
    try {
      const res = await portalFetch('/unlock', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ pin: clean }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setPinError(String(data.error || 'ভুল PIN।'));
        return;
      }
      ownerPinRef.current = clean;
      setPinInput('');
      setErrorState(null);
      const unlockedBot = data.bot as ClientBotItem;
      setBot(unlockedBot);
      persistPhoneLocalMemory(unlockedBot);
    } catch {
      setPinError('সার্ভারের সাথে সংযোগ ব্যর্থ হয়েছে।');
    } finally {
      setPinSubmitting(false);
    }
  }

  if (loading) {
    return (
      <div className="min-h-screen bg-slate-50 flex items-center justify-center p-6">
        <div className="text-xs text-slate-500">Loading WhatsApp Bot Control Portal...</div>
      </div>
    );
  }

  if (errorState?.code === 'OWNER_PIN_REQUIRED') {
    return (
      <div className="min-h-screen bg-slate-50 flex items-center justify-center p-6">
        <form
          onSubmit={handleUnlockPin}
          className="max-w-sm w-full bg-white border border-slate-200 rounded-xl p-6 space-y-4"
        >
          <div className="flex items-center gap-2.5 text-slate-900">
            <KeyRound className="w-5 h-5 text-emerald-600" />
            <div>
              <h1 className="text-base font-bold">Owner Lock Protected</h1>
              {errorState.clientName && (
                <p className="text-xs text-slate-500">{errorState.clientName}</p>
              )}
            </div>
          </div>
          <p className="text-xs text-slate-600 leading-relaxed">{errorState.message}</p>
          {pinError && (
            <div className="px-3 py-2 bg-red-50 border border-red-200 rounded-lg text-xs text-red-700">
              {pinError}
            </div>
          )}
          <input
            type="password"
            value={pinInput}
            onChange={(e) => setPinInput(e.target.value)}
            placeholder="Enter Owner Lock PIN"
            className="w-full px-3 py-2 text-sm border border-slate-200 rounded-lg focus:outline-none focus:border-emerald-600"
            autoFocus
          />
          <button
            type="submit"
            disabled={pinSubmitting}
            className="w-full py-2 text-xs font-semibold bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-50 cursor-pointer"
          >
            {pinSubmitting ? 'Verifying...' : 'Unlock Client Portal'}
          </button>
        </form>
      </div>
    );
  }

  if (errorState) {
    const isSuspended = errorState.code === 'SUSPENDED';
    return (
      <div className="min-h-screen bg-slate-50 flex items-center justify-center p-6">
        <div className="max-w-md w-full bg-white border border-slate-200 rounded-xl p-6 text-center space-y-3">
          {isSuspended ? (
            <ShieldAlert className="w-8 h-8 text-red-600 mx-auto" />
          ) : (
            <Lock className="w-8 h-8 text-slate-500 mx-auto" />
          )}
          <h1 className="text-base font-bold text-slate-900">
            {isSuspended ? 'Bot Service Suspended' : 'Client Portal Unavailable'}
          </h1>
          <p className="text-xs text-slate-600 leading-relaxed">{errorState.message}</p>
        </div>
      </div>
    );
  }

  if (!bot) return null;

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <header className="h-16 px-6 bg-white border-b border-slate-200 flex items-center justify-between">
        <div className="flex items-center gap-2.5">
          <Smartphone className="w-4 h-4 text-emerald-600" />
          <span className="text-sm font-bold text-slate-900">{bot.clientName} — Bot Portal</span>
        </div>
        <div className="text-xs text-slate-500 font-mono">
          {bot.ownerLocked ? '🔒 Owner Locked' : 'Zero-AI Group & Reply'}
        </div>
      </header>

      <main className="max-w-4xl mx-auto p-6">
        <ClientBotControlsEditor
          bot={bot}
          mode="portal"
          localBackupAvailable={localBackupAvailable}
          onUpdate={async (patch) => {
            const res = await portalFetch('', {
              method: 'PATCH',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify(patch),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Failed to save changes.');
            const updated = data.bot as ClientBotItem;
            setBot(updated);
            persistPhoneLocalMemory(updated);
          }}
          onPair={async (phoneNumber) => {
            const res = await portalFetch('/pair', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ phoneNumber }),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Pairing failed.');
            setBot(data.bot as ClientBotItem);
          }}
          onDisconnect={async () => {
            const res = await portalFetch('/disconnect', { method: 'POST' });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Disconnect failed.');
            setBot(data.bot as ClientBotItem);
          }}
          onResetSession={async () => {
            const res = await portalFetch('/reset-session', { method: 'POST' });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Reset failed.');
            setBot(data.bot as ClientBotItem);
          }}
          onFetchGroups={async () => {
            const res = await portalFetch('/groups');
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Failed to load groups.');
            return (data.groups || []) as ClientKnownGroup[];
          }}
          onResetWarnings={async (groupJid, userKey) => {
            const res = await portalFetch(`/groups/${encodeURIComponent(groupJid)}/reset-warnings`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ userKey }),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Failed to reset warnings.');
            const updated = data.bot as ClientBotItem;
            setBot(updated);
            persistPhoneLocalMemory(updated);
          }}
          onToggleOwnerLock={async (enabled, pin) => {
            const res = await portalFetch('/owner-lock', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({
                enabled,
                pin,
                currentPin: ownerPinRef.current || pin,
              }),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Failed to update Owner Lock.');
            ownerPinRef.current = enabled ? pin : '';
            const updated = data.bot as ClientBotItem;
            setBot(updated);
            persistPhoneLocalMemory(updated);
          }}
          onRestoreLocalMemory={async () => {
            const raw = localStorage.getItem(backupStorageKey);
            if (!raw) throw new Error('ফোনের লোকাল মেমোরিতে কোনো ব্যাকআপ পাওয়া যায়নি।');
            const parsed = JSON.parse(raw) as ClientLocalBackup;
            const res = await portalFetch('/sync-local-state', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify(parsed),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.error || 'Phone memory restore failed.');
            setBot(data.bot as ClientBotItem);
          }}
        />
      </main>
    </div>
  );
}
