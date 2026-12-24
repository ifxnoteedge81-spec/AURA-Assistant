import { useCallback, useEffect, useState } from 'react';
import {
  Brain,
  CheckCircle2,
  FileText,
  History,
  MessageSquareText,
  RefreshCw,
  Search,
  ShieldAlert,
  Sparkles,
  Trash2,
} from 'lucide-react';
import { authFetch } from '../lib/api';
import type {
  ChatMemoryRecord,
  ChatTurn,
  CognitiveStatusResponse,
  DecisionAuditItem,
  InboxNoteRecord,
  LearningStatusResponse,
} from '../types';

type InboxSubTab = 'inbox' | 'cognitive' | 'learning';

export function InboxMemoryPanel() {
  const [activeTab, setActiveTab] = useState<InboxSubTab>('inbox');
  const [memories, setMemories] = useState<ChatMemoryRecord[]>([]);
  const [notes, setNotes] = useState<InboxNoteRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [inboxError, setInboxError] = useState<string | null>(null);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [expandedArchives, setExpandedArchives] = useState<Record<string, ChatTurn[]>>({});
  const [loadingArchiveId, setLoadingArchiveId] = useState<string | null>(null);

  // Cognitive Memory & Daily Briefing State
  const [cognitive, setCognitive] = useState<CognitiveStatusResponse | null>(null);
  const [briefingText, setBriefingText] = useState<string>('');
  const [contactSearch, setContactSearch] = useState('');
  const [runningReflection, setRunningReflection] = useState(false);
  const [resolvingEpisodeId, setResolvingEpisodeId] = useState<string | null>(null);

  // Adaptive Style Learning & Decision Audit State
  const [learning, setLearning] = useState<LearningStatusResponse | null>(null);
  const [audits, setAudits] = useState<DecisionAuditItem[]>([]);
  const [ruleText, setRuleText] = useState('');
  const [savingRule, setSavingRule] = useState(false);
  const [personaJid, setPersonaJid] = useState('');
  const [personaName, setPersonaName] = useState('');
  const [personaPronoun, setPersonaPronoun] = useState<'tui' | 'tumi' | 'apni'>('tumi');
  const [savingPersona, setSavingPersona] = useState(false);

  const fetchInboxData = useCallback(async () => {
    setLoading(true);
    setInboxError(null);
    try {
      const [inboxRes, cogRes, briefRes, learnRes, auditRes] = await Promise.all([
        authFetch('/api/assistant/inbox'),
        authFetch('/api/cognitive/status'),
        authFetch('/api/cognitive/briefing'),
        authFetch('/api/learning/status'),
        authFetch('/api/learning/audits?limit=40'),
      ]);
      const inboxData = await inboxRes.json().catch(() => ({}));
      if (!inboxRes.ok) {
        setInboxError(inboxData.error || 'Could not load inbox notes & memories.');
      } else {
        setMemories(inboxData.memories || []);
        setNotes(inboxData.notes || []);
      }
      if (cogRes.ok) {
        setCognitive((await cogRes.json()) as CognitiveStatusResponse);
      }
      if (briefRes.ok) {
        const b = await briefRes.json().catch(() => ({}));
        setBriefingText(String(b.briefing || ''));
      }
      if (learnRes.ok) {
        setLearning((await learnRes.json()) as LearningStatusResponse);
      }
      if (auditRes.ok) {
        const a = await auditRes.json().catch(() => ({}));
        setAudits(Array.isArray(a.audits) ? a.audits : []);
      }
    } catch (err) {
      setInboxError((err as Error).message || 'Could not load inbox notes & memories.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void fetchInboxData();
  }, [fetchInboxData]);

  async function handleToggleNote(id: string) {
    setInboxError(null);
    try {
      const res = await authFetch(`/api/notes/${id}/toggle`, { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not update note status.');
        return;
      }
      setNotes(data.notes || []);
    } catch (err) {
      setInboxError((err as Error).message || 'Could not update note status.');
    }
  }

  async function handleDeleteNote(id: string) {
    setInboxError(null);
    try {
      const res = await authFetch(`/api/notes/${id}`, { method: 'DELETE' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not delete note.');
        return;
      }
      setNotes(data.notes || []);
    } catch (err) {
      setInboxError((err as Error).message || 'Could not delete note.');
    }
  }

  async function handleClearMemory(chatId: string) {
    setInboxError(null);
    try {
      const res = await authFetch(`/api/memories/${chatId}`, { method: 'DELETE' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not clear chat memory.');
        return;
      }
      setMemories((prev) => prev.filter((m) => m.chatId !== chatId));
      setExpandedArchives((prev) => {
        const copy = { ...prev };
        delete copy[chatId];
        return copy;
      });
    } catch (err) {
      setInboxError((err as Error).message || 'Could not clear chat memory.');
    }
  }

  async function handleToggleFullArchive(chatId: string) {
    if (expandedArchives[chatId]) {
      setExpandedArchives((prev) => {
        const copy = { ...prev };
        delete copy[chatId];
        return copy;
      });
      return;
    }
    setLoadingArchiveId(chatId);
    setInboxError(null);
    try {
      const res = await authFetch(`/api/memories/${chatId}/archive`);
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not load archived chat history.');
        return;
      }
      setExpandedArchives((prev) => ({
        ...prev,
        [chatId]: Array.isArray(data.turns) ? data.turns : [],
      }));
    } catch (err) {
      setInboxError((err as Error).message || 'Could not load archived chat history.');
    } finally {
      setLoadingArchiveId(null);
    }
  }

  async function handleRunReflectionSweep() {
    setRunningReflection(true);
    setInboxError(null);
    setStatusMsg(null);
    try {
      const res = await authFetch('/api/cognitive/reflect', { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Reflection sweep failed.');
        return;
      }
      const r = data.result || {};
      setStatusMsg(
        `Reflection sweep completed: ${r.scannedChats ?? 0} chats scanned, ${r.episodesAdded ?? 0} episodes added, ${r.factsUpdated ?? 0} facts updated.`
      );
      await fetchInboxData();
    } catch (err) {
      setInboxError((err as Error).message || 'Reflection sweep failed.');
    } finally {
      setRunningReflection(false);
    }
  }

  async function handleResolveEpisode(episodeId: string) {
    setResolvingEpisodeId(episodeId);
    setInboxError(null);
    setStatusMsg(null);
    try {
      const res = await authFetch('/api/cognitive/resolve-episode', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ episodeId }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not resolve episode.');
        return;
      }
      setStatusMsg(data.resolved ? 'Episode marked as resolved.' : 'Episode not found.');
      await fetchInboxData();
    } catch (err) {
      setInboxError((err as Error).message || 'Could not resolve episode.');
    } finally {
      setResolvingEpisodeId(null);
    }
  }

  async function handleSaveCorrectionRule(e: React.FormEvent) {
    e.preventDefault();
    if (!ruleText.trim()) return;
    setSavingRule(true);
    setInboxError(null);
    setStatusMsg(null);
    try {
      const res = await authFetch('/api/learning/correction', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ scope: 'global', preferredStyle: ruleText.trim() }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not save style correction.');
        return;
      }
      setRuleText('');
      setStatusMsg('Global style rule saved to Personal Style Memory.');
      await fetchInboxData();
    } catch (err) {
      setInboxError((err as Error).message || 'Could not save style correction.');
    } finally {
      setSavingRule(false);
    }
  }

  async function handleSaveContactPronoun(e: React.FormEvent) {
    e.preventDefault();
    if (!personaJid.trim()) return;
    setSavingPersona(true);
    setInboxError(null);
    setStatusMsg(null);
    try {
      const raw = personaJid.trim();
      const jid = raw.includes('@') ? raw : `${raw.replace(/\D/g, '')}@s.whatsapp.net`;
      const res = await authFetch('/api/learning/contact-persona', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          contactJid: jid,
          displayName: personaName.trim() || undefined,
          preferredPronoun: personaPronoun,
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setInboxError(data.error || 'Could not update contact pronoun override.');
        return;
      }
      setPersonaJid('');
      setPersonaName('');
      setStatusMsg(`Contact pronoun register updated to "${personaPronoun}".`);
      await fetchInboxData();
    } catch (err) {
      setInboxError((err as Error).message || 'Could not update contact pronoun override.');
    } finally {
      setSavingPersona(false);
    }
  }

  const filteredContacts = (cognitive?.contacts || []).filter((c) => {
    const q = contactSearch.trim().toLowerCase();
    if (!q) return true;
    return (
      c.contactName.toLowerCase().includes(q) ||
      c.contactJid.toLowerCase().includes(q) ||
      c.activeFacts.some((f) => f.factValue.toLowerCase().includes(q) || f.factKey.toLowerCase().includes(q))
    );
  });

  const unreadCount = notes.filter((n) => !n.resolved).length;
  const openEpisodesCount = cognitive?.openEpisodes ?? 0;

  return (
    <div className="space-y-6">
      {/* Workspace Navigation & Summary */}
      <div className="bg-white border border-slate-200 rounded-xl p-2 flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <button
            type="button"
            onClick={() => setActiveTab('inbox')}
            className={`px-3.5 py-2 text-xs font-medium rounded-lg cursor-pointer flex items-center gap-2 ${
              activeTab === 'inbox'
                ? 'bg-slate-900 text-white'
                : 'text-slate-700 hover:bg-slate-100'
            }`}
          >
            <MessageSquareText className="w-3.5 h-3.5" />
            <span>Inbox Notes &amp; Chats ({unreadCount})</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('cognitive')}
            className={`px-3.5 py-2 text-xs font-medium rounded-lg cursor-pointer flex items-center gap-2 ${
              activeTab === 'cognitive'
                ? 'bg-slate-900 text-white'
                : 'text-slate-700 hover:bg-slate-100'
            }`}
          >
            <Brain className="w-3.5 h-3.5" />
            <span>4-Layer Cognitive Memory &amp; Briefing ({openEpisodesCount} open)</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('learning')}
            className={`px-3.5 py-2 text-xs font-medium rounded-lg cursor-pointer flex items-center gap-2 ${
              activeTab === 'learning'
                ? 'bg-slate-900 text-white'
                : 'text-slate-700 hover:bg-slate-100'
            }`}
          >
            <Sparkles className="w-3.5 h-3.5" />
            <span>Style Learning &amp; Decision Audits ({audits.length})</span>
          </button>
        </div>

        <button
          type="button"
          onClick={fetchInboxData}
          className="px-3 py-1.5 text-xs font-medium text-slate-600 hover:text-slate-900 border border-slate-200 rounded-lg hover:bg-slate-50 flex items-center gap-1.5 cursor-pointer"
        >
          <RefreshCw className="w-3.5 h-3.5" />
          <span>Refresh All</span>
        </button>
      </div>

      {inboxError && (
        <div className="p-3.5 rounded-lg border border-red-200 bg-red-50 text-xs text-red-700">
          {inboxError}
        </div>
      )}
      {statusMsg && (
        <div className="p-3.5 rounded-lg border border-emerald-200 bg-emerald-50 text-xs text-emerald-800">
          {statusMsg}
        </div>
      )}

      {activeTab === 'inbox' && (
        <div className="space-y-8">
          {/* Notes for Sir */}
          <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="px-6 py-4 border-b border-slate-200 flex items-center justify-between gap-4">
              <div>
                <h2 className="text-lg font-semibold text-slate-900">Messages &amp; Notes Left for Sir</h2>
                <p className="text-xs text-slate-600">
                  When contacts leave important requests or callback messages while you are offline, the AI logs them here.
                </p>
              </div>
              <button
                type="button"
                onClick={fetchInboxData}
                className="p-2 text-slate-500 hover:text-slate-900 border border-slate-200 rounded-lg hover:bg-slate-50 cursor-pointer"
                title="Refresh"
              >
                <RefreshCw className="w-4 h-4" />
              </button>
            </div>

            {loading ? (
              <div className="p-8 text-sm text-slate-500">Loading inbox notes...</div>
            ) : notes.length === 0 ? (
              <div className="p-8 text-center text-sm text-slate-500">
                No pending notes left for Sir yet. Test leaving a message in the Command Simulator with Auto-Reply enabled.
              </div>
            ) : (
              <div className="divide-y divide-slate-200">
                {notes.map((note) => (
                  <div key={note.id} className="px-6 py-4 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div className="space-y-1">
                      <div className="flex items-center gap-2 text-xs text-slate-500">
                        <span className="font-semibold text-slate-900">{note.contactName || note.contactJid}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span className={note.urgency === 'important' ? 'text-red-700 font-medium' : 'text-slate-600'}>
                          {note.urgency === 'important' ? 'Important' : 'Normal'}
                        </span>
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono tabular-nums">{new Date(note.createdAt).toLocaleString()}</span>
                      </div>
                      <div className={`text-sm ${note.resolved ? 'line-through text-slate-400' : 'text-slate-800'}`}>
                        {note.summary}
                      </div>
                    </div>

                    <div className="flex items-center gap-2 shrink-0">
                      <button
                        type="button"
                        onClick={() => handleToggleNote(note.id)}
                        className={`px-3 py-1.5 text-xs font-medium rounded-lg border flex items-center gap-1.5 cursor-pointer whitespace-nowrap ${
                          note.resolved
                            ? 'bg-slate-50 text-slate-600 border-slate-200'
                            : 'bg-emerald-600 text-white border-emerald-600 hover:bg-emerald-700'
                        }`}
                      >
                        <CheckCircle2 className="w-3.5 h-3.5" />
                        {note.resolved ? 'Reopen' : 'Mark Done'}
                      </button>
                      <button
                        type="button"
                        onClick={() => handleDeleteNote(note.id)}
                        className="p-1.5 text-slate-400 hover:text-red-600 border border-slate-200 rounded-lg cursor-pointer"
                        title="Delete note"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>

          {/* Per-Contact Conversation Memory */}
          <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="px-6 py-4 border-b border-slate-200">
              <h2 className="text-lg font-semibold text-slate-900 flex items-center gap-2">
                <MessageSquareText className="w-4 h-4 text-emerald-600" />
                Private Contact Chat Memories
              </h2>
              <p className="text-xs text-slate-600">
                Recent conversation context remembered by the AI assistant so it never repeats robotic intros.
              </p>
            </div>

            {memories.length === 0 ? (
              <div className="p-8 text-center text-sm text-slate-500">
                No saved conversation memories yet.
              </div>
            ) : (
              <div className="divide-y divide-slate-200">
                {memories.map((mem) => (
                  <div key={mem.chatId} className="p-6 space-y-3">
                    <div className="flex items-center justify-between gap-4">
                      <div className="text-xs text-slate-500 flex flex-wrap items-center gap-2">
                        <span className="text-sm font-semibold text-slate-900">{mem.contactName || mem.contactJid}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono">{mem.contactJid}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span>Dialect: {mem.detectedDistrict || 'Standard'}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono text-emerald-700">
                          {mem.archiveCount || mem.turns.length} msgs archived
                        </span>
                      </div>
                      <div className="flex items-center gap-2 shrink-0">
                        <button
                          type="button"
                          onClick={() => handleToggleFullArchive(mem.chatId)}
                          disabled={loadingArchiveId === mem.chatId}
                          className="px-3 py-1 text-xs font-medium text-slate-700 border border-slate-200 rounded-lg hover:bg-slate-50 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
                        >
                          <History className="w-3.5 h-3.5" />
                          {loadingArchiveId === mem.chatId
                            ? 'Loading...'
                            : expandedArchives[mem.chatId]
                              ? 'Show Recent (20)'
                              : 'View Full Archive'}
                        </button>
                        <button
                          type="button"
                          onClick={() => handleClearMemory(mem.chatId)}
                          className="px-3 py-1 text-xs font-medium text-red-700 border border-slate-200 rounded-lg hover:bg-red-50 cursor-pointer whitespace-nowrap"
                        >
                          Clear Memory
                        </button>
                      </div>
                    </div>

                    {mem.lastSummary && (
                      <div className="bg-emerald-50/60 border border-emerald-200/80 rounded-lg px-3.5 py-2.5 text-xs text-slate-700 leading-relaxed">
                        <span className="font-semibold text-emerald-800 mr-1.5">Deep Inbox &amp; Mood Summary:</span>
                        <span>{mem.lastSummary}</span>
                      </div>
                    )}

                    <div className="space-y-2 bg-slate-50 border border-slate-200 rounded-lg p-3.5 max-h-60 overflow-y-auto">
                      {(expandedArchives[mem.chatId] || mem.turns).map((turn, idx) => (
                        <div key={idx} className="text-xs leading-relaxed">
                          <span className={`font-semibold ${turn.role === 'assistant' ? 'text-emerald-700' : 'text-slate-900'}`}>
                            {turn.role === 'assistant' ? 'Assistant: ' : 'Contact: '}
                          </span>
                          <span className="text-slate-700">{turn.text}</span>
                        </div>
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>
        </div>
      )}

      {activeTab === 'cognitive' && (
        <div className="space-y-6">
          {/* KPI Strip + Reflection Trigger */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 border border-slate-200 bg-white rounded-xl divide-y sm:divide-y-0 sm:divide-x divide-slate-200">
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Tracked Contacts</div>
              <div className="mt-1 text-lg font-semibold font-mono text-slate-900">
                {cognitive?.trackedContactsCount ?? 0}
              </div>
              <div className="mt-1 text-xs text-slate-500">
                {cognitive?.synonymClustersCount ?? 14} Bangla/Banglish concept clusters
              </div>
            </div>
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Open Cognitive Episodes</div>
              <div className="mt-1 text-lg font-semibold font-mono text-amber-700">
                {cognitive?.openEpisodes ?? 0} <span className="text-xs font-normal text-slate-500">/ {cognitive?.totalEpisodes ?? 0} total</span>
              </div>
              <div className="mt-1 text-xs text-slate-500">Loans, calls, meetings, complaints</div>
            </div>
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Bi-Temporal Active Facts</div>
              <div className="mt-1 text-lg font-semibold font-mono text-emerald-700">
                {cognitive?.activeFacts ?? 0}
              </div>
              <div className="mt-1 text-xs text-slate-500">
                {cognitive?.supersededFacts ?? 0} outdated facts cleanly invalidated
              </div>
            </div>
            <div className="p-5 flex flex-col justify-between gap-2">
              <div>
                <div className="text-xs font-medium text-slate-500">Background Reflection</div>
                <div className="text-xs text-slate-700 mt-1 font-mono">
                  {cognitive?.reflectionRunsCount ?? 0} runs &middot; Vision {cognitive?.visionAnalysesCount ?? 0}x
                </div>
              </div>
              <button
                type="button"
                onClick={handleRunReflectionSweep}
                disabled={runningReflection}
                className="px-3 py-1.5 text-xs font-medium bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-50 cursor-pointer"
              >
                {runningReflection ? 'Scanning Chats...' : 'Run Reflection Sweep (0 Token)'}
              </button>
            </div>
          </div>

          {/* Daily Owner Briefing Card */}
          <section className="bg-white border border-slate-200 rounded-xl p-6 space-y-3">
            <div className="flex items-center justify-between gap-4">
              <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
                <FileText className="w-4 h-4 text-emerald-600" />
                Daily Owner Briefing (Same as Self-Chat &quot;ব্রিফিং&quot;)
              </h2>
              <span className="text-xs text-slate-500 font-mono">0 Tokens</span>
            </div>
            <pre className="whitespace-pre-wrap text-xs text-slate-700 bg-slate-50 border border-slate-200 rounded-lg p-4 leading-relaxed font-sans">
              {briefingText || 'Loading daily briefing...'}
            </pre>
          </section>

          {/* Open Episodes Queue */}
          <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="px-6 py-4 border-b border-slate-200">
              <h2 className="text-base font-semibold text-slate-900">
                Open Episodic Commitments &amp; Follow-Ups ({cognitive?.openEpisodesList?.length ?? 0})
              </h2>
              <p className="text-xs text-slate-600">
                Mark items resolved once money is returned, calls are finished, or complaints are settled.
              </p>
            </div>
            {!cognitive?.openEpisodesList?.length ? (
              <div className="p-6 text-sm text-slate-500">No open episodic events pending.</div>
            ) : (
              <div className="divide-y divide-slate-200">
                {cognitive.openEpisodesList.map((ep) => (
                  <div key={ep.id} className="px-6 py-4 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2 text-xs text-slate-500">
                        <span className="font-semibold text-slate-900">{ep.contactName}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono text-emerald-700">{ep.category}</span>
                        {ep.amountHint && (
                          <>
                            <span aria-hidden="true">&middot;</span>
                            <span className="font-semibold text-amber-700">{ep.amountHint}</span>
                          </>
                        )}
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono">{ep.occurredAt.slice(0, 10)}</span>
                        <span aria-hidden="true">&middot;</span>
                        <span className="font-mono text-slate-400">{ep.id}</span>
                      </div>
                      <div className="text-sm text-slate-800">{ep.summary}</div>
                    </div>
                    <button
                      type="button"
                      onClick={() => handleResolveEpisode(ep.id)}
                      disabled={resolvingEpisodeId === ep.id}
                      className="px-3 py-1.5 text-xs font-medium bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-50 cursor-pointer shrink-0 whitespace-nowrap"
                    >
                      {resolvingEpisodeId === ep.id ? 'Resolving...' : 'Mark Resolved'}
                    </button>
                  </div>
                ))}
              </div>
            )}
          </section>

          {/* Per-Contact Temporal Facts Explorer */}
          <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="px-6 py-4 border-b border-slate-200 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-semibold text-slate-900">Contact Bi-Temporal Facts &amp; Timeline</h2>
                <p className="text-xs text-slate-600">
                  Shows latest valid facts (city, workplace, preferred call time) with outdated values automatically invalidated.
                </p>
              </div>
              <div className="relative">
                <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={contactSearch}
                  onChange={(e) => setContactSearch(e.target.value)}
                  placeholder="Filter by contact or fact..."
                  className="pl-8 pr-3 py-1.5 text-xs bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-emerald-600/20"
                />
              </div>
            </div>

            {filteredContacts.length === 0 ? (
              <div className="p-6 text-sm text-slate-500">No tracked contact facts matched.</div>
            ) : (
              <div className="divide-y divide-slate-200">
                {filteredContacts.map((c) => (
                  <div key={c.chatId} className="p-5 space-y-2.5">
                    <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                      <div className="flex items-center gap-2">
                        <span className="text-sm font-semibold text-slate-900">{c.contactName}</span>
                        <span className="font-mono text-slate-500">{c.contactJid}</span>
                      </div>
                      <span className="text-slate-500 font-mono">
                        {c.activeFacts.length} active facts &middot; {c.supersededFactsCount} updated &middot; {c.openEpisodesCount} open episodes
                      </span>
                    </div>

                    {c.activeFacts.length > 0 && (
                      <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-2">
                        {c.activeFacts.map((f) => (
                          <div key={f.id} className="px-3 py-2 rounded-lg bg-slate-50 border border-slate-200 text-xs">
                            <span className="font-semibold text-slate-700">{f.factKey}: </span>
                            <span className="text-slate-900">{f.factValue}</span>
                            <span className="ml-1.5 text-slate-400 font-mono">({f.confidence}%)</span>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </section>
        </div>
      )}

      {activeTab === 'learning' && (
        <div className="space-y-6">
          {/* Style Learning KPI Strip */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 border border-slate-200 bg-white rounded-xl divide-y sm:divide-y-0 sm:divide-x divide-slate-200">
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Observed Owner Replies</div>
              <div className="mt-1 text-lg font-semibold font-mono text-slate-900">
                {learning?.globalVoice?.observedMessages ?? 0}
              </div>
              <div className="mt-1 text-xs text-slate-500">
                Avg {learning?.globalVoice?.avgWordsPerReply ?? 0} words/reply
              </div>
            </div>
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Contact Persona Cards</div>
              <div className="mt-1 text-lg font-semibold font-mono text-slate-900">
                {learning?.learnedContactsCount ?? 0}
              </div>
              <div className="mt-1 text-xs text-slate-500">
                {learning?.correctionsCount ?? 0} Do/Don&apos;t correction rules
              </div>
            </div>
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Decision Confidence KPI</div>
              <div className="mt-1 text-lg font-semibold font-mono text-emerald-700">
                {learning?.metrics?.avgConfidence ?? 0}%
              </div>
              <div className="mt-1 text-xs text-slate-500">
                Override rate: {learning?.metrics?.overrideRatePct ?? 0}% &middot; Avg {learning?.metrics?.avgLatencyMs ?? 0}ms
              </div>
            </div>
            <div className="p-5">
              <div className="text-xs font-medium text-slate-500">Safety Guards Triggered</div>
              <div className="mt-1 text-lg font-semibold font-mono text-slate-900">
                {learning?.metrics?.escalationsTriggered ?? 0} escalations
              </div>
              <div className="mt-1 text-xs text-slate-500">
                {learning?.metrics?.duplicateActionsBlocked ?? 0} duplicate actions blocked
              </div>
            </div>
          </div>

          {/* Coaching Forms */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
            <form onSubmit={handleSaveCorrectionRule} className="bg-white border border-slate-200 rounded-xl p-6 space-y-3">
              <h2 className="text-base font-semibold text-slate-900">Teach Global Style / Correction Rule</h2>
              <p className="text-xs text-slate-600">
                Same as writing &quot;শেখো: ছোট করে উত্তর দিবা&quot; in Self-Chat.
              </p>
              <div className="flex gap-2">
                <input
                  type="text"
                  value={ruleText}
                  onChange={(e) => setRuleText(e.target.value)}
                  placeholder="e.g. Never say sir to close friends, keep replies under 2 lines"
                  className="flex-1 px-3 py-2 text-xs bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-emerald-600/20"
                />
                <button
                  type="submit"
                  disabled={savingRule || !ruleText.trim()}
                  className="px-4 py-2 text-xs font-medium bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-50 cursor-pointer whitespace-nowrap"
                >
                  {savingRule ? 'Saving...' : 'Teach Rule'}
                </button>
              </div>
              {learning?.recentCorrections && learning.recentCorrections.length > 0 && (
                <div className="pt-2 space-y-1.5">
                  <div className="text-xs font-medium text-slate-500">Recent Learned Rules:</div>
                  {learning.recentCorrections.slice(0, 5).map((r) => (
                    <div key={r.id} className="text-xs bg-slate-50 border border-slate-200 rounded-lg px-3 py-2 text-slate-700">
                      <span className="font-mono text-emerald-700 mr-1.5">[{r.source}]</span>
                      {r.preferredStyle}
                    </div>
                  ))}
                </div>
              )}
            </form>

            <form onSubmit={handleSaveContactPronoun} className="bg-white border border-slate-200 rounded-xl p-6 space-y-3">
              <h2 className="text-base font-semibold text-slate-900">Contact Pronoun Register Override (তুই / তুমি / আপনি)</h2>
              <p className="text-xs text-slate-600">
                Lock how WaNexus addresses a specific person (isolated per contact so tones never bleed).
              </p>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <input
                  type="text"
                  value={personaJid}
                  onChange={(e) => setPersonaJid(e.target.value)}
                  placeholder="Phone or JID (88017...)"
                  className="px-3 py-2 text-xs font-mono bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-emerald-600/20"
                />
                <input
                  type="text"
                  value={personaName}
                  onChange={(e) => setPersonaName(e.target.value)}
                  placeholder="Name (optional)"
                  className="px-3 py-2 text-xs bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-emerald-600/20"
                />
                <select
                  value={personaPronoun}
                  onChange={(e) => setPersonaPronoun(e.target.value as 'tui' | 'tumi' | 'apni')}
                  className="px-3 py-2 text-xs bg-white border border-slate-200 rounded-lg text-slate-700"
                >
                  <option value="tui">তুই (Close Friend)</option>
                  <option value="tumi">তুমি (Warm / Casual)</option>
                  <option value="apni">আপনি (Respectful / Client)</option>
                </select>
              </div>
              <button
                type="submit"
                disabled={savingPersona || !personaJid.trim()}
                className="px-4 py-2 text-xs font-medium bg-slate-900 text-white rounded-lg hover:bg-slate-800 disabled:opacity-50 cursor-pointer"
              >
                {savingPersona ? 'Saving...' : 'Save Contact Pronoun'}
              </button>
            </form>
          </div>

          {/* Masked Decision Audit Log Table */}
          <section className="bg-white border border-slate-200 rounded-xl overflow-hidden">
            <div className="px-6 py-4 border-b border-slate-200 flex items-center justify-between gap-4">
              <div>
                <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
                  <ShieldAlert className="w-4 h-4 text-emerald-600" />
                  Masked Decision Audit Log ({audits.length})
                </h2>
                <p className="text-xs text-slate-600">
                  Traceability for every automated decision: state transitions, SLA priority, confidence, pronoun register, and escalation outcome.
                </p>
              </div>
            </div>

            {audits.length === 0 ? (
              <div className="p-6 text-sm text-slate-500">No decision audits recorded yet.</div>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse text-xs">
                  <thead>
                    <tr className="border-b border-slate-200 bg-slate-50 text-slate-600">
                      <th className="py-2.5 px-4 font-semibold">Time</th>
                      <th className="py-2.5 px-4 font-semibold">Channel / Target</th>
                      <th className="py-2.5 px-4 font-semibold">Provider</th>
                      <th className="py-2.5 px-4 font-semibold">State</th>
                      <th className="py-2.5 px-4 font-semibold">Conf / SLA</th>
                      <th className="py-2.5 px-4 font-semibold">Pronoun</th>
                      <th className="py-2.5 px-4 font-semibold">Outcome</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-200">
                    {audits.map((a) => (
                      <tr key={a.id} className="hover:bg-slate-50">
                        <td className="py-2.5 px-4 font-mono text-slate-500 whitespace-nowrap">
                          {new Date(a.timestamp).toLocaleTimeString()}
                        </td>
                        <td className="py-2.5 px-4">
                          <span className="font-mono text-slate-500 mr-1.5">[{a.channel}]</span>
                          <span className="font-medium text-slate-900">{a.label}</span>
                        </td>
                        <td className="py-2.5 px-4 font-mono text-slate-600">
                          {a.providerUsed} ({a.latencyMs}ms)
                        </td>
                        <td className="py-2.5 px-4 font-mono text-slate-600">
                          {a.stateBefore} &rarr; {a.stateAfter}
                        </td>
                        <td className="py-2.5 px-4 font-mono tabular-nums">
                          {a.confidenceScore}% / {a.slaScore}
                        </td>
                        <td className="py-2.5 px-4 text-slate-700">{a.pronounApplied}</td>
                        <td className="py-2.5 px-4 font-medium text-slate-900">{a.outcome}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
