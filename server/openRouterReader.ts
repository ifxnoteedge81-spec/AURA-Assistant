import { OpenRouterDynamicPool, type DynamicFreePoolStats } from './openRouterDynamicModels.ts';
import { collectSanitizedEnvKeys } from './apiKeySanitizer.ts';

export interface OpenRouterStats {
  configuredKeysCount: number;
  primaryModel: string;
  lastSummaryAt: string | null;
  lastFallbackAt: string | null;
  lastError: string | null;
  dynamicPool?: DynamicFreePoolStats;
}

export interface OpenRouterTurnInput {
  role: 'user' | 'assistant';
  text: string;
  timestamp: string;
}

const DEFAULT_OPENROUTER_MODELS = [
  'openrouter/free',
  'google/gemma-4-26b-a4b-it:free',
  'google/gemma-4-31b-it:free',
];

export function collectConfiguredOpenRouterKeys(): string[] {
  return collectSanitizedEnvKeys(['OPENROUTER_API_KEY'], ['OPENROUTER_API_KEYS'], 15).keys;
}

export class OpenRouterReader {
  private readonly keys: string[];
  private readonly keyWarnings: string[];
  private readonly models: string[];
  private readonly dynamicPool: OpenRouterDynamicPool;
  private lastSummaryAt: string | null = null;
  private lastFallbackAt: string | null = null;
  private lastError: string | null = null;
  private onUsageHook?: (info: {
    model: string;
    promptTokens: number;
    completionTokens: number;
    totalTokens: number;
  }) => void;

  constructor(keys?: string[]) {
    const collected = collectSanitizedEnvKeys(['OPENROUTER_API_KEY'], ['OPENROUTER_API_KEYS'], 15);
    this.keys = keys ?? collected.keys;
    this.keyWarnings = keys ? [] : collected.warnings;
    const rawCustomModel = process.env.OPENROUTER_MODEL?.trim();
    const customModel =
      rawCustomModel && rawCustomModel.toLowerCase() !== 'auto' ? rawCustomModel : undefined;
    this.models = customModel
      ? [customModel, ...DEFAULT_OPENROUTER_MODELS.filter((m) => m !== customModel)]
      : DEFAULT_OPENROUTER_MODELS;
    this.dynamicPool = new OpenRouterDynamicPool(customModel);

    // Pre-warm live free model catalog from https://openrouter.ai/api/v1/models
    if (this.keys.length > 0) {
      void this.dynamicPool.getFreeModels(this.keys[0]);
    } else if (this.keyWarnings.length > 0) {
      this.lastError = this.keyWarnings[0].slice(0, 260);
    }
  }

  public setUsageHook(
    hook: (info: {
      model: string;
      promptTokens: number;
      completionTokens: number;
      totalTokens: number;
    }) => void
  ) {
    this.onUsageHook = hook;
  }

  public getPrimaryKey(): string | undefined {
    return this.keys[0];
  }

  public hasKeys(): boolean {
    return this.keys.length > 0;
  }

  public getStats(): OpenRouterStats {
    const poolStats = this.dynamicPool.getStats();
    return {
      configuredKeysCount: this.keys.length,
      primaryModel: poolStats.activeFreeModel || this.models[0],
      lastSummaryAt: this.lastSummaryAt,
      lastFallbackAt: this.lastFallbackAt,
      lastError: this.lastError,
      dynamicPool: poolStats,
    };
  }

  public async refreshFreeModelsCatalog(): Promise<string[]> {
    return this.dynamicPool.getFreeModels(this.keys[0], true);
  }

