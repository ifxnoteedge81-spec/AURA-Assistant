import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ArrowLeft,
  BarChart3,
  Check,
  CloudDownload,
  Copy,
  Download,
  ExternalLink,
  FileJson,
  FileSpreadsheet,
  FileText,
  Filter,
  Link2,
  Loader2,
  MessageSquare,
  Phone,
  RefreshCw,
  ScanSearch,
  Search,
  Sparkles,
  User,
  Users,
  Users2,
} from 'lucide-react';
import { authFetch } from '../lib/api';
import type {
  GlobalScanSearchHit,
  ScannedChatBoxKind,
  ScannedChatReportResponse,
  ScannedChatsListResponse,
  ScannedChatSummaryItem,
  ScannedMediaKind,
} from '../types';

type DetailTab = 'conversation' | 'pairwise' | 'stats' | 'extracted';
type SortMode = 'messages' | 'latest' | 'name';

const MEDIA_BADGE_MAP: Record<ScannedMediaKind, { label: string; className: string }> = {
  text: { label: 'Text', className: 'bg-slate-100 text-slate-600' },
  photo: { label: 'Photo', className: 'bg-sky-50 text-sky-700' },
  video: { label: 'Video', className: 'bg-violet-50 text-violet-700' },
  voice: { label: 'Voice', className: 'bg-amber-50 text-amber-700' },
  sticker: { label: 'Sticker', className: 'bg-pink-50 text-pink-700' },
  document: { label: 'Doc', className: 'bg-orange-50 text-orange-700' },
  link: { label: 'Link', className: 'bg-emerald-50 text-emerald-700' },
  reaction: { label: 'React', className: 'bg-rose-50 text-rose-700' },
};

function formatCompactDate(iso: string | null): string {
  if (!iso) return '—';
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms)) return '—';
  try {
    return new Intl.DateTimeFormat('en-GB', {
      timeZone: 'Asia/Dhaka',
      month: 'short',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hour12: true,
    }).format(new Date(ms));
  } catch {
    return iso.slice(0, 16);
  }
}

