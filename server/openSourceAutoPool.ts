// ============================================================================
// WaNexus Open-Source LLM Auto Pool (Groq Open-Source LPU + Hugging Face Router)
// - Multi-key rotation (e.g. GROQ_API_KEY_1..10, HF_TOKEN_1..10)
// - Automatic live model discovery from /models endpoint (auto mode!)
// - ByteString header & key sanitization (immune to hidden Unicode/quotes/Bearer)
// - Live provider-count & ungated-weight scoring for Hugging Face Router
// - Per-model cooldowns & automatic failover on 429/5xx/404/403/decommissioned
// - Strips <think>...</think> blocks so WhatsApp replies stay clean & human
// - Zero telemetry, zero hardcoded keys
// ============================================================================

import {
  collectSanitizedEnvKeys,
  sanitizeApiKey,
  toByteStringHeader,
} from './apiKeySanitizer.ts';

export interface OpenSourcePoolConfig {
  providerId: 'groq' | 'huggingface';
  displayName: string;
  baseUrl: string;
  modelsPath: string;
  chatPath: string;
  keys: string[];
  keyWarnings?: string[];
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

interface DiscoveredModelMeta {
  liveProvidersCount: number;
  mandatoryReasoning: boolean;
  supportsReasoningNone: boolean;
  supportsReasoningLow: boolean;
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
  /lyria/i,
];

export function stripThinkBlocks(raw: string): string {
  return String(raw || '')
    .replace(/<think>[\s\S]*?<\/think>/gi, '')
    .replace(/^<think>[\s\S]*$/gi, '')
    .trim();
}

export class OpenSourceAutoPool {
  private readonly cfg: OpenSourcePoolConfig;
  private readonly cacheTtlMs: number;
  private readonly keyWarnings: string[];
  private discoveredModels: string[] = [];
  private readonly modelMetaMap = new Map<string, DiscoveredModelMeta>();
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
    this.keyWarnings = cfg.keyWarnings || [];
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
    } else if (this.keyWarnings.length > 0) {
      this.lastError = this.keyWarnings[0].slice(0, 260);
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

  private buildAuthHeader(rawKey: string): string {
    const cleaned = sanitizeApiKey(rawKey).value;
    if (!cleaned) {
      throw new Error(`${this.cfg.displayName} API key is empty or invalid after sanitization.`);
    }
    return toByteStringHeader(`Bearer ${cleaned}`);
  }

  private scoreModel(modelId: string): number {
    const lower = modelId.toLowerCase();
    const pref = (this.cfg.preferredModel || '').trim().toLowerCase();
    if (pref && pref !== 'auto' && lower === pref) return 10_000;

    let score = 100;
    for (const rule of this.cfg.priorityPatterns) {
      if (rule.pattern.test(lower) && rule.score > score) {
        score = rule.score;
      }
    }

    const meta = this.modelMetaMap.get(modelId);
    if (meta) {
      // Multi-provider models on HF Router are significantly more reliable
      score += Math.min(200, meta.liveProvidersCount * 10);
      // Strongly prefer standard non-reasoning models or models that allow reasoning_effort: "none"
      if (!meta.mandatoryReasoning && meta.supportsReasoningNone) {
        score += 140;
      } else if (!meta.mandatoryReasoning) {
        score += 120;
      } else {
        score -= 120;
      }
    }

    // Prefer general conversational Instruct models over coder-only checkpoints for WhatsApp chat
    if (/\bcoder\b|-coder/i.test(lower)) {
      score -= 160;
    }

    // On Hugging Face, Google Gemma and Meta Llama repos often enforce per-account gated licenses
    // that trigger 403 errors unless the token owner accepted the model card terms on huggingface.co.
    // Keep them available as fallbacks, ranked below ungated Apache/MIT models (Qwen/DeepSeek/GLM/Phi).
    if (this.cfg.providerId === 'huggingface') {
      if (/^google\/gemma/i.test(lower)) score -= 260;
      if (/^meta-llama\//i.test(lower)) score -= 200;
    }

    return score;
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
        const timer = setTimeout(() => controller.abort(), 7_500);
        try {
          const resp = await fetch(`${this.cfg.baseUrl}${this.cfg.modelsPath}`, {
            method: 'GET',
            headers: {
              Authorization: this.buildAuthHeader(this.cfg.keys[0]),
              Accept: 'application/json',
            },
            signal: controller.signal,
          });
          if (!resp.ok) {
            const errTxt = await resp.text().catch(() => '');
            throw new Error(`HTTP ${resp.status}${errTxt ? `: ${errTxt.slice(0, 120)}` : ''}`);
          }
          const json = (await resp.json()) as {
            data?: Array<{
              id?: string;
              active?: boolean;
              pipeline_tag?: string;
              architecture?: { output_modalities?: string[] };
              reasoning?: {
                mandatory?: boolean;
                default_enabled?: boolean;
                supported_efforts?: string[];
              };
              providers?: Array<{ provider?: string; status?: string; is_free?: boolean }>;
            }>;
          };
          const rows = Array.isArray(json?.data) ? json.data : [];
          this.modelMetaMap.clear();

          const filtered = rows
            .filter((row) => {
              const id = String(row?.id || '').trim();
              if (!this.isChatCandidate(id, row.active)) return false;
              if (row.pipeline_tag && !/text-generation|conversational/i.test(row.pipeline_tag)) {
                return false;
              }
              const outMod = row.architecture?.output_modalities;
              if (Array.isArray(outMod) && outMod.length > 0 && !outMod.includes('text')) {
                return false;
              }
              const supportedEfforts = Array.isArray(row.reasoning?.supported_efforts)
                ? row.reasoning.supported_efforts.map((e) => String(e || '').toLowerCase())
                : [];
              const hasReasoningMeta = Boolean(row.reasoning);
              if (Array.isArray(row.providers) && row.providers.length > 0) {
                const liveProviders = row.providers.filter((p) => p?.status === 'live');
                if (liveProviders.length === 0) return false;
                this.modelMetaMap.set(id, {
                  liveProvidersCount: liveProviders.length,
                  mandatoryReasoning: Boolean(row.reasoning?.mandatory),
                  supportsReasoningNone: !hasReasoningMeta || supportedEfforts.includes('none'),
                  supportsReasoningLow: supportedEfforts.includes('low'),
                });
              } else if (hasReasoningMeta) {
                this.modelMetaMap.set(id, {
                  liveProvidersCount: 1,
                  mandatoryReasoning: Boolean(row.reasoning?.mandatory),
                  supportsReasoningNone: supportedEfforts.includes('none'),
                  supportsReasoningLow: supportedEfforts.includes('low'),
                });
              }
              return true;
            })
            .map((row) => String(row.id).trim());

          // Trust live catalog whenever >= 3 valid chat models are returned so dead seeds aren't injected
          const pool =
            filtered.length >= 3
              ? [...new Set(filtered)]
              : [...new Set([...filtered, ...this.cfg.seedModels])];

          const ranked = pool
            .filter((id) => this.isChatCandidate(id))
            .sort((a, b) => this.scoreModel(b) - this.scoreModel(a));

          if (ranked.length > 0) {
            this.discoveredModels = ranked.slice(0, 40);
            if (!this.discoveredModels.includes(this.activeModel)) {
              this.activeModel = this.discoveredModels[0];
            } else if (this.discoveredModels[0]) {
              this.activeModel = this.discoveredModels[0];
            }
          }
          this.lastModelsSyncMs = Date.now();
          this.lastModelsSyncAt = new Date().toISOString();
          if (this.lastError && this.lastError.startsWith('Model sync:')) {
            this.lastError = null;
          }
          return this.discoveredModels;
        } finally {
          clearTimeout(timer);
        }
      } catch (err) {
        this.lastModelsSyncMs = Date.now() - this.cacheTtlMs + 2 * 60_000; // retry in 2 min
        this.lastError = `Model sync: ${(err as Error).message.slice(0, 220)}`;
        return this.discoveredModels;
      } finally {
        this.syncPromise = null;
      }
    })();

