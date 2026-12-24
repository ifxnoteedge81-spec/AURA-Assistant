// ============================================================================
// WaNexus Human Burst Debouncer & Adaptive Reply Pacing Engine
// - Batches rapid consecutive texts ("হাই" -> "কেমন" -> "আছো") into ONE turn
// - Adapts wait/typing duration automatically like a real human:
//   • Short greeting/ack ("hi", "হাই", "ok"): ~0–700ms (near-instant!)
//   • Short casual reply: ~550–1,400ms
//   • Medium reply: ~1,300–2,900ms
//   • Long detailed reply: ~2,400–5,200ms (with typing presence)
// - Box-Muller Gaussian (bell-curve) jitter instead of flat uniform random
// - Delayed human read-receipt (blue-tick) timing (1.5s–6.0s)
// - Dual rolling-window Outbound Rate Limiter (per-chat + global 60s cap)
// - Outbound Similarity Guard (anti-spam-hash across distinct recipients)
// - Respects manual owner replyDelayMs timer whenever set > 0
// ============================================================================

/**
 * Box-Muller Gaussian jitter clamped to [0, 1], centered at 0.5 with sigma=0.17.
 * Produces natural human timing clusters instead of unnatural flat uniform random.
 */
export function sampleGaussianJitter(mean = 0.5, stdDev = 0.17): number {
  let u1 = 0;
  let u2 = 0;
  while (u1 <= 1e-7) u1 = Math.random();
  while (u2 <= 1e-7) u2 = Math.random();
  const z = Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
  return Math.max(0, Math.min(1, mean + z * stdDev));
}

/**
 * Computes human-like delay before sending a blue-tick read receipt (1.5s–6.0s).
 * Eliminates the classic 0ms instant-read bot fingerprint.
 */
export function computeHumanReadReceiptDelayMs(textLength = 0, jitterRatio?: number): number {
  const jitter = typeof jitterRatio === 'number' ? Math.max(0, Math.min(1, jitterRatio)) : sampleGaussianJitter();
  const readBonus = Math.min(1_800, Math.max(0, Math.round(textLength * 12)));
  return Math.round(1_500 + jitter * 2_700 + readBonus);
}

export function isShortGreetingOrAck(text: string): boolean {
  const clean = String(text || '').trim().toLowerCase().replace(/[!?.,।…]+$/g, '');
  if (!clean) return true;
  if (clean.length <= 4 && !/\d/.test(clean)) return true;
  return /^(?:hi+|hello+|hey+|hlw|yo|hy|hlo|হাই+|হ্যালো+|হেলো|সালাম|আসসালামু\s*আলাইকুম|ওয়ালাইকুমুস\s*সালাম|ওয়ালাইকুমুস\s*সালাম|salam|assalamu\s*alaikum|ws|ok+|okay|k|kk|hmm+|hm+|জি|জ্বি|হ্যাঁ|হ্যা|হা|হুম+|ওকে|আচ্ছা|accha|achha|thik\s*ase|ঠিক\s*আছে|thanks?|ধন্যবাদ|bye|বাই|good\s*morning|good\s*night|gm|gn)$/i.test(
    clean
  );
}

/**
 * Decides how long to wait after an incoming DM text in case the sender is typing
 * rapid burst follow-ups (e.g. "হাই" -> "কেমন" -> "আছো").
 */
export function computeBurstDebounceWindowMs(text: string, messageCountInBurst = 1): number {
  const clean = String(text || '').trim();
  if (!clean) return 0;

  // Looks like a finished question or long paragraph -> snappy reply
  if (clean.length >= 65 || /[?؟।]\s*$/.test(clean)) {
    return 450;
  }

  // Already collected multiple short lines -> slightly tighter follow-up wait
  if (messageCountInBurst >= 3) {
    return 1_100;
  }

  // Very short fragments ("hi", "হাই", "কেমন", "শোন", "ভাই") often precede a second SMS
  if (clean.length <= 16) {
    return 1_850;
  }

  // Medium fragment without ending punctuation
  return 1_250;
}

export type ConversationDepthMode =
  | 'short_snappy'
  | 'casual_chat'
  | 'banter_roast'
  | 'logical_debate'
  | 'deep_support';

export interface ConversationPacingDecision {
  mode: ConversationDepthMode;
  recommendedCooldownMs: number;
  recommendedReplyDelayMs: number;
  promptGuidance: string;
  reason: string;
}

/**
 * Analyzes incoming conversation depth & cadence to compute a human-like
 * smart auto-cooldown (always clamped 1,000ms .. 120,000ms = 1s .. 2m)
 * AND matching typing delay + reply depth prompt guidance.
 */
