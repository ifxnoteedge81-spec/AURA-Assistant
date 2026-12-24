// ============================================================================
// WaNexus Open-Source LLM Auto Pool (Groq Open-Source LPU + Hugging Face Router)
// - Multi-key rotation (e.g. GROQ_API_KEY_1..10, HF_TOKEN_1..10)
// - Automatic live model discovery from /models endpoint (auto mode!)
// - Smart chat-LLM filtering (skips whisper, embed, flux, guard, tts, rerank)
// - Per-model cooldowns & automatic failover on 429/5xx/404/decommissioned
// - Strips <think>...</think> blocks so WhatsApp replies stay clean & human
// - Zero telemetry, zero hardcoded keys
// ============================================================================

export interface OpenSourcePoolConfig {
  providerId: 'groq' | 'huggingface';
  displayName: string;
  baseUrl: string;
  modelsPath: string;
  chatPath: string;
  keys: string[];
  preferredModel?: string;
  seedModels: string[];
  priorityPatterns: Array<{ pattern: RegExp; score: number }>;
  cacheTtlMs?: number;
}

export interface OpenSourcePoolStats {
  providerId: 'groq' | 'huggingface';
  displayName: string;
  configuredKeysCount: number;
  autoMode: boolean;
  discoveredModelsCount: number;
  activeModel: string;
  lastModelsSyncAt: string | null;
  lastCallAt: string | null;
  lastError: string | null;
  lastModelRotationReason: string | null;
  modelsSample: string[];
}

export interface OpenSourceCompletionResult {
  content: string;
  modelUsed: string;
  keySlotUsed: number;
  attemptsUsed: number;
  usage?: {
    promptTokens: number;
    completionTokens: number;
    totalTokens: number;
  };
}

export interface OpenSourceHealthTestResult {
  ok: boolean;
  providerId: 'groq' | 'huggingface';
  displayName: string;
  configuredKeysCount: number;
  discoveredModelsCount: number;
  testedModel: string;
  latencyMs: number;
  error?: string;
}

export interface WhisperTranscriptionResult {
  text: string;
  modelUsed: string;
  keySlotUsed: number;
  latencyMs: number;
}

const NON_CHAT_MODEL_PATTERNS: RegExp[] = [
  /whisper/i,
  /embed/i,
  /bge-/i,
  /e5-/i,
  /rerank/i,
  /tts/i,
  /orpheus/i,
  /speech/i,
  /audio/i,
  /guard/i,
  /prompt-guard/i,
  /safeguard/i,
  /moderation/i,
  /flux/i,
  /stable-diffusion/i,
  /sdxl/i,
  /imagen/i,
  /dall-e/i,
  /clip/i,
  /sam-/i,
  /yolo/i,
  /ocr/i,
  /translation/i,
  /compound-beta/i,
  /playai/i,
  /distil-whisper/i,
  /llava/i,
  /pixtral/i,
  /vision-only/i,
];

function isRealSecret(raw: string | undefined | null): raw is string {
  if (!raw) return false;
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length < 10) return false;
  if (/^(?:YOUR_|MY_|PLACEHOLDER|REPLACE_|TODO)/i.test(trimmed)) return false;
  return true;
}

function collectEnvKeys(prefixes: string[], multiVarNames: string[]): string[] {
  const ordered: string[] = [];
  const seen = new Set<string>();
  const push = (val: string | undefined) => {
    if (!isRealSecret(val)) return;
    const clean = val.trim();
    if (!seen.has(clean)) {
      seen.add(clean);
      ordered.push(clean);
    }
  };

  for (const prefix of prefixes) {
    for (let i = 1; i <= 10; i += 1) {
      push(process.env[`${prefix}_${i}`]);
    }
    push(process.env[prefix]);
  }
  for (const multi of multiVarNames) {
    const raw = process.env[multi];
    if (raw) {
      for (const part of raw.split(/[\s,;]+/)) {
        push(part);
      }
    }
  }
  return ordered;
}

export function stripThinkBlocks(raw: string): string {
  return String(raw || '')
    .replace(/<think>[\s\S]*?<\/think>/gi, '')
    .replace(/^<think>[\s\S]*$/gi, '')
    .trim();
}