    return this.syncPromise;
  }

  private getOrderedCandidates(ignoreCooldown = false): string[] {
    if (ignoreCooldown) {
      return [...this.discoveredModels];
    }
    const now = Date.now();
    const ready: string[] = [];
    const cooling: string[] = [];
    for (const model of this.discoveredModels) {
      const exp = this.modelCooldownUntil.get(model) || 0;
      if (exp <= now) ready.push(model);
      else cooling.push(model);
    }
    return ready.length > 0 ? ready : cooling.slice(0, 5);
  }

  private pickKeyOrder(ignoreCooldown = false): number[] {
    const now = Date.now();
    const total = this.cfg.keys.length;
    const indices: number[] = [];
    for (let i = 0; i < total; i += 1) {
      const idx = (this.nextKeyIndex + i) % total;
      indices.push(idx);
    }
    this.nextKeyIndex = (this.nextKeyIndex + 1) % total;
    if (ignoreCooldown) return indices;
    const ready = indices.filter((idx) => (this.keyCooldownUntil.get(String(idx)) || 0) <= now);
    return ready.length > 0 ? ready : indices;
  }

  private summarizeFailures(attemptErrors: string[], lastErr: Error | null): string {
    if (attemptErrors.length === 0) {
      return lastErr?.message || `${this.cfg.displayName} auto pool exhausted all candidate models.`;
    }
    const joined = attemptErrors.join(' | ');
    if (/bytestring/i.test(joined)) {
      return `${this.cfg.displayName}: API key contains invalid non-ASCII character(s). Re-paste raw key in Render Environment (${attemptErrors[0]})`.slice(
        0,
        260
      );
    }
    if (
      this.cfg.providerId === 'groq' &&
      /401|403|invalid api key/i.test(joined)
    ) {
      const warn = this.keyWarnings.length > 0 ? `${this.keyWarnings[0]} ` : '';
      return `${warn}Groq rejected GROQ_API_KEY (create/paste a fresh key from console.groq.com/keys): ${attemptErrors[0]}`.slice(
        0,
        260
      );
    }
    if (
      this.cfg.providerId === 'huggingface' &&
      /sufficient permissions|inference providers|does not have/i.test(joined)
    ) {
      return `HF_TOKEN needs 'Make calls to Inference Providers' permission enabled at huggingface.co/settings/tokens (${attemptErrors[0]})`.slice(
        0,
        260
      );
    }
    if (
      this.cfg.providerId === 'huggingface' &&
      /401|unauthorized|invalid.*token/i.test(joined)
    ) {
      return `Hugging Face rejected HF_TOKEN (HTTP 401 — verify token at huggingface.co/settings/tokens): ${attemptErrors[0]}`.slice(
        0,
        260
      );
    }
    if (
      this.cfg.providerId === 'huggingface' &&
      /402|payment required|credits|depleted|monthly/i.test(joined)
    ) {
      return `Hugging Face free monthly inference credits exhausted (${attemptErrors[0]})`.slice(0, 260);
    }
    if (attemptErrors.length === 1) {
      return attemptErrors[0].slice(0, 260);
    }
    return `${this.cfg.displayName} (${attemptErrors.length} models failed): ${attemptErrors
      .slice(0, 3)
      .join(' ; ')}`.slice(0, 260);
  }

  private resolveReasoningEffortForModel(model: string): 'none' | 'low' | undefined {
    const meta = this.modelMetaMap.get(model);
    if (meta) {
      if (meta.mandatoryReasoning) {
        return meta.supportsReasoningLow ? 'low' : undefined;
      }
      if (meta.supportsReasoningNone) {
        // Explicit 'none' prevents DeepSeek-V4 / Qwen3.8 / Kimi-K3 from burning max_tokens thinking
        return 'none';
      }
      if (meta.supportsReasoningLow) {
        return 'low';
      }
      return undefined;
    }
    const lower = model.toLowerCase();
    if (this.cfg.providerId === 'groq' && /qwen3|gpt-oss/.test(lower)) {
      return /gpt-oss/.test(lower) ? 'low' : 'none';
    }
    if (
      this.cfg.providerId === 'huggingface' &&
      /deepseek-v4|qwen3\.|qwen4|kimi-k3|glm-5/i.test(lower)
    ) {
      return 'none';
    }
    return undefined;
  }

  private async callChatCompletion(params: {
    systemPrompt: string;
    userPrompt: string;
    timeoutMs: number;
    maxTokens: number;
    temperature?: number;
    isHealthCheck?: boolean;
  }): Promise<OpenSourceCompletionResult> {
    if (!this.hasKeys()) {
      const hint = this.keyWarnings[0] || `${this.cfg.displayName} API key is not configured.`;
      this.lastError = hint.slice(0, 260);
      throw new Error(hint);
    }

    await this.getAvailableModels(false).catch(() => {});
    const candidates = this.getOrderedCandidates(Boolean(params.isHealthCheck));
    const keyOrder = this.pickKeyOrder(Boolean(params.isHealthCheck));
    const maxAttempts = params.isHealthCheck
      ? Math.min(10, Math.max(candidates.length, 4))
      : Math.min(8, Math.max(candidates.length, 3));
    const startedAt = Date.now();
    const maxTotalMs = params.isHealthCheck
      ? Math.max(params.timeoutMs * 4, 22_000)
      : Math.max(params.timeoutMs + 4_500, 14_000);
    let attempts = 0;
    let lastErr: Error | null = null;
    const attemptErrors: string[] = [];

    for (let mIdx = 0; mIdx < candidates.length && attempts < maxAttempts; mIdx += 1) {
      if (attempts > 0 && Date.now() - startedAt > maxTotalMs) break;
      const model = candidates[mIdx];
      const keyIdx = keyOrder[attempts % keyOrder.length];
      const apiKey = this.cfg.keys[keyIdx];
      attempts += 1;

      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), params.timeoutMs);
      try {
        const meta = this.modelMetaMap.get(model);
        const reasoningEffort = this.resolveReasoningEffortForModel(model);
        const effectiveMaxTokens = meta?.mandatoryReasoning
          ? Math.max(params.maxTokens, 512)
          : reasoningEffort === 'low'
            ? Math.max(params.maxTokens, 320)
            : params.maxTokens;

        const sendChat = async (withReasoningEffort: boolean) => {
          const payload: Record<string, unknown> = {
            model,
            messages: [
              { role: 'system', content: params.systemPrompt },
              { role: 'user', content: params.userPrompt },
            ],
            temperature: params.temperature ?? 0.65,
            max_tokens: effectiveMaxTokens,
          };
          if (withReasoningEffort && reasoningEffort) {
            payload.reasoning_effort = reasoningEffort;
          }
          const resp = await fetch(`${this.cfg.baseUrl}${this.cfg.chatPath}`, {
            method: 'POST',
            headers: {
              Authorization: this.buildAuthHeader(apiKey),
              'Content-Type': 'application/json',
              Accept: 'application/json',
              'User-Agent': 'WaNexus-Server/3.0',
            },
            body: JSON.stringify(payload),
            signal: controller.signal,
          });
          const rawBody = await resp.text();
          return { resp, rawBody };
        };

        let { resp, rawBody } = await sendChat(Boolean(reasoningEffort));
        // If a provider/model rejects reasoning_effort with HTTP 400, immediately retry without it
        if (
          resp.status === 400 &&
          reasoningEffort &&
          /reasoning_effort|reasoning|unsupported|unknown parameter|invalid value/i.test(rawBody)
        ) {
          ({ resp, rawBody } = await sendChat(false));
        }

        if (!resp.ok) {
          const shortErr = rawBody.slice(0, 160).replace(/\s+/g, ' ');
          const isGatedRepoErr = /gated|access|license|accept|authorized list/i.test(shortErr);
          const isMissingHfPerm =
            this.cfg.providerId === 'huggingface' &&
            resp.status === 403 &&
            /sufficient permissions|inference providers|does not have/i.test(shortErr);
          const isHfCreditsGone =
            this.cfg.providerId === 'huggingface' &&
            (resp.status === 402 || /credits|depleted|monthly.*limit/i.test(shortErr));

          if (resp.status === 429) {
            this.keyCooldownUntil.set(String(keyIdx), Date.now() + 25_000);
            this.modelCooldownUntil.set(model, Date.now() + 30_000);
          } else if (
            resp.status === 404 ||
            /decommission|not found|not supported|does not exist/i.test(shortErr)
          ) {
            this.modelCooldownUntil.set(model, Date.now() + 60 * 60_000);
          } else if (resp.status === 401 || resp.status === 403) {
            // If token itself is invalid/unauthorized (vs single-model gated 403), cool down key briefly
            if (!isGatedRepoErr) {
              this.keyCooldownUntil.set(String(keyIdx), Date.now() + 2 * 60_000);
            }
            this.modelCooldownUntil.set(model, Date.now() + 30 * 60_000);
          } else {
            this.modelCooldownUntil.set(model, Date.now() + 45_000);
          }
          const nextModel = candidates[mIdx + 1] || candidates[0];
          this.lastModelRotationReason = `${model} HTTP ${resp.status} -> ${nextModel}`;
          attemptErrors.push(`${model} HTTP ${resp.status}: ${shortErr.slice(0, 100)}`);

          // Fast-abort on account-level errors so we return immediately with exact cause
          if (
            (resp.status === 401 || isMissingHfPerm || isHfCreditsGone) &&
            this.cfg.keys.length === 1
          ) {
            throw new Error(`__FAST_ABORT__:${this.cfg.displayName} ${model} HTTP ${resp.status}: ${shortErr}`);
          }
          throw new Error(`${this.cfg.displayName} ${model} HTTP ${resp.status}: ${shortErr}`);
        }

        const parsed = JSON.parse(rawBody) as {
          choices?: Array<{
            message?: {
              content?: string | null;
              reasoning_content?: string | null;
              reasoning?: string | null;
            };
          }>;
          model?: string;
          usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number };
        };
        const msgObj = parsed?.choices?.[0]?.message;
        const rawContent = msgObj?.content || '';
        const content = stripThinkBlocks(rawContent);
        if (!content) {
          this.modelCooldownUntil.set(model, Date.now() + 60_000);
          const exhaustedByThinking = Boolean(
            (msgObj?.reasoning_content || msgObj?.reasoning || '').trim() ||
              /<think>/i.test(rawContent)
          );
          attemptErrors.push(
            exhaustedByThinking
              ? `${model} spent token budget on thinking (empty content)`
              : `${model} empty content`
          );
          throw new Error(`${this.cfg.displayName} ${model} returned empty content`);
        }

        const modelUsed = parsed?.model || model;
        this.activeModel = modelUsed;
        this.lastCallAt = new Date().toISOString();
        this.lastError = null;
        this.modelCooldownUntil.delete(model);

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
        const msg = lastErr.message;
        if (!msg.includes('HTTP ') && !msg.includes('empty content')) {
          attemptErrors.push(`${model}: ${msg.slice(0, 90)}`);
        }
        if (msg.startsWith('__FAST_ABORT__:') && this.cfg.keys.length === 1) {
          break;
        }
      } finally {
        clearTimeout(timer);
      }
    }

    const summary = this.summarizeFailures(attemptErrors, lastErr);
    this.lastError = summary;
    throw new Error(summary);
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
      timeoutMs: 9_000,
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
      const errorMsg =
        this.keyWarnings[0] || 'API key not configured in environment variables.';
      this.lastError = errorMsg.slice(0, 260);
      return {
        ok: false,
        providerId: this.cfg.providerId,
        displayName: this.cfg.displayName,
        configuredKeysCount: 0,
        discoveredModelsCount: 0,
        testedModel: '',
        latencyMs: 0,
        error: errorMsg.slice(0, 260),
      };
    }
    try {
      await this.getAvailableModels(true);
      const res = await this.callChatCompletion({
        systemPrompt: 'Reply strictly with: OK',
        userPrompt: 'Health ping',
        timeoutMs: 5_500,
        maxTokens: 256,
        temperature: 0,
        isHealthCheck: true,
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
      const msg = (err as Error).message.slice(0, 260);
      this.lastError = msg;
      return {
        ok: false,
        providerId: this.cfg.providerId,
        displayName: this.cfg.displayName,
        configuredKeysCount: this.cfg.keys.length,
        discoveredModelsCount: this.discoveredModels.length,
        testedModel: this.activeModel,
        latencyMs: Date.now() - started,
        error: msg,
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
      throw new Error(
        `Audio exceeds 24MB limit (${Math.round(params.audioBuffer.length / (1024 * 1024))}MB).`
      );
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
          params.promptHint ||
            'বাংলা ও বাংলিশ কথোপকথন (Bangla, Banglish and English WhatsApp voice note).'
        );

        const resp = await fetch(`${this.cfg.baseUrl}/audio/transcriptions`, {
          method: 'POST',
          headers: { Authorization: this.buildAuthHeader(apiKey) },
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
        this.lastError = lastErr.message.slice(0, 260);
      } finally {
        clearTimeout(timer);
      }
    }

    throw lastErr || new Error('Groq Whisper transcription failed across all models.');
  }
}

export function createGroqAutoPool(): OpenSourceAutoPool {
  const { keys, warnings } = collectSanitizedEnvKeys(['GROQ_API_KEY'], ['GROQ_API_KEYS']);
  return new OpenSourceAutoPool({
    providerId: 'groq',
    displayName: 'Groq (Open-Source LLM)',
    baseUrl: 'https://api.groq.com/openai/v1',
    modelsPath: '/models',
    chatPath: '/chat/completions',
    keys,
    keyWarnings: warnings,
    preferredModel: process.env.GROQ_MODEL || 'auto',
    seedModels: [
      'llama-3.3-70b-versatile',
      'meta-llama/llama-4-scout-17b-16e-instruct',
      'meta-llama/llama-4-maverick-17b-128e-instruct',
      'llama-3.1-8b-instant',
      'qwen/qwen3-32b',
      'openai/gpt-oss-20b',
      'openai/gpt-oss-120b',
      'moonshotai/kimi-k2-instruct',
    ],
    priorityPatterns: [
      { pattern: /llama-3\.3-70b/i, score: 950 },
      { pattern: /llama-4-maverick/i, score: 920 },
      { pattern: /llama-4-scout/i, score: 900 },
      { pattern: /kimi-k2/i, score: 870 },
      { pattern: /qwen3-32b|qwen-?2\.5-?72b/i, score: 860 },
      { pattern: /llama-3\.1-8b-instant/i, score: 830 },
      { pattern: /gpt-oss-120b|gpt-oss-20b/i, score: 815 },
      { pattern: /deepseek-r1/i, score: 780 },
      { pattern: /llama|qwen|mistral|gemma/i, score: 650 },
    ],
  });
}

export function createHuggingFaceAutoPool(): OpenSourceAutoPool {
  const { keys, warnings } = collectSanitizedEnvKeys(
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
    keyWarnings: warnings,
    preferredModel: process.env.HF_MODEL || 'auto',
    seedModels: [
      'Qwen/Qwen3-235B-A22B-Instruct-2507',
      'Qwen/Qwen3-Next-80B-A3B-Instruct',
      'deepseek-ai/DeepSeek-V4.1-Flash-1214',
      'Qwen/Qwen3.8-27B',
      'Qwen/Qwen4-35B-A3B',
      'deepseek-ai/DeepSeek-V4.1-Flash',
      'zai-org/GLM-5.2',
      'microsoft/phi-4',
      'meta-llama/Llama-3.3-70B-Instruct',
      'meta-llama/Llama-3.1-8B-Instruct',
    ],
    priorityPatterns: [
      { pattern: /qwen3-235b-a22b-instruct|qwen3-next-80b-a3b-instruct/i, score: 980 },
      { pattern: /deepseek-v4\.1-flash-1214|deepseek-v4\.1-flash/i, score: 955 },
      { pattern: /qwen3\.8-27b|qwen4-35b-a3b/i, score: 945 },
      { pattern: /phi-4/i, score: 920 },
      { pattern: /qwen2\.5-72b|qwen3-32b|qwen3-235b/i, score: 905 },
      { pattern: /deepseek-v4|deepseek-v3/i, score: 890 },
      { pattern: /glm-5\.2|glm-5\.3-flash|glm-4\.7-flash/i, score: 860 },
      { pattern: /llama-3\.3-70b|llama-3\.1-8b/i, score: 820 },
      { pattern: /gpt-oss-20b|gpt-oss-120b/i, score: 780 },
      { pattern: /mistral-small|nemotron/i, score: 760 },
      { pattern: /instruct|chat/i, score: 650 },
    ],
  });
}