  private async callChatCompletion(params: {
    systemPrompt: string;
    userPrompt: string;
    timeoutMs: number;
    maxTokens?: number;
    isHealthCheck?: boolean;
  }): Promise<{
    content: string;
    modelUsed: string;
    usage?: { promptTokens: number; completionTokens: number; totalTokens: number };
  }> {
    if (this.keys.length === 0) {
      const msg = this.keyWarnings[0] || 'OPENROUTER_API_KEY is not configured.';
      this.lastError = msg.slice(0, 260);
      throw new Error(msg);
    }

    try {
      const result = await this.dynamicPool.executeWithModelRotation({
        keys: this.keys,
        systemPrompt: params.systemPrompt,
        userPrompt: params.userPrompt,
        timeoutMs: params.timeoutMs,
        maxTokens: params.maxTokens,
        isHealthCheck: params.isHealthCheck,
      });
      this.lastError = null;
      if (result.usage) {
        this.onUsageHook?.({
          model: result.modelUsed,
          ...result.usage,
        });
      }
      return {
        content: result.content,
        modelUsed: result.modelUsed,
        usage: result.usage,
      };
    } catch (err) {
      const lastErr = err instanceof Error ? err : new Error(String(err));
      this.lastError = lastErr.message.slice(0, 260);
      throw lastErr;
    }
  }

  /**
   * Background Reader Role:
   * Reads full recent inbox messages (including Sir's own manual replies + time-lapse history)
   * and distills a sharp Relationship, Debate & Emotion Profile Summary (< 900 chars)
   * so Gemini replies instantly with complete memory of who the contact is and what was discussed.
   */
  public async summarizeInboxMemory(params: {
    contactName: string;
    existingSummary: string;
    turns: OpenRouterTurnInput[];
    ownerName: string;
  }): Promise<string | null> {
    if (!this.hasKeys() || params.turns.length === 0) return null;

    const transcript = params.turns
      .slice(-20)
      .map((t) => {
        const speaker = t.role === 'user' ? params.contactName || 'Contact' : 'Sir/Assistant';
        const timeTag = t.timestamp ? t.timestamp.slice(0, 16).replace('T', ' ') : '';
        return `[${timeTag}] ${speaker}: ${t.text}`;
      })
      .join('\n');

    const systemPrompt = [
      `You are the silent Inbox Memory Reader & Emotional Strategist for "${params.ownerName || 'Sir'}".`,
      'Your ONLY job is to read the full WhatsApp inbox thread and write a compact, rich memory brief (max 750 characters) in clear English/Banglish/Bengali.',
      'Include: (1) Who this contact seems to be & relationship dynamic, (2) Key facts, promises, arguments/debates, or unresolved topics discussed (especially anything Sir himself said), (3) Contact current emotional mood & recommended emotional/logical reply angle next time.',
      'Output ONLY the concise summary text (no intro, no markdown headers, under 750 chars).',
    ].join('\n');

    const userPrompt = [
      params.existingSummary ? `Previous Summary:\n${params.existingSummary}` : '',
      `Full Recent Inbox Thread (${params.turns.slice(-20).length} messages):\n${transcript}`,
    ]
      .filter(Boolean)
      .join('\n\n');

    const { content: summary } = await this.callChatCompletion({
      systemPrompt,
      userPrompt,
      timeoutMs: 6_500,
      maxTokens: 240,
    });

    this.lastSummaryAt = new Date().toISOString();
    return summary.replace(/\s+/g, ' ').trim().slice(0, 900);
  }