export function computeSmartConversationPacing(params: {
  incomingText: string;
  isGroup?: boolean;
  isDirectlyAddressed?: boolean;
  recentBotRepliesInWindow?: number;
  isLongEngage?: boolean;
  jitterRatio?: number;
}): ConversationPacingDecision {
  const clean = String(params.incomingText || '').trim();
  const lower = clean.toLowerCase();
  const len = clean.length;
  const wordCount = clean ? clean.split(/\s+/).filter(Boolean).length : 0;
  const isGroup = Boolean(params.isGroup);
  const isDirectlyAddressed = Boolean(params.isDirectlyAddressed);
  const burstLevel = Math.max(0, Math.min(10, Math.round(params.recentBotRepliesInWindow || 0)));
  const jitter =
    typeof params.jitterRatio === 'number' ? Math.max(0, Math.min(1, params.jitterRatio)) : sampleGaussianJitter();

  const hasLogicalCues =
    /(?:কারণ|যুক্তি|প্রমাণ|কেন\s+(?:বল|হলো|হবে|করেছ)|কিভাবে|ব্যাখ্যা|ভুল\s*বল|আসলে\s+কি|ঠিক\s+না|সত্যি\s+কি|তর্ক|হিসাব|সমস্যা|প্রশ্ন|but\s|because|why\s|how\s|actually|logic|proof|explain|wrong|disagree|think\s+about)/iu.test(
      lower
    );
  const hasRoastOrBanterCues =
    /(?:হাহা+|হিহি|রোস্ট|পচ|মজা|জোক|বাপরে|অস্থির|মামা|দোস্ত|পাগল|ফাজিল|চালাক|ওরে\s*বাবা|haha+|hehe+|lol+|lmao|rofl|bro+|roast|😂|🤣|😜|😏|💀|🔥)/iu.test(
      lower
    );
  const hasSupportOrEmotionalCues =
    /(?:মন\s*খারাপ|কষ্ট|টেনশন|ভালো\s*নাই|ভালো\s*নেই|বিরক্ত|রাগ|অভিমান|সাহায্য|দরকার|জরুরি|sad|upset|stressed|worried|help\s*me|urgent|sorry|miss\s+you)/iu.test(
      lower
    );

  let mode: ConversationDepthMode = 'casual_chat';
  let minCoolSec = 4;
  let maxCoolSec = 14;
  let minDelaySec = 1.5;
  let maxDelaySec = 4.5;
  let promptGuidance =
    'CONVERSATION DEPTH (CASUAL): Reply naturally in 1–2 warm, expressive WhatsApp lines matching their exact language & tone.';
  let reason = 'casual_flow';

  if (isShortGreetingOrAck(clean) || (wordCount <= 4 && len <= 24 && !hasLogicalCues)) {
    mode = 'short_snappy';
    minCoolSec = 1;
    maxCoolSec = isGroup ? 6 : 4;
    minDelaySec = 1;
    maxDelaySec = 2.4;
    promptGuidance =
      'CONVERSATION DEPTH (SHORT & SNAPPY): They sent a brief SMS. Keep your reply super short, crisp, and human (1 short sentence or 3–10 words), never write a paragraph.';
    reason = 'short_sms';
  } else if (hasLogicalCues || len >= 105 || wordCount >= 18) {
    mode = 'logical_debate';
    minCoolSec = isGroup ? 16 : 12;
    maxCoolSec = isGroup ? 75 : 48;
    minDelaySec = 3.5;
    maxDelaySec = 11;
    promptGuidance =
      'CONVERSATION DEPTH (LOGICAL & THOUGHTFUL): They are debating, reasoning, or asking a detailed question. Give a sharp, intelligent, logically reasoned human reply (2–4 concise sentences)—defend your point or counter weak logic smoothly without sounding robotic.';
    reason = 'logical_or_detailed';
  } else if (hasSupportOrEmotionalCues) {
    mode = 'deep_support';
    minCoolSec = 6;
    maxCoolSec = 22;
    minDelaySec = 2.5;
    maxDelaySec = 7.5;
    promptGuidance =
      'CONVERSATION DEPTH (EMPATHETIC SUPPORT): They sound emotional, stressed, or urgent. Respond with genuine human warmth, attentive care, and reassuring clarity.';
    reason = 'emotional_support';
  } else if (hasRoastOrBanterCues) {
    mode = 'banter_roast';
    minCoolSec = isGroup ? 4 : 2;
    maxCoolSec = isGroup ? 18 : 10;
    minDelaySec = 1.4;
    maxDelaySec = 4.2;
    promptGuidance =
      'CONVERSATION DEPTH (BANTER & FRIENDLY ROAST): Match their playful, joking energy! Tease or roast sharply yet affectionately like a close witty friend—zero stiff formality.';
    reason = 'banter_or_roast';
  }

  // Group cadence / anti-spam stretching: scales up smoothly toward 120s (2 minutes) under rapid chatter
  if (isGroup && !isDirectlyAddressed && burstLevel > 0) {
    const stretchFactor = 1 + Math.min(2.2, burstLevel * 0.42);
    minCoolSec = Math.min(90, Math.round(minCoolSec * stretchFactor));
    maxCoolSec = Math.min(120, Math.round(maxCoolSec * stretchFactor));
  } else if (!isGroup && burstLevel >= 3) {
    const stretchFactor = 1 + Math.min(1.8, (burstLevel - 2) * 0.35);
    minCoolSec = Math.min(60, Math.round(minCoolSec * stretchFactor));
    maxCoolSec = Math.min(120, Math.round(maxCoolSec * stretchFactor));
  }

  if (isGroup && isDirectlyAddressed) {
    minCoolSec = Math.max(1, Math.min(minCoolSec, 2));
    maxCoolSec = Math.max(minCoolSec + 2, Math.min(maxCoolSec, 8));
    minDelaySec = Math.max(1, Math.min(minDelaySec, 1.5));
    maxDelaySec = Math.max(2, Math.min(maxDelaySec, 4.5));
  }

  if (params.isLongEngage && !isGroup) {
    minCoolSec = 1;
    maxCoolSec = Math.min(maxCoolSec, 9);
  }

  const coolSec = Math.max(1, Math.min(120, Math.round(minCoolSec + jitter * Math.max(1, maxCoolSec - minCoolSec))));
  const delaySec = Math.max(1, Math.min(20, Number((minDelaySec + jitter * Math.max(0.5, maxDelaySec - minDelaySec)).toFixed(1))));

  return {
    mode,
    recommendedCooldownMs: coolSec * 1_000,
    recommendedReplyDelayMs: Math.round(delaySec * 1_000),
    promptGuidance,
    reason: `${reason}|cool=${coolSec}s|delay=${delaySec}s`,
  };
}