export function ChatScannerPanel() {
  const [listData, setListData] = useState<ScannedChatsListResponse | null>(null);
  const [loadingList, setLoadingList] = useState(true);
  const [scanningAll, setScanningAll] = useState(false);
  const [listError, setListError] = useState<string | null>(null);
  const [statusBanner, setStatusBanner] = useState<string | null>(null);

  // List filters
  const [kindFilter, setKindFilter] = useState<'all' | ScannedChatBoxKind>('all');
  const [listQuery, setListQuery] = useState('');
  const [sortMode, setSortMode] = useState<SortMode>('messages');

  // Global cross-chat search
  const [globalQuery, setGlobalQuery] = useState('');
  const [globalHits, setGlobalHits] = useState<GlobalScanSearchHit[] | null>(null);
  const [globalTotalHits, setGlobalTotalHits] = useState(0);
  const [searchingGlobal, setSearchingGlobal] = useState(false);

  // Selected chat & detail report
  const [selectedChatId, setSelectedChatId] = useState<string | null>(null);
  const [report, setReport] = useState<ScannedChatReportResponse | null>(null);
  const [loadingReport, setLoadingReport] = useState(false);
  const [detailTab, setDetailTab] = useState<DetailTab>('conversation');
  const [mobileShowDetail, setMobileShowDetail] = useState(false);

  // Report filters
  const [msgQuery, setMsgQuery] = useState('');
  const [mediaFilter, setMediaFilter] = useState<'all' | ScannedMediaKind>('all');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [speakerA, setSpeakerA] = useState('');
  const [speakerB, setSpeakerB] = useState('');

  // Actions
  const [pullingWa, setPullingWa] = useState(false);
  const [exportingFmt, setExportingFmt] = useState<string | null>(null);
  const [copiedTranscript, setCopiedTranscript] = useState(false);
  const [aiSummary, setAiSummary] = useState<{ text: string; provider: string; count: number } | null>(null);
  const [loadingAiSummary, setLoadingAiSummary] = useState(false);

  const loadChatsList = useCallback(async () => {
    setLoadingList(true);
    setListError(null);
    try {
      const res = await authFetch('/api/scanner/chats');
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setListError(data.error || 'Could not load chat boxes.');
        return;
      }
      setListData(data as ScannedChatsListResponse);
    } catch (err) {
      setListError((err as Error).message || 'Could not load chat boxes.');
    } finally {
      setLoadingList(false);
    }
  }, []);

  useEffect(() => {
    void loadChatsList();
  }, [loadChatsList]);

  const loadChatReport = useCallback(
    async (
      chatId: string,
      opts?: {
        q?: string;
        mediaKind?: 'all' | ScannedMediaKind;
        fromDate?: string;
        toDate?: string;
        speakerA?: string;
        speakerB?: string;
      }
    ) => {
      setLoadingReport(true);
      setListError(null);
      try {
        const params = new URLSearchParams();
        if (opts?.q?.trim()) params.set('q', opts.q.trim());
        if (opts?.mediaKind && opts.mediaKind !== 'all') params.set('mediaKind', opts.mediaKind);
        if (opts?.fromDate) params.set('fromDate', opts.fromDate);
        if (opts?.toDate) params.set('toDate', opts.toDate);
        if (opts?.speakerA?.trim()) params.set('speakerA', opts.speakerA.trim());
        if (opts?.speakerB?.trim()) params.set('speakerB', opts.speakerB.trim());
        params.set('limit', '1500');
        const qs = params.toString();
        const res = await authFetch(`/api/scanner/chat/${encodeURIComponent(chatId)}?${qs}`);
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          setListError(data.error || 'Could not scan selected chat box.');
          return;
        }
        setReport(data as ScannedChatReportResponse);
      } catch (err) {
        setListError((err as Error).message || 'Could not scan selected chat box.');
      } finally {
        setLoadingReport(false);
      }
    },
    []
  );

  const openChat = useCallback(
    (chatId: string, initialQuery = '') => {
      setSelectedChatId(chatId);
      setMobileShowDetail(true);
      setAiSummary(null);
      setSpeakerA('');
      setSpeakerB('');
      setMediaFilter('all');
      setFromDate('');
      setToDate('');
      setMsgQuery(initialQuery);
      setDetailTab('conversation');
      void loadChatReport(chatId, { q: initialQuery });
    },
    [loadChatReport]
  );

  async function handleScanAll() {
    setScanningAll(true);
    setStatusBanner(null);
    setListError(null);
    try {
      const res = await authFetch('/api/scanner/scan-all', { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setListError(data.error || 'Scan failed.');
        return;
      }
      setStatusBanner(
        `স্ক্যান সম্পন্ন: ${data.scannedChatBoxes ?? 0}টি চ্যাট বক্স, ${data.totalMessagesIndexed ?? 0}টি মেসেজ, ${data.contactsCount ?? 0}টি কন্টাক্ট ও ${data.groupsCount ?? 0}টি গ্রুপ সিঙ্ক হয়েছে।`
      );
      await loadChatsList();
      if (selectedChatId) {
        await loadChatReport(selectedChatId, { q: msgQuery, mediaKind: mediaFilter, fromDate, toDate, speakerA, speakerB });
      }
    } catch (err) {
      setListError((err as Error).message || 'Scan failed.');
    } finally {
      setScanningAll(false);
    }
  }

  async function handleGlobalSearch(e: React.FormEvent) {
    e.preventDefault();
    const q = globalQuery.trim();
    if (q.length < 2) {
      setGlobalHits(null);
      return;
    }
    setSearchingGlobal(true);
    setListError(null);
    try {
      const res = await authFetch(`/api/scanner/search?q=${encodeURIComponent(q)}&limit=100`);
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setListError(data.error || 'Global search failed.');
        return;
      }
      setGlobalHits(Array.isArray(data.hits) ? data.hits : []);
      setGlobalTotalHits(Number(data.totalHits || 0));
    } catch (err) {
      setListError((err as Error).message || 'Global search failed.');
    } finally {
      setSearchingGlobal(false);
    }
  }

  async function handleApplyDetailFilters(nextSpeakerA = speakerA, nextSpeakerB = speakerB) {
    if (!selectedChatId) return;
    await loadChatReport(selectedChatId, {
      q: msgQuery,
      mediaKind: mediaFilter,
      fromDate,
      toDate,
      speakerA: nextSpeakerA,
      speakerB: nextSpeakerB,
    });
  }

  async function handlePullDeeperWhatsapp() {
    if (!selectedChatId) return;
    setPullingWa(true);
    setStatusBanner(null);
    setListError(null);
    try {
      const res = await authFetch(`/api/scanner/chat/${encodeURIComponent(selectedChatId)}/pull-whatsapp`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ count: 50 }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setListError(data.error || 'Could not pull older WhatsApp messages.');
        return;
      }
      setStatusBanner(data.message || 'History pull requested.');
      await loadChatsList();
      await loadChatReport(selectedChatId, { q: msgQuery, mediaKind: mediaFilter, fromDate, toDate, speakerA, speakerB });
    } catch (err) {
      setListError((err as Error).message || 'Could not pull older WhatsApp messages.');
    } finally {
      setPullingWa(false);
    }
  }

  async function handleExport(format: 'txt' | 'csv' | 'json') {
    if (!selectedChatId) return;
    setExportingFmt(format);
    setListError(null);
    try {
      const params = new URLSearchParams({ format });
      if (msgQuery.trim()) params.set('q', msgQuery.trim());
      if (speakerA.trim()) params.set('speakerA', speakerA.trim());
      if (speakerB.trim()) params.set('speakerB', speakerB.trim());
      if (fromDate) params.set('fromDate', fromDate);
      if (toDate) params.set('toDate', toDate);
      const res = await authFetch(`/api/scanner/chat/${encodeURIComponent(selectedChatId)}/export?${params.toString()}`);
      if (!res.ok) {
        const d = await res.json().catch(() => ({}));
        setListError(d.error || 'Export failed.');
        return;
      }
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      const safe = (report?.name || selectedChatId).replace(/[^a-zA-Z0-9_-]+/g, '_').slice(0, 32) || 'chat';
      a.href = url;
      a.download = `wanexus-${safe}.${format}`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      setStatusBanner(`Exported ${format.toUpperCase()} (${report?.totalMessagesFiltered ?? 0} messages).`);
    } catch (err) {
      setListError((err as Error).message || 'Export failed.');
    } finally {
      setExportingFmt(null);
    }
  }

  async function handleCopyTranscript() {
    if (!report) return;
    const text = report.messages
      .map((m) => `[${m.dhakaTime}] ${m.speaker}: ${m.text}`)
      .join('\n');
    try {
      await navigator.clipboard.writeText(text);
      setCopiedTranscript(true);
      setTimeout(() => setCopiedTranscript(false), 1800);
    } catch {
      setListError('Could not copy to clipboard.');
    }
  }

  async function handleRunAiSummary() {
    if (!selectedChatId) return;
    setLoadingAiSummary(true);
    setListError(null);
    try {
      const res = await authFetch(`/api/scanner/chat/${encodeURIComponent(selectedChatId)}/ai-summary`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ speakerA, speakerB }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        setListError(data.error || 'AI summary unavailable right now.');
        return;
      }
      setAiSummary({
        text: String(data.summary || ''),
        provider: String(data.providerUsed || 'ai'),
        count: Number(data.messagesAnalyzed || 0),
      });
    } catch (err) {
      setListError((err as Error).message || 'AI summary failed.');
    } finally {
      setLoadingAiSummary(false);
    }
  }

  const filteredChats = useMemo(() => {
    const raw = listData?.chats || [];
    const q = listQuery.trim().toLowerCase();
    const out = raw.filter((c) => {
      if (kindFilter !== 'all' && c.kind !== kindFilter) return false;
      if (!q) return true;
      return (
        c.name.toLowerCase().includes(q) ||
        c.phone.toLowerCase().includes(q) ||
        c.lastMessagePreview.toLowerCase().includes(q) ||
        c.contactJid.toLowerCase().includes(q)
      );
    });
    out.sort((a, b) => {
      if (sortMode === 'name') return a.name.localeCompare(b.name);
      if (sortMode === 'latest') {
        return (b.lastMessageAt ? Date.parse(b.lastMessageAt) : 0) - (a.lastMessageAt ? Date.parse(a.lastMessageAt) : 0);
      }
      return b.totalMessages - a.totalMessages;
    });
    return out;
  }, [listData, kindFilter, listQuery, sortMode]);

  const maxDailyCount = useMemo(() => {
    if (!report?.dailyActivity?.length) return 1;
    return Math.max(1, ...report.dailyActivity.map((d) => d.count));
  }, [report]);

  function handleSpeakerChipClick(name: string) {
    if (speakerA === name) {
      setSpeakerA('');
      void handleApplyDetailFilters('', speakerB);
      return;
    }
    if (speakerB === name) {
      setSpeakerB('');
      void handleApplyDetailFilters(speakerA, '');
      return;
    }
    if (!speakerA) {
      setSpeakerA(name);
      void handleApplyDetailFilters(name, speakerB);
    } else {
      setSpeakerB(name);
      void handleApplyDetailFilters(speakerA, name);
    }
  }

  const kindBadge = (item: Pick<ScannedChatSummaryItem, 'kind'>) => {
    if (item.kind === 'group') {
      return (
        <span className="inline-flex items-center gap-1 px-1.5 py-0.5 text-[10px] font-medium rounded bg-indigo-50 text-indigo-700">
          <Users className="w-2.5 h-2.5" /> Group
        </span>
      );
    }
    if (item.kind === 'self') {
      return (
        <span className="inline-flex items-center gap-1 px-1.5 py-0.5 text-[10px] font-medium rounded bg-amber-50 text-amber-700">
          <Sparkles className="w-2.5 h-2.5" /> Self
        </span>
      );
    }
    return (
      <span className="inline-flex items-center gap-1 px-1.5 py-0.5 text-[10px] font-medium rounded bg-emerald-50 text-emerald-700">
        <User className="w-2.5 h-2.5" /> Private
      </span>
    );
  };

  return (
    <div className="space-y-5">
      {/* KPI Overview Strip */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
        <div className="bg-white border border-slate-200 rounded-xl p-4">
          <div className="text-[11px] font-medium text-slate-500">Total Chat Boxes</div>
          <div className="text-2xl font-bold text-slate-900 mt-1 tabular-nums">
            {listData?.totals.totalChats ?? '—'}
          </div>
          <div className="text-[11px] text-slate-500 mt-0.5">
            {listData?.connected ? 'WhatsApp Live' : 'Local & Cloud Archive'}
          </div>
        </div>
        <div className="bg-white border border-slate-200 rounded-xl p-4">
          <div className="text-[11px] font-medium text-slate-500">Private DMs</div>
          <div className="text-2xl font-bold text-emerald-700 mt-1 tabular-nums">
            {listData?.totals.privateChats ?? '—'}
          </div>
          <div className="text-[11px] text-slate-500 mt-0.5">1-on-1 conversations</div>
        </div>
        <div className="bg-white border border-slate-200 rounded-xl p-4">
          <div className="text-[11px] font-medium text-slate-500">Group Chats</div>
          <div className="text-2xl font-bold text-indigo-700 mt-1 tabular-nums">
            {listData?.totals.groupChats ?? '—'}
          </div>
          <div className="text-[11px] text-slate-500 mt-0.5">Pairwise filter ready</div>
        </div>
        <div className="bg-white border border-slate-200 rounded-xl p-4">
          <div className="text-[11px] font-medium text-slate-500">Messages Indexed</div>
          <div className="text-2xl font-bold text-slate-900 mt-1 tabular-nums">
            {(listData?.totals.totalMessages ?? 0).toLocaleString()}
          </div>
          <div className="text-[11px] text-slate-500 mt-0.5">
            {listData?.anchorsCount ?? 0} deep-sync anchors
          </div>
        </div>
      </div>

      {/* Action & Global Cross-Chat Search Bar */}
      <div className="bg-white border border-slate-200 rounded-xl p-4 space-y-3">
        <div className="flex flex-col md:flex-row gap-3 md:items-center md:justify-between">
          <div>
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <ScanSearch className="w-4 h-4 text-emerald-600" />
              Chat Box Deep Scanner (সব প্রাইভেট ও গ্রুপ চ্যাট স্ক্যানার)
            </h2>
            <p className="text-xs text-slate-500 mt-0.5">
              কোনো চ্যাট বক্সে কতগুলো মেসেজ আছে, কে কী বলেছে, দুইজনের মধ্যে কী কথা হয়েছে সবকিছু ০ টোকেনে বের ও এক্সপোর্ট করুন।
            </p>
          </div>
          <button
            type="button"
            onClick={() => void handleScanAll()}
            disabled={scanningAll}
            className="inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold bg-emerald-600 text-white hover:bg-emerald-700 disabled:opacity-60 whitespace-nowrap shrink-0 cursor-pointer"
          >
            {scanningAll ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
            {scanningAll ? 'Scanning...' : 'Scan All Chats'}
          </button>
        </div>

        <form onSubmit={(e) => void handleGlobalSearch(e)} className="flex gap-2">
          <div className="relative flex-1">
            <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={globalQuery}
              onChange={(e) => setGlobalQuery(e.target.value)}
              placeholder="সব চ্যাট বক্সে একসাথে খুঁজুন (নাম, নম্বর, টাকা, শব্দ বা বিষয়)..."
              className="w-full pl-9 pr-3 py-2 text-xs bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-emerald-500/30 focus:border-emerald-500"
            />
          </div>
          <button
            type="submit"
            disabled={searchingGlobal}
            className="px-4 py-2 text-xs font-medium bg-slate-900 text-white rounded-lg hover:bg-slate-800 disabled:opacity-60 cursor-pointer whitespace-nowrap"
          >
            {searchingGlobal ? 'Searching...' : 'Search All'}
          </button>
          {globalHits !== null && (
            <button
              type="button"
              onClick={() => {
                setGlobalQuery('');
                setGlobalHits(null);
              }}
              className="px-3 py-2 text-xs font-medium text-slate-600 bg-slate-100 rounded-lg hover:bg-slate-200 cursor-pointer"
            >
              Clear
            </button>
          )}
        </form>

        {listError && (
          <div className="text-xs text-red-700 bg-red-50 border border-red-200 rounded-lg px-3 py-2">
            {listError}
          </div>
        )}
        {statusBanner && (
          <div className="text-xs text-emerald-800 bg-emerald-50 border border-emerald-200 rounded-lg px-3 py-2">
            {statusBanner}
          </div>
        )}

        {globalHits !== null && (
          <div className="border border-slate-200 rounded-lg overflow-hidden">
            <div className="bg-slate-50 px-3 py-2 text-[11px] font-medium text-slate-600 flex items-center justify-between">
              <span>Global search results for “{globalQuery}”</span>
              <span className="tabular-nums">{globalTotalHits} hit(s)</span>
            </div>
            {globalHits.length === 0 ? (
              <div className="p-4 text-xs text-slate-500 text-center">কোনো চ্যাট বক্সে মিল পাওয়া যায়নি।</div>
            ) : (
              <div className="max-h-60 overflow-y-auto divide-y divide-slate-100">
                {globalHits.map((hit, idx) => (
                  <button
                    key={`${hit.chatId}-${idx}`}
                    type="button"
                    onClick={() => openChat(hit.chatId, globalQuery.trim())}
                    className="w-full text-left px-3 py-2.5 hover:bg-emerald-50/40 transition-colors cursor-pointer"
                  >
                    <div className="flex items-center justify-between gap-2 text-[11px]">
                      <div className="font-semibold text-slate-800 truncate">
                        {hit.chatName} <span className="font-normal text-slate-500">· {hit.speaker}</span>
                      </div>
                      <span className="text-slate-400 shrink-0">{hit.dhakaTime}</span>
                    </div>
                    <div className="text-xs text-slate-600 mt-0.5 line-clamp-2">{hit.text}</div>
                  </button>
                ))}
              </div>
            )}
          </div>
        )}
      </div>

      {/* Master-Detail Chat Scanner Grid */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
        {/* Left: Chat Boxes List */}
        <div
          className={`lg:col-span-4 bg-white border border-slate-200 rounded-xl overflow-hidden ${
            mobileShowDetail ? 'hidden lg:block' : 'block'
          }`}
        >
          <div className="p-3 border-b border-slate-100 space-y-2.5">
            <div className="flex items-center gap-1.5 flex-wrap">
              {(['all', 'private', 'group', 'self'] as const).map((k) => (
                <button
                  key={k}
                  type="button"
                  onClick={() => setKindFilter(k)}
                  className={`px-2.5 py-1 text-[11px] font-medium rounded-md cursor-pointer transition-colors ${
                    kindFilter === k
                      ? 'bg-slate-900 text-white'
                      : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
                  }`}
                >
                  {k === 'all' ? 'All' : k === 'private' ? 'Private' : k === 'group' ? 'Groups' : 'Self'}
                </button>
              ))}
            </div>
            <div className="flex gap-2">
              <div className="relative flex-1">
                <Search className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={listQuery}
                  onChange={(e) => setListQuery(e.target.value)}
                  placeholder="Filter chat box..."
                  className="w-full pl-8 pr-2 py-1.5 text-xs bg-slate-50 border border-slate-200 rounded-lg focus:outline-none focus:border-emerald-500"
                />
              </div>
              <select
                value={sortMode}
                onChange={(e) => setSortMode(e.target.value as SortMode)}
                className="text-[11px] bg-slate-50 border border-slate-200 rounded-lg px-2 py-1.5 text-slate-700"
              >
                <option value="messages">Most Msgs</option>
                <option value="latest">Latest</option>
                <option value="name">Name</option>
              </select>
            </div>
          </div>

          <div className="max-h-[650px] overflow-y-auto divide-y divide-slate-100">
            {loadingList ? (
              <div className="p-8 text-center text-xs text-slate-500 flex flex-col items-center gap-2">
                <Loader2 className="w-5 h-5 animate-spin text-emerald-600" />
                Loading chat boxes...
              </div>
            ) : filteredChats.length === 0 ? (
              <div className="p-8 text-center text-xs text-slate-500">
                কোনো চ্যাট বক্স পাওয়া যায়নি। WhatsApp কানেক্ট হলে বা স্ক্যান দিলে সব চ্যাট এখানে আসবে।
              </div>
            ) : (
              filteredChats.map((chat) => {
                const isSelected = selectedChatId === chat.chatId;
                return (
                  <button
                    key={chat.chatId}
                    type="button"
                    onClick={() => openChat(chat.chatId)}
                    className={`w-full text-left px-3.5 py-3 transition-colors cursor-pointer ${
                      isSelected
                        ? 'bg-emerald-50/70 border-l-2 border-l-emerald-600'
                        : 'hover:bg-slate-50 border-l-2 border-l-transparent'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <div className="text-xs font-semibold text-slate-900 truncate">{chat.name}</div>
                        <div className="flex items-center gap-1.5 mt-1 flex-wrap">
                          {kindBadge(chat)}
                          {chat.canPullDeeper && (
                            <span className="text-[10px] px-1.5 py-0.5 rounded bg-sky-50 text-sky-700 font-medium">
                              Deep Sync
                            </span>
                          )}
                        </div>
                      </div>
                      <div className="text-right shrink-0">
                        <div className="text-xs font-bold text-slate-900 tabular-nums">
                          {chat.totalMessages}
                        </div>
                        <div className="text-[10px] text-slate-400">msgs</div>
                      </div>
                    </div>
                    {chat.lastMessagePreview ? (
                      <div className="text-[11px] text-slate-500 mt-1.5 line-clamp-1">
                        <span className="font-medium text-slate-600">{chat.lastMessageSpeaker}:</span>{' '}
                        {chat.lastMessagePreview}
                      </div>
                    ) : (
                      <div className="text-[11px] text-slate-400 mt-1.5 italic">
                        No archived messages yet
                      </div>
                    )}
                    <div className="flex items-center justify-between text-[10px] text-slate-400 mt-1">
                      <span>
                        {chat.uniqueSpeakersCount} speaker{chat.uniqueSpeakersCount === 1 ? '' : 's'}
                      </span>
                      <span>{formatCompactDate(chat.lastMessageAt)}</span>
                    </div>
                  </button>
                );
              })
            )}
          </div>
        </div>

        {/* Right: Deep Scan Report Viewer */}
        <div
          className={`lg:col-span-8 bg-white border border-slate-200 rounded-xl overflow-hidden ${
            !mobileShowDetail ? 'hidden lg:block' : 'block'
          }`}
        >
          {!selectedChatId ? (
            <div className="p-12 text-center space-y-2">
              <MessageSquare className="w-8 h-8 text-slate-300 mx-auto" />
              <div className="text-sm font-semibold text-slate-700">Select a Chat Box to Inspect</div>
              <p className="text-xs text-slate-500 max-w-md mx-auto">
                বাম পাশের যেকোনো প্রাইভেট বা গ্রুপ চ্যাট সিলেক্ট করলে ভেতরের সম্পূর্ণ মেসেজ সংখ্যা, কার সাথে কী কথা হয়েছে, দুইজনের আলাদা কথোপকথন, লিংক, টাকা/নম্বর ও এক্সপোর্ট অপশন দেখাবে।
              </p>
            </div>
          ) : loadingReport && !report ? (
            <div className="p-12 text-center text-xs text-slate-500 flex flex-col items-center gap-2">
              <Loader2 className="w-6 h-6 animate-spin text-emerald-600" />
              Scanning chat box & merging local + cloud archives...
            </div>
          ) : report ? (
            <div className="flex flex-col">
              {/* Report Header */}
              <div className="p-4 border-b border-slate-100 space-y-3">
                <div className="flex items-start justify-between gap-3 flex-wrap">
                  <div className="flex items-start gap-2.5 min-w-0">
                    <button
                      type="button"
                      onClick={() => setMobileShowDetail(false)}
                      className="lg:hidden p-1.5 rounded-lg border border-slate-200 text-slate-600 hover:bg-slate-50 cursor-pointer"
                    >
                      <ArrowLeft className="w-4 h-4" />
                    </button>
                    <div className="min-w-0">
                      <div className="flex items-center gap-2 flex-wrap">
                        <h3 className="text-base font-bold text-slate-900 truncate">{report.name}</h3>
                        {kindBadge(report)}
                      </div>
                      <div className="text-[11px] text-slate-500 mt-0.5 flex items-center gap-2 flex-wrap">
                        <span>{report.phone || report.contactJid}</span>
                        <span>·</span>
                        <span className="font-semibold text-slate-700">{report.totalMessagesRaw} total msgs</span>
                        {report.sourcesUsed.length > 0 && (
                          <>
                            <span>·</span>
                            <span>Sources: {report.sourcesUsed.join(', ')}</span>
                          </>
                        )}
                      </div>
                    </div>
                  </div>

                  {/* Export & Action Buttons */}
                  <div className="flex items-center gap-1.5 flex-wrap">
                    {report.canPullDeeper && (
                      <button
                        type="button"
                        onClick={() => void handlePullDeeperWhatsapp()}
                        disabled={pullingWa}
                        className="inline-flex items-center gap-1 px-2.5 py-1.5 text-[11px] font-medium bg-sky-600 text-white rounded-lg hover:bg-sky-700 disabled:opacity-60 cursor-pointer"
                        title="Pull 50 older messages straight from WhatsApp phone"
                      >
                        {pullingWa ? <Loader2 className="w-3 h-3 animate-spin" /> : <CloudDownload className="w-3 h-3" />}
                        Pull Deeper
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => void handleRunAiSummary()}
                      disabled={loadingAiSummary || report.messages.length === 0}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 text-[11px] font-medium bg-emerald-600 text-white rounded-lg hover:bg-emerald-700 disabled:opacity-60 cursor-pointer"
                    >
                      {loadingAiSummary ? <Loader2 className="w-3 h-3 animate-spin" /> : <Sparkles className="w-3 h-3" />}
                      AI Summary
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleCopyTranscript()}
                      className="inline-flex items-center gap-1 px-2 py-1.5 text-[11px] font-medium bg-white border border-slate-200 text-slate-700 rounded-lg hover:bg-slate-50 cursor-pointer"
                    >
                      {copiedTranscript ? <Check className="w-3 h-3 text-emerald-600" /> : <Copy className="w-3 h-3" />}
                      Copy
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleExport('txt')}
                      disabled={exportingFmt !== null}
                      className="inline-flex items-center gap-1 px-2 py-1.5 text-[11px] font-medium bg-white border border-slate-200 text-slate-700 rounded-lg hover:bg-slate-50 cursor-pointer"
                    >
                      <FileText className="w-3 h-3" /> TXT
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleExport('csv')}
                      disabled={exportingFmt !== null}
                      className="inline-flex items-center gap-1 px-2 py-1.5 text-[11px] font-medium bg-white border border-slate-200 text-slate-700 rounded-lg hover:bg-slate-50 cursor-pointer"
                    >
                      <FileSpreadsheet className="w-3 h-3" /> CSV
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleExport('json')}
                      disabled={exportingFmt !== null}
                      className="inline-flex items-center gap-1 px-2 py-1.5 text-[11px] font-medium bg-white border border-slate-200 text-slate-700 rounded-lg hover:bg-slate-50 cursor-pointer"
                    >
                      <FileJson className="w-3 h-3" /> JSON
                    </button>
                  </div>
                </div>

                {/* On-demand AI Summary Box */}
                {aiSummary && (
                  <div className="bg-emerald-50/70 border border-emerald-200 rounded-lg p-3 space-y-1.5">
                    <div className="flex items-center justify-between text-[11px] font-semibold text-emerald-900">
                      <span className="flex items-center gap-1.5">
                        <Sparkles className="w-3.5 h-3.5" /> AI Executive Summary ({aiSummary.count} msgs analyzed)
                      </span>
                      <span className="text-[10px] font-normal text-emerald-700">{aiSummary.provider}</span>
                    </div>
                    <div className="text-xs text-slate-800 whitespace-pre-line leading-relaxed">
                      {aiSummary.text}
                    </div>
                  </div>
                )}

                {/* Detail Sub-Tabs */}
                <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5">
                  {[
                    { id: 'conversation' as const, label: `Conversation (${report.totalMessagesFiltered})`, icon: MessageSquare },
                    { id: 'pairwise' as const, label: 'Two-Person Filter', icon: Users2 },
                    { id: 'stats' as const, label: `Speakers & Stats (${report.bySpeaker.length})`, icon: BarChart3 },
                    { id: 'extracted' as const, label: `Links & Facts (${report.extractedLinks.length + report.cognitiveFacts.length})`, icon: Link2 },
                  ].map((tab) => {
                    const Icon = tab.icon;
                    const active = detailTab === tab.id;
                    return (
                      <button
                        key={tab.id}
                        type="button"
                        onClick={() => setDetailTab(tab.id)}
                        className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap cursor-pointer ${
                          active ? 'bg-slate-900 text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
                        }`}
                      >
                        <Icon className="w-3.5 h-3.5" />
                        {tab.label}
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Tab 1 & Tab 2 share filter + message viewer */}
              {(detailTab === 'conversation' || detailTab === 'pairwise') && (
                <div className="p-4 space-y-3">
                  {/* Two-Person Pairwise Selector */}
                  {detailTab === 'pairwise' && (
                    <div className="bg-slate-50 border border-slate-200 rounded-xl p-3.5 space-y-3">
                      <div>
                        <div className="text-xs font-semibold text-slate-900">
                          দুইজনের মধ্যে কী কী কথা হয়েছে আলাদা করুন (Two-Person Conversation Filter)
                        </div>
                        <p className="text-[11px] text-slate-500 mt-0.5">
                          নিচ থেকে যেকোনো ২ জন স্পিকার সিলেক্ট করুন (গ্রুপ বা প্রাইভেট চ্যাটে)—শুধু তাদের দুজনের কথোপকথন দেখাবে ও এক্সপোর্ট করা যাবে।
                        </p>
                      </div>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                        <div>
                          <label className="block text-[10px] font-semibold text-slate-500 uppercase mb-1">Person A</label>
                          <select
                            value={speakerA}
                            onChange={(e) => {
                              const next = e.target.value;
                              setSpeakerA(next);
                              void handleApplyDetailFilters(next, speakerB);
                            }}
                            className="w-full px-2.5 py-1.5 text-xs bg-white border border-slate-200 rounded-lg"
                          >
                            <option value="">-- Any Speaker --</option>
                            {report.allSpeakers.map((sp) => (
                              <option key={`a-${sp}`} value={sp}>{sp}</option>
                            ))}
                          </select>
                        </div>
                        <div>
                          <label className="block text-[10px] font-semibold text-slate-500 uppercase mb-1">Person B</label>
                          <select
                            value={speakerB}
                            onChange={(e) => {
                              const next = e.target.value;
                              setSpeakerB(next);
                              void handleApplyDetailFilters(speakerA, next);
                            }}
                            className="w-full px-2.5 py-1.5 text-xs bg-white border border-slate-200 rounded-lg"
                          >
                            <option value="">-- Any Speaker --</option>
                            {report.allSpeakers.map((sp) => (
                              <option key={`b-${sp}`} value={sp}>{sp}</option>
                            ))}
                          </select>
                        </div>
                      </div>
                      <div className="flex flex-wrap gap-1.5">
                        {report.bySpeaker.slice(0, 14).map((sp) => {
                          const isA = speakerA === sp.name;
                          const isB = speakerB === sp.name;
                          return (
                            <button
                              key={sp.name}
                              type="button"
                              onClick={() => handleSpeakerChipClick(sp.name)}
                              className={`px-2 py-1 text-[11px] rounded-md border cursor-pointer transition-colors ${
                                isA
                                  ? 'bg-emerald-600 text-white border-emerald-600'
                                  : isB
                                    ? 'bg-indigo-600 text-white border-indigo-600'
                                    : 'bg-white text-slate-700 border-slate-200 hover:bg-slate-100'
                              }`}
                            >
                              {isA ? 'A: ' : isB ? 'B: ' : ''}
                              {sp.name} ({sp.count})
                            </button>
                          );
                        })}
                        {(speakerA || speakerB) && (
                          <button
                            type="button"
                            onClick={() => {
                              setSpeakerA('');
                              setSpeakerB('');
                              void handleApplyDetailFilters('', '');
                            }}
                            className="px-2 py-1 text-[11px] rounded-md bg-rose-50 text-rose-700 hover:bg-rose-100 cursor-pointer"
                          >
                            Reset Pair
                          </button>
                        )}
                      </div>
                      {report.pairwise && (
                        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 pt-1">
                          <div className="bg-white border border-emerald-200 rounded-lg p-2">
                            <div className="text-[10px] text-emerald-700 truncate">{report.pairwise.speakerA || 'Person A'}</div>
                            <div className="text-sm font-bold text-slate-900 tabular-nums">{report.pairwise.speakerACount} msgs</div>
                          </div>
                          <div className="bg-white border border-indigo-200 rounded-lg p-2">
                            <div className="text-[10px] text-indigo-700 truncate">{report.pairwise.speakerB || 'Person B'}</div>
                            <div className="text-sm font-bold text-slate-900 tabular-nums">{report.pairwise.speakerBCount} msgs</div>
                          </div>
                          <div className="bg-white border border-slate-200 rounded-lg p-2">
                            <div className="text-[10px] text-slate-500">Matched Turns</div>
                            <div className="text-sm font-bold text-slate-900 tabular-nums">{report.pairwise.totalMatched}</div>
                          </div>
                          <div className="bg-white border border-slate-200 rounded-lg p-2">
                            <div className="text-[10px] text-slate-500">Back-and-Forth</div>
                            <div className="text-sm font-bold text-slate-900 tabular-nums">{report.pairwise.backAndForthTurns}</div>
                          </div>
                        </div>
                      )}
                    </div>
                  )}

                  {/* In-chat filter bar */}
                  <div className="flex flex-col sm:flex-row gap-2">
                    <div className="relative flex-1">
                      <Filter className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2" />
                      <input
                        type="text"
                        value={msgQuery}
                        onChange={(e) => setMsgQuery(e.target.value)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') void handleApplyDetailFilters();
                        }}
                        placeholder="এই চ্যাটের ভেতরে শব্দ খুঁজুন..."
                        className="w-full pl-8 pr-2.5 py-1.5 text-xs bg-slate-50 border border-slate-200 rounded-lg"
                      />
                    </div>
                    <select
                      value={mediaFilter}
                      onChange={(e) => {
                        const val = e.target.value as 'all' | ScannedMediaKind;
                        setMediaFilter(val);
                        if (selectedChatId) {
                          void loadChatReport(selectedChatId, { q: msgQuery, mediaKind: val, fromDate, toDate, speakerA, speakerB });
                        }
                      }}
                      className="text-xs bg-slate-50 border border-slate-200 rounded-lg px-2 py-1.5"
                    >
                      <option value="all">All Types</option>
                      <option value="text">Text</option>
                      <option value="photo">Photo</option>
                      <option value="video">Video</option>
                      <option value="voice">Voice</option>
                      <option value="sticker">Sticker</option>
                      <option value="document">Document</option>
                      <option value="link">Links</option>
                    </select>
                    <input
                      type="date"
                      value={fromDate}
                      onChange={(e) => setFromDate(e.target.value)}
                      className="text-xs bg-slate-50 border border-slate-200 rounded-lg px-2 py-1.5"
                      title="From Date"
                    />
                    <input
                      type="date"
                      value={toDate}
                      onChange={(e) => setToDate(e.target.value)}
                      className="text-xs bg-slate-50 border border-slate-200 rounded-lg px-2 py-1.5"
                      title="To Date"
                    />
                    <button
                      type="button"
                      onClick={() => void handleApplyDetailFilters()}
                      className="px-3 py-1.5 text-xs font-medium bg-slate-900 text-white rounded-lg hover:bg-slate-800 cursor-pointer whitespace-nowrap"
                    >
                      Apply
                    </button>
                  </div>

                  {/* Conversation Bubbles */}
                  <div className="bg-slate-50 border border-slate-200 rounded-xl p-3 max-h-[540px] overflow-y-auto space-y-2.5">
                    {loadingReport ? (
                      <div className="py-10 text-center text-xs text-slate-500 flex items-center justify-center gap-2">
                        <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Refreshing messages...
                      </div>
                    ) : report.messages.length === 0 ? (
                      <div className="py-10 text-center text-xs text-slate-500">
                        এই ফিল্টারে কোনো মেসেজ পাওয়া যায়নি।
                      </div>
                    ) : (
                      <>
                        {report.truncated && (
                          <div className="text-[11px] text-amber-800 bg-amber-50 border border-amber-200 rounded-lg px-3 py-1.5 text-center">
                            সর্বশেষ {report.messages.length}টি মেসেজ দেখানো হচ্ছে (মোট {report.totalMessagesFiltered})। সব ডাউনলোড করতে TXT/CSV/JSON Export চাপুন।
                          </div>
                        )}
                        {report.messages.map((m) => {
                          const isOwner = m.role === 'owner';
                          const isAi = m.role === 'assistant';
                          const isPairA = speakerA && m.speaker === speakerA;
                          const isPairB = speakerB && m.speaker === speakerB;
                          const badge = MEDIA_BADGE_MAP[m.mediaKind];
                          return (
                            <div
                              key={m.id}
                              className={`flex flex-col ${isOwner ? 'items-end' : 'items-start'}`}
                            >
                              <div
                                className={`max-w-[88%] rounded-xl px-3 py-2 border text-xs shadow-[0_1px_1px_rgba(0,0,0,0.02)] ${
                                  isPairA
                                    ? 'bg-emerald-50 border-emerald-300'
                                    : isPairB
                                      ? 'bg-indigo-50 border-indigo-300'
                                      : isOwner
                                        ? 'bg-emerald-600 text-white border-emerald-600'
                                        : isAi
                                          ? 'bg-slate-800 text-white border-slate-800'
                                          : 'bg-white text-slate-800 border-slate-200'
                                }`}
                              >
                                <div className="flex items-center justify-between gap-3 mb-0.5 text-[10px]">
                                  <span
                                    className={`font-semibold ${
                                      isPairA
                                        ? 'text-emerald-800'
                                        : isPairB
                                          ? 'text-indigo-800'
                                          : isOwner
                                            ? 'text-emerald-100'
                                            : isAi
                                              ? 'text-slate-300'
                                              : 'text-slate-500'
                                    }`}
                                  >
                                    {m.speaker}
                                  </span>
                                  {m.mediaKind !== 'text' && (
                                    <span
                                      className={`px-1.5 py-0.2 rounded text-[9px] font-medium ${
                                        isOwner || isAi
                                          ? 'bg-white/20 text-white'
                                          : badge.className
                                      }`}
                                    >
                                      {badge.label}
                                    </span>
                                  )}
                                </div>
                                <div className="whitespace-pre-wrap break-words leading-relaxed">{m.text}</div>
                                <div
                                  className={`text-[9px] mt-1 text-right ${
                                    isPairA || isPairB
                                      ? 'text-slate-500'
                                      : isOwner
                                        ? 'text-emerald-100/80'
                                        : isAi
                                          ? 'text-slate-400'
                                          : 'text-slate-400'
                                  }`}
                                >
                                  {m.dhakaTime} · {m.source}
                                </div>
                              </div>
                            </div>
                          );
                        })}
                      </>
                    )}
                  </div>
                </div>
              )}

              {/* Tab 3: Speakers & Stats */}
              {detailTab === 'stats' && (
                <div className="p-4 space-y-5">
                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                    <div className="bg-slate-50 border border-slate-200 rounded-lg p-3">
                      <div className="text-[10px] text-slate-500">Owner Messages</div>
                      <div className="text-lg font-bold text-emerald-700 tabular-nums">{report.ownerMessages}</div>
                    </div>
                    <div className="bg-slate-50 border border-slate-200 rounded-lg p-3">
                      <div className="text-[10px] text-slate-500">Others / Members</div>
                      <div className="text-lg font-bold text-slate-900 tabular-nums">{report.otherMessages}</div>
                    </div>
                    <div className="bg-slate-50 border border-slate-200 rounded-lg p-3">
                      <div className="text-[10px] text-slate-500">AI Replies</div>
                      <div className="text-lg font-bold text-indigo-700 tabular-nums">{report.assistantMessages}</div>
                    </div>
                    <div className="bg-slate-50 border border-slate-200 rounded-lg p-3">
                      <div className="text-[10px] text-slate-500">Active Days</div>
                      <div className="text-lg font-bold text-slate-900 tabular-nums">{report.activeDaysCount}</div>
                    </div>
                  </div>

                  {report.peakHourDhaka && (
                    <div className="text-xs text-slate-600 bg-slate-50 border border-slate-200 rounded-lg px-3 py-2 flex items-center justify-between flex-wrap gap-2">
                      <span>Peak Activity Hour (Dhaka): <strong className="text-slate-900">{report.peakHourDhaka}</strong></span>
                      <span>
                        Range: {formatCompactDate(report.firstMessageAt)} → {formatCompactDate(report.lastMessageAt)}
                      </span>
                    </div>
                  )}

                  {/* Speaker Breakdown Bars */}
                  <div className="space-y-2.5">
                    <h4 className="text-xs font-semibold text-slate-900">Speaker Breakdown (কে কতগুলো মেসেজ দিয়েছে)</h4>
                    <div className="space-y-2">
                      {report.bySpeaker.map((sp) => (
                        <div key={sp.name} className="space-y-1">
                          <div className="flex items-center justify-between text-xs">
                            <span className="font-medium text-slate-800 truncate">{sp.name}</span>
                            <span className="text-slate-500 tabular-nums shrink-0">
                              {sp.count} msgs ({sp.percentage}%) · {sp.wordCount} words
                            </span>
                          </div>
                          <div className="h-2 bg-slate-100 rounded-full overflow-hidden">
                            <div
                              className={`h-full rounded-full ${
                                sp.role === 'owner'
                                  ? 'bg-emerald-500'
                                  : sp.role === 'assistant'
                                    ? 'bg-indigo-500'
                                    : 'bg-slate-700'
                              }`}
                              style={{ width: `${Math.max(2, sp.percentage)}%` }}
                            />
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>

                  {/* Media Breakdown */}
                  <div className="space-y-2">
                    <h4 className="text-xs font-semibold text-slate-900">Media & Message Types</h4>
                    <div className="grid grid-cols-4 sm:grid-cols-8 gap-2">
                      {(Object.keys(report.mediaCounts) as ScannedMediaKind[]).map((mk) => (
                        <div key={mk} className="bg-slate-50 border border-slate-200 rounded-lg p-2 text-center">
                          <div className="text-[10px] text-slate-500 capitalize">{mk}</div>
                          <div className="text-sm font-bold text-slate-900 tabular-nums">{report.mediaCounts[mk] || 0}</div>
                        </div>
                      ))}
                    </div>
                  </div>

                  {/* 14-day Activity Bars */}
                  {report.dailyActivity.length > 0 && (
                    <div className="space-y-2">
                      <h4 className="text-xs font-semibold text-slate-900">Daily Activity (Last {report.dailyActivity.length} Active Days)</h4>
                      <div className="flex items-end gap-1.5 h-24 bg-slate-50 border border-slate-200 rounded-lg p-3">
                        {report.dailyActivity.map((d) => (
                          <div key={d.date} className="flex-1 flex flex-col items-center justify-end gap-1 h-full" title={`${d.date}: ${d.count} msgs`}>
                            <div
                              className="w-full bg-emerald-500 rounded-t min-h-[4px]"
                              style={{ height: `${Math.max(6, Math.round((d.count / maxDailyCount) * 100))}%` }}
                            />
                            <div className="text-[9px] text-slate-400 truncate max-w-full">{d.date.slice(5)}</div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {/* Top Keywords */}
                  {report.topKeywords.length > 0 && (
                    <div className="space-y-2">
                      <h4 className="text-xs font-semibold text-slate-900">Most Frequent Keywords</h4>
                      <div className="flex flex-wrap gap-1.5">
                        {report.topKeywords.map((kw) => (
                          <button
                            key={kw.word}
                            type="button"
                            onClick={() => {
                              setMsgQuery(kw.word);
                              setDetailTab('conversation');
                              void loadChatReport(report.chatId, {
                                q: kw.word,
                                mediaKind: mediaFilter,
                                fromDate,
                                toDate,
                                speakerA,
                                speakerB,
                              });
                            }}
                            className="px-2.5 py-1 text-[11px] bg-slate-100 hover:bg-emerald-50 hover:text-emerald-800 rounded-md text-slate-700 cursor-pointer"
                          >
                            {kw.word} <span className="text-slate-400">({kw.count})</span>
                          </button>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              )}

              {/* Tab 4: Extracted Links, Numbers, Amounts & Cognitive Facts */}
              {detailTab === 'extracted' && (
                <div className="p-4 space-y-4">
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    <div className="bg-slate-50 border border-slate-200 rounded-xl p-3 space-y-2">
                      <div className="text-xs font-semibold text-slate-900 flex items-center gap-1.5">
                        <Phone className="w-3.5 h-3.5 text-emerald-600" /> Extracted Phone Numbers ({report.extractedPhones.length})
                      </div>
                      {report.extractedPhones.length === 0 ? (
                        <div className="text-xs text-slate-400">কোনো নম্বর পাওয়া যায়নি।</div>
                      ) : (
                        <div className="flex flex-wrap gap-1.5">
                          {report.extractedPhones.map((p) => (
                            <span key={p} className="px-2 py-1 text-[11px] font-mono bg-white border border-slate-200 rounded">
                              {p}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>
                    <div className="bg-slate-50 border border-slate-200 rounded-xl p-3 space-y-2">
                      <div className="text-xs font-semibold text-slate-900 flex items-center gap-1.5">
                        <Download className="w-3.5 h-3.5 text-amber-600" /> Money / Amount Mentions ({report.extractedAmounts.length})
                      </div>
                      {report.extractedAmounts.length === 0 ? (
                        <div className="text-xs text-slate-400">টাকার কোনো উল্লেখ পাওয়া যায়নি।</div>
                      ) : (
                        <div className="flex flex-wrap gap-1.5">
                          {report.extractedAmounts.map((a) => (
                            <span key={a} className="px-2 py-1 text-[11px] font-medium bg-amber-50 border border-amber-200 text-amber-800 rounded">
                              {a}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>
                  </div>

                  <div className="bg-slate-50 border border-slate-200 rounded-xl p-3 space-y-2">
                    <div className="text-xs font-semibold text-slate-900 flex items-center gap-1.5">
                      <Link2 className="w-3.5 h-3.5 text-sky-600" /> Shared Links ({report.extractedLinks.length})
                    </div>
                    {report.extractedLinks.length === 0 ? (
                      <div className="text-xs text-slate-400">এই চ্যাটে কোনো লিংক পাওয়া যায়নি।</div>
                    ) : (
                      <div className="space-y-1 max-h-48 overflow-y-auto">
                        {report.extractedLinks.map((lnk) => (
                          <div key={lnk} className="flex items-center justify-between gap-2 text-xs bg-white border border-slate-200 rounded px-2.5 py-1.5">
                            <span className="truncate text-sky-700 font-mono text-[11px]">{lnk}</span>
                            <ExternalLink className="w-3 h-3 text-slate-400 shrink-0" />
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {report.cognitiveFacts.length > 0 && (
                    <div className="bg-white border border-slate-200 rounded-xl p-3 space-y-2">
                      <div className="text-xs font-semibold text-slate-900">Remembered Facts ({report.cognitiveFacts.length})</div>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                        {report.cognitiveFacts.map((f) => (
                          <div key={f.id} className="bg-slate-50 border border-slate-200 rounded-lg px-2.5 py-2 text-xs">
                            <div className="text-[10px] font-semibold uppercase text-slate-500">{f.factKey}</div>
                            <div className="text-slate-800 mt-0.5">{f.factValue}</div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {report.cognitiveEpisodes.length > 0 && (
                    <div className="bg-white border border-slate-200 rounded-xl p-3 space-y-2">
                      <div className="text-xs font-semibold text-slate-900">Commitments / Money / Events ({report.cognitiveEpisodes.length})</div>
                      <div className="space-y-1.5">
                        {report.cognitiveEpisodes.map((ep) => (
                          <div key={ep.id} className="bg-slate-50 border border-slate-200 rounded-lg px-3 py-2 text-xs flex items-center justify-between gap-2">
                            <div>
                              <span className="font-semibold text-slate-800 capitalize">{ep.category.replace(/_/g, ' ')}:</span>{' '}
                              <span className="text-slate-700">{ep.summary}</span>
                            </div>
                            <span className="text-[10px] px-1.5 py-0.5 rounded bg-white border border-slate-200 text-slate-600 shrink-0">
                              {ep.status}
                            </span>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}