export class OpenSourceAutoPool {
  private readonly cfg: OpenSourcePoolConfig;
  private readonly cacheTtlMs: number;
  private discoveredModels: string[] = [];
  private lastModelsSyncMs = 0;
  private lastModelsSyncAt: string | null = null;
  private lastCallAt: string | null = null;
  private lastError: string | null = null;
  private lastModelRotationReason: string | null = null;
  private activeModel = '';
  private nextKeyIndex = 0;
  private readonly modelCooldownUntil = new Map<string, number>();
  private readonly keyCooldownUntil = new Map<string, number>();
  private syncPromise: Promise<string[]> | null = null;
  private onUsageHook?: (info: {
    provider: 'groq' | 'huggingface';
    model: string;
    keySlot: number;
    promptTokens: number;
    completionTokens: number;
    totalTokens: number;
  }) => void;

  constructor(cfg: OpenSourcePoolConfig) {
    this.cfg = cfg;
    this.cacheTtlMs = cfg.cacheTtlMs ?? 20 * 60_000;
    const normalizedPref = (cfg.preferredModel || '').trim();
    this.discoveredModels =
      normalizedPref && normalizedPref.toLowerCase() !== 'auto'
        ? [normalizedPref, ...cfg.seedModels.filter((m) => m !== normalizedPref)]
        : [...cfg.seedModels];
    this.activeModel = this.discoveredModels[0] || '';

    // Pre-warm live catalog in background if key(s) configured
    if (this.cfg.keys.length > 0) {
      void this.getAvailableModels(false).catch(() => {});
    }
  }

  public setUsageHook(
    hook: (info: {
      provider: 'groq' | 'huggingface';
      model: string;
      keySlot: number;
      promptTokens: number;
      completionTokens: number;
      totalTokens: number;
    }) => void
  ) {
    this.onUsageHook = hook;
  }

  public hasKeys(): boolean {
    return this.cfg.keys.length > 0;
  }

  public getConfiguredKeysCount(): number {
    return this.cfg.keys.length;
  }

  public getStats(): OpenSourcePoolStats {
    const pref = (this.cfg.preferredModel || '').trim().toLowerCase();
    return {
      providerId: this.cfg.providerId,
      displayName: this.cfg.displayName,
      configuredKeysCount: this.cfg.keys.length,
      autoMode: !pref || pref === 'auto',
      discoveredModelsCount: this.discoveredModels.length,
      activeModel: this.activeModel || this.cfg.seedModels[0] || '',
      lastModelsSyncAt: this.lastModelsSyncAt,
      lastCallAt: this.lastCallAt,
      lastError: this.lastError,
      lastModelRotationReason: this.lastModelRotationReason,
      modelsSample: this.discoveredModels.slice(0, 12),
    };
  }

  private scoreModel(modelId: string): number {
    const lower = modelId.toLowerCase();
    const pref = (this.cfg.preferredModel || '').trim().toLowerCase();
    if (pref && pref !== 'auto' && lower === pref) return 10_000;
    let best = 100;
    for (const rule of this.cfg.priorityPatterns) {
      if (rule.pattern.test(lower) && rule.score > best) {
        best = rule.score;
      }
    }
    return best;
  }

  private isChatCandidate(modelId: string, activeFlag?: boolean): boolean {
    if (!modelId || typeof modelId !== 'string') return false;
    if (activeFlag === false) return false;
    return !NON_CHAT_MODEL_PATTERNS.some((p) => p.test(modelId));
  }