/**
 * Computes human-like typing delay BEFORE sending the final reply.
 * - If manualReplyDelayMs > 0 (owner explicitly set a timer), honors that exact delay.
 * - Else if autoCooldownActive & recommendedAutoDelayMs > 0, applies Smart Auto (1s..20s) minus AI latency.
 * - Else if autoPacingEnabled is true, scales naturally by reply length & elapsed AI time.
 */
export function computeAdaptiveReplyDelayMs(params: {
  incomingText: string;
  replyText: string;
  elapsedGenerationMs: number;
  manualReplyDelayMs: number;
  autoPacingEnabled: boolean;
  autoCooldownActive?: boolean;
  recommendedAutoDelayMs?: number;
  jitterRatio?: number;
}): number {
  const manual = Math.max(0, Math.min(120_000, Math.round(params.manualReplyDelayMs || 0)));
  if (manual > 0) return manual;

  if (params.autoCooldownActive && typeof params.recommendedAutoDelayMs === 'number' && params.recommendedAutoDelayMs > 0) {
    const remainingAuto = params.recommendedAutoDelayMs - Math.max(0, Math.round(params.elapsedGenerationMs || 0));
    return Math.max(700, Math.min(25_000, remainingAuto));
  }

  if (!params.autoPacingEnabled) return 0;

  const replyLen = String(params.replyText || '').trim().length;
  const incomingIsTiny = isShortGreetingOrAck(params.incomingText);
  const jitter =
    typeof params.jitterRatio === 'number' ? Math.max(0, Math.min(1, params.jitterRatio)) : sampleGaussianJitter();

  let targetTotalMs = 0;
  if (incomingIsTiny && replyLen <= 28) {
    // Near-instant natural human greeting (0 - 650ms total)
    targetTotalMs = Math.round(jitter * 650);
  } else if (replyLen <= 35) {
    targetTotalMs = 550 + Math.round(jitter * 850);
  } else if (replyLen <= 120) {
    targetTotalMs = 1_200 + Math.round((replyLen / 120) * 1_100) + Math.round(jitter * 600);
  } else {
    targetTotalMs = Math.min(5_200, 2_200 + Math.round((replyLen - 120) * 8) + Math.round(jitter * 750));
  }

  // Subtract AI generation time already spent so total perceived latency matches target naturally
  const remaining = targetTotalMs - Math.max(0, Math.round(params.elapsedGenerationMs || 0));
  return Math.max(0, Math.min(5_200, remaining));
}