  /**
   * Fail-Safe Responder Role:
   * Only runs if ALL 5 Gemini API keys fail or hit quota in the same cycle,
   * ensuring the user still receives a genuine AI emotional & logical reply.
   */
  public async generateFallbackReply(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<string> {
    const detailed = await this.generateFallbackReplyDetailed(params);
    return detailed.content;
  }

  public async generateFallbackReplyDetailed(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<{
    content: string;
    modelUsed: string;
    usage?: { promptTokens: number; completionTokens: number; totalTokens: number };
  }> {
    const result = await this.callChatCompletion({
      systemPrompt: `${params.systemInstruction}\n\nRespond ONLY with valid JSON: {"replyText":"...","detectedDistrict":"Standard","noteSummary":"","noteUrgency":"normal"}`,
      userPrompt: params.promptContent,
      timeoutMs: 6_500,
      maxTokens: 280,
    });
    this.lastFallbackAt = new Date().toISOString();
    return result;
  }

  /**
   * Group Clone Fail-Safe Role:
   * Runs if Gemini keys fail during a group chat turn so the Owner Clone
   * can still decide smartly: reply, react, reply_and_react, or stay silent.
   */
  public async generateGroupFallbackReply(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<string> {
    const detailed = await this.generateGroupFallbackReplyDetailed(params);
    return detailed.content;
  }

  public async generateGroupFallbackReplyDetailed(params: {
    systemInstruction: string;
    promptContent: string;
  }): Promise<{
    content: string;
    modelUsed: string;
    usage?: { promptTokens: number; completionTokens: number; totalTokens: number };
  }> {
    const result = await this.callChatCompletion({
      systemPrompt: `${params.systemInstruction}\n\nRespond ONLY with valid JSON: {"action":"reply|react|reply_and_react|silent","replyText":"...","reactionEmoji":"😂","shouldQuote":false,"detectedDistrict":"Standard","reason":"short reason"}`,
      userPrompt: params.promptContent,
      timeoutMs: 9_000,
      maxTokens: 280,
    });
    this.lastFallbackAt = new Date().toISOString();
    return result;
  }

  /**
   * Autonomous Multi-Step Agent Fallback (ReAct JSON Tool-Calling Loop):
   * Runs when Gemini keys are temporarily exhausted/unavailable so OpenRouter can still drive
   * the autonomous agent's tools step by step.
   */
  public async generateAgentStepPlan(params: {
    systemPrompt: string;
    transcript: string;
  }): Promise<{
    content: string;
    modelUsed: string;
    usage?: { promptTokens: number; completionTokens: number; totalTokens: number };
  }> {
    const result = await this.callChatCompletion({
      systemPrompt: params.systemPrompt,
      userPrompt: params.transcript,
      timeoutMs: 9_000,
      maxTokens: 650,
    });
    this.lastFallbackAt = new Date().toISOString();
    return result;
  }

  public async testHealth(): Promise<{
    ok: boolean;
    providerId: 'openrouter';
    displayName: string;
    configuredKeysCount: number;
    discoveredModelsCount: number;
    testedModel: string;
    latencyMs: number;
    error?: string;
  }> {
    const started = Date.now();
    const stats = this.getStats();
    if (!this.hasKeys()) {
      const errorMsg =
        this.keyWarnings[0] || 'No OPENROUTER_API_KEY configured in environment secrets.';
      this.lastError = errorMsg.slice(0, 260);
      return {
        ok: false,
        providerId: 'openrouter',
        displayName: 'OpenRouter (Free Failover)',
        configuredKeysCount: 0,
        discoveredModelsCount: 0,
        testedModel: stats.primaryModel,
        latencyMs: Date.now() - started,
        error: errorMsg.slice(0, 260),
      };
    }
    try {
      await this.refreshFreeModelsCatalog();
      const res = await this.callChatCompletion({
        systemPrompt: 'Reply strictly with: OK',
        userPrompt: 'Health ping',
        timeoutMs: 4_500,
        maxTokens: 96,
        isHealthCheck: true,
      });
      const updatedStats = this.getStats();
      return {
        ok: true,
        providerId: 'openrouter',
        displayName: 'OpenRouter (Free Failover)',
        configuredKeysCount: this.keys.length,
        discoveredModelsCount: updatedStats.dynamicPool?.discoveredFreeModelsCount || 0,
        testedModel: res.modelUsed,
        latencyMs: Date.now() - started,
      };
    } catch (err) {
      const updatedStats = this.getStats();
      const errMsg = (err as Error).message.slice(0, 260);
      this.lastError = errMsg;
      return {
        ok: false,
        providerId: 'openrouter',
        displayName: 'OpenRouter (Free Failover)',
        configuredKeysCount: this.keys.length,
        discoveredModelsCount: updatedStats.dynamicPool?.discoveredFreeModelsCount || 0,
        testedModel: updatedStats.primaryModel,
        latencyMs: Date.now() - started,
        error: errMsg,
      };
    }
  }
}