  public async getAvailableModels(forceRefresh = false): Promise<string[]> {
    const now = Date.now();
    if (!forceRefresh && this.lastModelsSyncMs > 0 && now - this.lastModelsSyncMs < this.cacheTtlMs) {
      return this.discoveredModels;
    }
    if (!this.hasKeys()) return this.discoveredModels;
    if (this.syncPromise) return this.syncPromise;

    this.syncPromise = (async () => {
      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 7_000);
        try {
          const resp = await fetch(`${this.cfg.baseUrl}${this.cfg.modelsPath}`, {
            method: 'GET',
            headers: {
              Authorization: `Bearer ${this.cfg.keys[0]}`,
              Accept: 'application/json',
            },
            signal: controller.signal,
          });
          if (!resp.ok) {
            throw new Error(`HTTP ${resp.status}`);
          }
          const json = (await resp.json()) as {
            data?: Array<{ id?: string; active?: boolean; pipeline_tag?: string; architecture?: { output_modalities?: string[] } }>;
          };
          const rows = Array.isArray(json?.data) ? json.data : [];
          const filtered = rows
            .filter((row) => {
              const id = String(row?.id || '').trim();
              if (!this.isChatCandidate(id, row.active)) return false;
              if (row.pipeline_tag && !/text-generation|conversational/i.test(row.pipeline_tag)) return false;
              const outMod = row.architecture?.output_modalities;
              if (Array.isArray(outMod) && outMod.length > 0 && !outMod.includes('text')) return false;
              return true;
            })
            .map((row) => String(row.id).trim());

          const merged = [...new Set([...filtered, ...this.cfg.seedModels])];
          const ranked = merged
            .filter((id) => this.isChatCandidate(id))
            .sort((a, b) => this.scoreModel(b) - this.scoreModel(a));

          if (ranked.length > 0) {
            this.discoveredModels = ranked.slice(0, 40);
            this.activeModel = this.discoveredModels[0];
          }
          this.lastModelsSyncMs = Date.now();
          this.lastModelsSyncAt = new Date().toISOString();
          return this.discoveredModels;
        } finally {
          clearTimeout(timer);
        }
      } catch (err) {
        this.lastModelsSyncMs = Date.now() - this.cacheTtlMs + 2 * 60_000; // retry in 2 min
        this.lastError = `Model sync: ${(err as Error).message.slice(0, 100)}`;
        return this.discoveredModels;
      } finally {
        this.syncPromise = null;
      }
    })();

    return this.syncPromise;
  }

  private getOrderedCandidates(): string[] {
    const now = Date.now();
    const ready: string[] = [];
    const cooling: string[] = [];
    for (const model of this.discoveredModels) {
      const exp = this.modelCooldownUntil.get(model) || 0;
      if (exp <= now) ready.push(model);
      else cooling.push(model);
    }
    return ready.length > 0 ? ready : cooling.slice(0, 3);
  }

  private pickKeyOrder(): number[] {
    const now = Date.now();
    const total = this.cfg.keys.length;
    const indices: number[] = [];
    for (let i = 0; i < total; i += 1) {
      const idx = (this.nextKeyIndex + i) % total;
      indices.push(idx);
    }
    this.nextKeyIndex = (this.nextKeyIndex + 1) % total;
    const ready = indices.filter((idx) => (this.keyCooldownUntil.get(String(idx)) || 0) <= now);
    return ready.length > 0 ? ready : indices;
  }

  private async callChatCompletion(params: {
    systemPrompt: string;
    userPrompt: string;
    timeoutMs: number;
    maxTokens: number;
    temperature?: number;
  }): Promise<OpenSourceCompletionResult> {
    if (!this.hasKeys()) {
      throw new Error(`${this.cfg.displayName} API key is not configured.`);
    }

    await this.getAvailableModels(false).catch(() => {});
    const candidates = this.getOrderedCandidates();
    const keyOrder = this.pickKeyOrder();
    const maxAttempts = Math.min(8, Math.max(candidates.length, 3));
    const startedAt = Date.now();
    const maxTotalMs = Math.max(params.timeoutMs + 2_500, 10_000);
    let attempts = 0;
    let lastErr: Error | null = null;

    for (let mIdx = 0; mIdx < candidates.length && attempts < maxAttempts; mIdx += 1) {
      if (Date.now() - startedAt > maxTotalMs) break;
      const model = candidates[mIdx];
      const keyIdx = keyOrder[attempts % keyOrder.length];
      const apiKey = this.cfg.keys[keyIdx];
      attempts += 1;

      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), params.timeoutMs);
      try {
        const resp = await fetch(`${this.cfg.baseUrl}${this.cfg.chatPath}`, {
          method: 'POST',
          headers: {
            Authorization: `Bearer ${apiKey}`,
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({
            model,
            messages: [
              { role: 'system', content: params.systemPrompt },
              { role: 'user', content: params.userPrompt },
            ],
            temperature: params.temperature ?? 0.65,
            max_tokens: params.maxTokens,
          }),
          signal: controller.signal,
        });

        const rawBody = await resp.text();
        if (!resp.ok) {
          const shortErr = rawBody.slice(0, 140).replace(/\s+/g, ' ');
          if (resp.status === 429) {
            this.keyCooldownUntil.set(String(keyIdx), Date.now() + 25_000);
            this.modelCooldownUntil.set(model, Date.now() + 30_000);
          } else if (resp.status === 404 || /decommission|not found|not supported|does not exist/i.test(shortErr)) {
            this.modelCooldownUntil.set(model, Date.now() + 60 * 60_000);
          } else if (resp.status === 401 || resp.status === 403) {
            this.keyCooldownUntil.set(String(keyIdx), Date.now() + 5 * 60_000);
          } else {
            this.modelCooldownUntil.set(model, Date.now() + 45_000);
          }
          const nextModel = candidates[mIdx + 1] || candidates[0];
          this.lastModelRotationReason = `${model} HTTP ${resp.status} -> ${nextModel}`;
          throw new Error(`${this.cfg.displayName} ${model} HTTP ${resp.status}: ${shortErr}`);
        }

        const parsed = JSON.parse(rawBody) as {
          choices?: Array<{ message?: { content?: string } }>;
          model?: string;
          usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number };
        };
        const content = stripThinkBlocks(parsed?.choices?.[0]?.message?.content || '');
        if (!content) {
          this.modelCooldownUntil.set(model, Date.now() + 20_000);
          throw new Error(`${this.cfg.displayName} ${model} returned empty content`);
        }

        const modelUsed = parsed?.model || model;
        this.activeModel = modelUsed;
        this.lastCallAt = new Date().toISOString();
        this.lastError = null;

        const promptTokens = Number(parsed?.usage?.prompt_tokens || 0);
        const completionTokens = Number(parsed?.usage?.completion_tokens || 0);
        const totalTokens = Number(parsed?.usage?.total_tokens || promptTokens + completionTokens);
        const usage =
          totalTokens > 0
            ? { promptTokens, completionTokens, totalTokens }
            : undefined;

        if (usage) {
          this.onUsageHook?.({
            provider: this.cfg.providerId,
            model: modelUsed,
            keySlot: keyIdx + 1,
            ...usage,
          });
        }

        return {
          content,
          modelUsed,
          keySlotUsed: keyIdx + 1,
          attemptsUsed: attempts,
          usage,
        };
      } catch (err) {
        lastErr = err instanceof Error ? err : new Error(String(err));
        this.lastError = lastErr.message.slice(0, 160);
      } finally {
        clearTimeout(timer);
      }
    }

    throw lastErr || new Error(`${this.cfg.displayName} auto pool exhausted all candidate models.`);
  }

  public async generateFallbackReplyDetailed(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<OpenSourceCompletionResult> {
    return this.callChatCompletion({
      systemPrompt: `${params.systemInstruction}\n\nRespond ONLY with valid JSON: {"replyText":"...","detectedDistrict":"Standard","noteSummary":"","noteUrgency":"normal"}`,
      userPrompt: params.promptContent,
      timeoutMs: 6_500,
      maxTokens: 320,
    });
  }

  public async generateGroupFallbackReplyDetailed(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<OpenSourceCompletionResult> {
    return this.callChatCompletion({
      systemPrompt: `${params.systemInstruction}\n\nRespond ONLY with valid JSON: {"action":"reply|react|reply_and_react|silent","replyText":"...","reactionEmoji":"😂","shouldQuote":false,"detectedDistrict":"Standard","reason":"short reason"}`,
      userPrompt: params.promptContent,
      timeoutMs: 6_500,
      maxTokens: 280,
    });
  }

  public async generateRawCompletion(params: {
    systemPrompt: string;
    userPrompt: string;
    timeoutMs?: number;
    maxTokens?: number;
    temperature?: number;
  }): Promise<OpenSourceCompletionResult> {
    return this.callChatCompletion({
      systemPrompt: params.systemPrompt,
      userPrompt: params.userPrompt,
      timeoutMs: params.timeoutMs ?? 8_500,
      maxTokens: params.maxTokens ?? 550,
      temperature: params.temperature ?? 0.45,
    });
  }

  public async testHealth(): Promise<OpenSourceHealthTestResult> {
    const started = Date.now();
    if (!this.hasKeys()) {
      return {
        ok: false,
        providerId: this.cfg.providerId,
        displayName: this.cfg.displayName,
        configuredKeysCount: 0,
        discoveredModelsCount: 0,
        testedModel: '',
        latencyMs: 0,
        error: 'API key not configured in environment variables.',
      };
    }
    try {
      await this.getAvailableModels(true);
      const res = await this.callChatCompletion({
        systemPrompt: 'Reply strictly with: OK',
        userPrompt: 'Health ping',
        timeoutMs: 7_000,
        maxTokens: 16,
        temperature: 0,
      });
      return {
        ok: true,
        providerId: this.cfg.providerId,
        displayName: this.cfg.displayName,
        configuredKeysCount: this.cfg.keys.length,
        discoveredModelsCount: this.discoveredModels.length,
        testedModel: res.modelUsed,
        latencyMs: Date.now() - started,
      };
    } catch (err) {
      return {
        ok: false,
        providerId: this.cfg.providerId,
        displayName: this.cfg.displayName,
        configuredKeysCount: this.cfg.keys.length,
        discoveredModelsCount: this.discoveredModels.length,
        testedModel: this.activeModel,
        latencyMs: Date.now() - started,
        error: (err as Error).message.slice(0, 160),
      };
    }
  }

  /**
   * Transcribes Bangla / Banglish / English WhatsApp voice notes via Groq Whisper LPU.
   * Uses `whisper-large-v3` first (best Banglish code-switching accuracy), then falls
   * back to `whisper-large-v3-turbo`. Strictly enforces <= 24 MB safety limit.
   */
  public async transcribeAudio(params: {
    audioBuffer: Buffer;
    mimeType?: string;
    fileName?: string;
    language?: string;
    promptHint?: string;
    timeoutMs?: number;
  }): Promise<WhisperTranscriptionResult> {
    if (this.cfg.providerId !== 'groq') {
      throw new Error(`${this.cfg.displayName} does not support Whisper audio transcriptions.`);
    }
    if (!this.hasKeys()) {
      throw new Error('GROQ_API_KEY is not configured for Whisper voice transcription.');
    }
    const maxBytes = 24 * 1024 * 1024;
    if (!params.audioBuffer || params.audioBuffer.length === 0) {
      throw new Error('Empty audio buffer.');
    }
    if (params.audioBuffer.length > maxBytes) {
      throw new Error(`Audio exceeds 24MB limit (${Math.round(params.audioBuffer.length / (1024 * 1024))}MB).`);
    }

    const startedAt = Date.now();
    const mime = (params.mimeType || 'audio/ogg').split(';')[0].trim() || 'audio/ogg';
    const ext =
      mime.includes('mp4') || mime.includes('m4a')
        ? 'm4a'
        : mime.includes('mpeg') || mime.includes('mp3')
          ? 'mp3'
          : mime.includes('wav')
            ? 'wav'
            : mime.includes('webm')
              ? 'webm'
              : 'ogg';
    const fileName = params.fileName || `voice_note.${ext}`;
    const models = ['whisper-large-v3', 'whisper-large-v3-turbo'];
    const keyOrder = this.pickKeyOrder();
    const timeoutMs = params.timeoutMs ?? 12_000;
    let lastErr: Error | null = null;

    for (let i = 0; i < models.length; i += 1) {
      const model = models[i];
      const keyIdx = keyOrder[i % keyOrder.length];
      const apiKey = this.cfg.keys[keyIdx];
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), timeoutMs);
      try {
        const form = new FormData();
        const arrayBytes = new Uint8Array(params.audioBuffer);
        form.append('file', new Blob([arrayBytes], { type: mime }), fileName);
        form.append('model', model);
        form.append('response_format', 'json');
        if (params.language) form.append('language', params.language);
        form.append(
          'prompt',
          params.promptHint || 'বাংলা ও বাংলিশ কথোপকথন (Bangla, Banglish and English WhatsApp voice note).'
        );

        const resp = await fetch(`${this.cfg.baseUrl}/audio/transcriptions`, {
          method: 'POST',
          headers: { Authorization: `Bearer ${apiKey}` },
          body: form,
          signal: controller.signal,
        });
        const rawBody = await resp.text();
        if (!resp.ok) {
          if (resp.status === 429) {
            this.keyCooldownUntil.set(String(keyIdx), Date.now() + 25_000);
          } else if (resp.status === 401 || resp.status === 403) {
            this.keyCooldownUntil.set(String(keyIdx), Date.now() + 5 * 60_000);
          }
          throw new Error(`Groq Whisper ${model} HTTP ${resp.status}: ${rawBody.slice(0, 140)}`);
        }
        const parsed = JSON.parse(rawBody) as { text?: string };
        const cleanText = String(parsed?.text || '').trim();
        if (!cleanText) {
          throw new Error(`Groq Whisper ${model} returned empty transcript.`);
        }
        this.lastCallAt = new Date().toISOString();
        this.lastError = null;
        return {
          text: cleanText,
          modelUsed: model,
          keySlotUsed: keyIdx + 1,
          latencyMs: Date.now() - startedAt,
        };
      } catch (err) {
        lastErr = err instanceof Error ? err : new Error(String(err));
        this.lastError = lastErr.message.slice(0, 160);
      } finally {
        clearTimeout(timer);
      }
    }

    throw lastErr || new Error('Groq Whisper transcription failed across all models.');
  }
}