export interface BurstEntry<TMsg> {
  texts: string[];
  latestMsg: TMsg;
  contactName: string;
  firstAtMs: number;
  timer: ReturnType<typeof setTimeout> | null;
}

export class HumanBurstDebouncer<TMsg> {
  private readonly pending = new Map<string, BurstEntry<TMsg>>();
  private readonly maxHoldMs: number;

  constructor(maxHoldMs = 4_800) {
    this.maxHoldMs = maxHoldMs;
  }

  public enqueue(params: {
    chatJid: string;
    text: string;
    msg: TMsg;
    contactName: string;
    onFlush: (batch: { combinedText: string; latestMsg: TMsg; contactName: string; messageCount: number }) => void;
  }): { queuedCount: number; windowMs: number } {
    const now = Date.now();
    const existing = this.pending.get(params.chatJid);
    const cleanText = String(params.text || '').trim();

    if (existing) {
      if (existing.timer) clearTimeout(existing.timer);
      if (cleanText) existing.texts.push(cleanText);
      existing.latestMsg = params.msg;
      if (params.contactName) existing.contactName = params.contactName;
      const elapsed = now - existing.firstAtMs;
      const baseWindow = computeBurstDebounceWindowMs(cleanText, existing.texts.length);
      const remainingCap = Math.max(120, this.maxHoldMs - elapsed);
      const waitMs = Math.min(baseWindow, remainingCap);
      existing.timer = setTimeout(() => {
        this.flush(params.chatJid, params.onFlush);
      }, waitMs);
      existing.timer.unref?.();
      return { queuedCount: existing.texts.length, windowMs: waitMs };
    }

    const waitMs = computeBurstDebounceWindowMs(cleanText, 1);
    const entry: BurstEntry<TMsg> = {
      texts: cleanText ? [cleanText] : [],
      latestMsg: params.msg,
      contactName: params.contactName,
      firstAtMs: now,
      timer: null,
    };
    entry.timer = setTimeout(() => {
      this.flush(params.chatJid, params.onFlush);
    }, waitMs);
    entry.timer.unref?.();
    this.pending.set(params.chatJid, entry);
    return { queuedCount: entry.texts.length, windowMs: waitMs };
  }

  public flush(
    chatJid: string,
    onFlush: (batch: { combinedText: string; latestMsg: TMsg; contactName: string; messageCount: number }) => void
  ) {
    const entry = this.pending.get(chatJid);
    if (!entry) return;
    if (entry.timer) clearTimeout(entry.timer);
    this.pending.delete(chatJid);
    const combinedText = entry.texts.join('\n').trim();
    if (!combinedText) return;
    onFlush({
      combinedText,
      latestMsg: entry.latestMsg,
      contactName: entry.contactName,
      messageCount: entry.texts.length,
    });
  }

  public clearAll() {
    for (const entry of this.pending.values()) {
      if (entry.timer) clearTimeout(entry.timer);
    }
    this.pending.clear();
  }

  public size(): number {
    return this.pending.size;
  }
}

export interface RateLimitCheckResult {
  allowed: boolean;
  reason?: 'per_chat_limit' | 'global_limit';
  waitMs: number;
  globalCount60s: number;
  chatCount10s: number;
}

/**
 * Dual rolling-window outbound rate limiter (Anti-Ban pillar):
 * - Per-chat cap: max `perChatMax` messages per `perChatWindowMs` (default 5 / 10s)
 * - Global cap: max `globalMax` messages per `globalWindowMs` (default 24 / 60s)
 */
export class GlobalOutboundRateLimiter {
  private readonly perChatMax: number;
  private readonly perChatWindowMs: number;
  private readonly globalMax: number;
  private readonly globalWindowMs: number;
  private globalHits: number[] = [];
  private readonly chatHits = new Map<string, number[]>();
  private blockedCount = 0;

  constructor(opts?: {
    perChatMax?: number;
    perChatWindowMs?: number;
    globalMax?: number;
    globalWindowMs?: number;
  }) {
    this.perChatMax = opts?.perChatMax ?? 5;
    this.perChatWindowMs = opts?.perChatWindowMs ?? 10_000;
    this.globalMax = opts?.globalMax ?? 24;
    this.globalWindowMs = opts?.globalWindowMs ?? 60_000;
  }

