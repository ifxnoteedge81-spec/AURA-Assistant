// ============================================================================
// WaNexus Human Burst Debouncer & Adaptive Reply Pacing Engine
// - Batches rapid consecutive texts ("হাই" -> "কেমন" -> "আছো") into ONE turn
// - Adapts wait/typing duration automatically like a real human:
//   • Short greeting/ack ("hi", "হাই", "ok"): ~0–700ms (near-instant!)
//   • Short casual reply: ~550–1,400ms
//   • Medium reply: ~1,300–2,900ms
//   • Long detailed reply: ~2,400–5,200ms (with typing presence)
// - Respects manual owner replyDelayMs timer whenever set > 0
// ============================================================================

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

/**
 * Computes human-like typing delay BEFORE sending the final reply.
 * - If manualReplyDelayMs > 0 (owner explicitly set a timer), honors that exact delay.
 * - Else if autoPacingEnabled is true, scales naturally by reply length & elapsed AI time.
 */
export function computeAdaptiveReplyDelayMs(params: {
  incomingText: string;
  replyText: string;
  elapsedGenerationMs: number;
  manualReplyDelayMs: number;
  autoPacingEnabled: boolean;
  jitterRatio?: number;
}): number {
  const manual = Math.max(0, Math.min(120_000, Math.round(params.manualReplyDelayMs || 0)));
  if (manual > 0) return manual;
  if (!params.autoPacingEnabled) return 0;

  const replyLen = String(params.replyText || '').trim().length;
  const incomingIsTiny = isShortGreetingOrAck(params.incomingText);
  const jitter = typeof params.jitterRatio === 'number' ? Math.max(0, Math.min(1, params.jitterRatio)) : Math.random();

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