export function createGroqAutoPool(): OpenSourceAutoPool {
  const keys = collectEnvKeys(['GROQ_API_KEY'], ['GROQ_API_KEYS']);
  return new OpenSourceAutoPool({
    providerId: 'groq',
    displayName: 'Groq (Open-Source LLM)',
    baseUrl: 'https://api.groq.com/openai/v1',
    modelsPath: '/models',
    chatPath: '/chat/completions',
    keys,
    preferredModel: process.env.GROQ_MODEL || 'auto',
    seedModels: [
      'llama-3.3-70b-versatile',
      'meta-llama/llama-4-scout-17b-16e-instruct',
      'meta-llama/llama-4-maverick-17b-128e-instruct',
      'llama-3.1-8b-instant',
      'qwen/qwen3-32b',
      'gemma2-9b-it',
      'deepseek-r1-distill-llama-70b',
      'moonshotai/kimi-k2-instruct',
    ],
    priorityPatterns: [
      { pattern: /llama-3\.3-70b/i, score: 950 },
      { pattern: /llama-4-maverick/i, score: 920 },
      { pattern: /llama-4-scout/i, score: 900 },
      { pattern: /kimi-k2/i, score: 870 },
      { pattern: /qwen3-32b|qwen-?2\.5-?72b/i, score: 860 },
      { pattern: /llama-3\.1-8b-instant/i, score: 830 },
      { pattern: /deepseek-r1/i, score: 800 },
      { pattern: /gemma2-9b/i, score: 780 },
      { pattern: /llama|qwen|mistral|gemma/i, score: 650 },
    ],
  });
}