  public checkAndRecord(chatJid: string, nowMs = Date.now()): RateLimitCheckResult {
    this.globalHits = this.globalHits.filter((t) => nowMs - t < this.globalWindowMs);
    const list = (this.chatHits.get(chatJid) || []).filter((t) => nowMs - t < this.perChatWindowMs);

    if (list.length >= this.perChatMax) {
      this.chatHits.set(chatJid, list);
      this.blockedCount += 1;
      const oldest = list[0];
      return {
        allowed: false,
        reason: 'per_chat_limit',
        waitMs: Math.max(250, this.perChatWindowMs - (nowMs - oldest)),
        globalCount60s: this.globalHits.length,
        chatCount10s: list.length,
      };
    }

    if (this.globalHits.length >= this.globalMax) {
      this.blockedCount += 1;
      const oldest = this.globalHits[0];
      return {
        allowed: false,
        reason: 'global_limit',
        waitMs: Math.max(500, this.globalWindowMs - (nowMs - oldest)),
        globalCount60s: this.globalHits.length,
        chatCount10s: list.length,
      };
    }

    list.push(nowMs);
    this.chatHits.set(chatJid, list);
    this.globalHits.push(nowMs);
    return {
      allowed: true,
      waitMs: 0,
      globalCount60s: this.globalHits.length,
      chatCount10s: list.length,
    };
  }

  public prune(nowMs = Date.now()) {
    this.globalHits = this.globalHits.filter((t) => nowMs - t < this.globalWindowMs);
    for (const [jid, list] of this.chatHits.entries()) {
      const kept = list.filter((t) => nowMs - t < this.perChatWindowMs);
      if (kept.length === 0) this.chatHits.delete(jid);
      else this.chatHits.set(jid, kept);
    }
  }

  public getStats() {
    this.prune();
    return {
      globalCount60s: this.globalHits.length,
      globalMax60s: this.globalMax,
      perChatMax10s: this.perChatMax,
      activeChatsTracked: this.chatHits.size,
      blockedCount: this.blockedCount,
    };
  }
}

/**
 * Outbound Similarity / Anti-Spam-Hash Guard:
 * Detects when the exact same normalized reply is being sent to multiple
 * distinct recipients within a short window (classic WhatsApp spam heuristic)
 * and softens it slightly with natural variation while counting duplicates.
 */
export class OutboundSimilarityGuard {
  private readonly windowMs: number;
  private readonly entries: Array<{ fingerprint: string; chatJid: string; tsMs: number }> = [];
  private variationsApplied = 0;

  constructor(windowMs = 10 * 60_000) {
    this.windowMs = windowMs;
  }

  private normalizeFingerprint(text: string): string {
    return String(text || '')
      .toLowerCase()
      .replace(/[\p{P}\p{S}\s]+/gu, ' ')
      .trim()
      .slice(0, 140);
  }

  public inspectAndHumanize(
    chatJid: string,
    rawText: string,
    nowMs = Date.now()
  ): { text: string; duplicateAcrossRecipients: boolean; repeatCount: number } {
    const clean = String(rawText || '').trim();
    if (clean.length < 18) {
      return { text: clean, duplicateAcrossRecipients: false, repeatCount: 0 };
    }
    this.prune(nowMs);
    const fp = this.normalizeFingerprint(clean);
    const matchesOther = this.entries.filter((e) => e.fingerprint === fp && e.chatJid !== chatJid);
    this.entries.push({ fingerprint: fp, chatJid, tsMs: nowMs });
    if (this.entries.length > 250) {
      this.entries.splice(0, this.entries.length - 250);
    }

    if (matchesOther.length === 0) {
      return { text: clean, duplicateAcrossRecipients: false, repeatCount: 0 };
    }

    // Tone-neutral micro-variation so outbound hash differs naturally without altering meaning
    const suffixPool = [' 🙂', ' 👍', '...', ' ·', ' —'];
    const suffix = suffixPool[(matchesOther.length - 1) % suffixPool.length];
    const baseClean = clean.replace(/[।.]+$/u, '').trimEnd();
    let adjusted =
      suffix && !baseClean.endsWith(suffix.trim())
        ? `${baseClean}${suffix}`
        : `${baseClean} ·`;
    if (adjusted === clean) {
      adjusted = `${clean} ·`;
    }
    this.variationsApplied += 1;
    return {
      text: adjusted,
      duplicateAcrossRecipients: true,
      repeatCount: matchesOther.length + 1,
    };
  }

  public prune(nowMs = Date.now()) {
    while (this.entries.length > 0 && nowMs - this.entries[0].tsMs > this.windowMs) {
      this.entries.shift();
    }
  }

  public getStats() {
    this.prune();
    return {
      trackedRecentOutbound: this.entries.length,
      variationsApplied: this.variationsApplied,
    };
  }
}