export function createHuggingFaceAutoPool(): OpenSourceAutoPool {
  const keys = collectEnvKeys(
    ['HF_TOKEN', 'HUGGINGFACE_TOKEN', 'HUGGINGFACE_API_KEY'],
    ['HF_TOKENS', 'HUGGINGFACE_API_KEYS']
  );
  return new OpenSourceAutoPool({
    providerId: 'huggingface',
    displayName: 'Hugging Face (Inference Router)',
    baseUrl: 'https://router.huggingface.co/v1',
    modelsPath: '/models',
    chatPath: '/chat/completions',
    keys,
    preferredModel: process.env.HF_MODEL || 'auto',
    seedModels: [
      'meta-llama/Llama-3.3-70B-Instruct',
      'Qwen/Qwen2.5-72B-Instruct',
      'Qwen/Qwen3-32B',
      'deepseek-ai/DeepSeek-V3-0324',
      'google/gemma-3-27b-it',
      'mistralai/Mistral-Small-24B-Instruct-2501',
      'meta-llama/Llama-3.1-8B-Instruct',
    ],
    priorityPatterns: [
      { pattern: /llama-3\.3-70b/i, score: 950 },
      { pattern: /qwen2\.5-72b/i, score: 930 },
      { pattern: /deepseek-v3/i, score: 910 },
      { pattern: /qwen3-32b/i, score: 890 },
      { pattern: /gemma-3-27b/i, score: 860 },
      { pattern: /mistral-small/i, score: 820 },
      { pattern: /llama-3\.1-8b/i, score: 790 },
      { pattern: /instruct|chat/i, score: 620 },
    ],
  });
}
