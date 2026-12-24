// ============================================================================
// WaNexus API Key & HTTP Header ByteString Sanitizer
// - Prevents Node.js fetch() "Cannot convert argument to a ByteString" crashes
//   when secrets on Render/Termux contain hidden Unicode, smart quotes,
//   newlines, zero-width spaces, or accidental "Bearer " prefixes.
// - Zero telemetry, zero hardcoded keys.
// ============================================================================

export interface SanitizedKeyResult {
  value: string;
  hadInvalidChars: boolean;
  hasMaskedEllipsis: boolean;
  isPlaceholder: boolean;
}

const PLACEHOLDER_KEY_RE =
  /^(?:YOUR_|MY_|PLACEHOLDER|REPLACE_|TODO|PASTE_|ENTER_|EXAMPLE_)/i;

/**
 * Strips quotes, "Bearer " prefix, whitespace/newlines, and non-ASCII chars (> 0x7E)
 * so every HTTP Authorization header is guaranteed valid printable ASCII (ByteString).
 */
export function sanitizeApiKey(raw: string | undefined | null): SanitizedKeyResult {
  const original = String(raw || '');
  if (!original.trim()) {
    return {
      value: '',
      hadInvalidChars: false,
      hasMaskedEllipsis: false,
      isPlaceholder: false,
    };
  }

  let working = original.trim();
  // Detect masked key strings copied from UIs (e.g. "gsk_abc…xyz" or "gsk_abc...xyz")
  const hasMaskedEllipsis = working.includes('…') || /\.{3,}/.test(working);

  // Strip accidental "ENV_NAME=" prefix if user pasted a full .env line into Render Value box
  working = working
    .replace(
      /^(?:GROQ_API_KEY|HF_TOKEN|HUGGINGFACE_TOKEN|HUGGINGFACE_API_KEY|OPENROUTER_API_KEY|GEMINI_API_KEY)(?:_\d+)?\s*=\s*/i,
      ''
    )
    .trim();

  // Strip wrapping ASCII/smart quotes
  working = working.replace(/^["'`“”‘’]+|["'`“”‘’]+$/g, '').trim();
  // Strip accidental "Bearer " prefix
  working = working.replace(/^bearer\s+/i, '').trim();
  // Strip wrapping quotes once more in case of '"Bearer ..."'
  working = working.replace(/^["'`“”‘’]+|["'`“”‘’]+$/g, '').trim();

  // Keep only printable ASCII token characters (0x21..0x7E)
  const asciiOnly = working.replace(/[^\x21-\x7E]/g, '');
  const hadInvalidChars = asciiOnly !== working;
  const isPlaceholder = !asciiOnly || PLACEHOLDER_KEY_RE.test(asciiOnly);

  return {
    value: asciiOnly,
    hadInvalidChars,
    hasMaskedEllipsis,
    isPlaceholder,
  };
}

/**
 * Converts arbitrary header string values (URLs, titles, tokens) to safe
 * 7-bit printable ASCII ByteString so fetch() Headers never throw >255 errors.
 */
export function toByteStringHeader(raw: string | undefined | null, fallback = ''): string {
  const cleaned = String(raw || '')
    .replace(/[^\x20-\x7E]/g, '')
    .trim();
  return cleaned || fallback;
}

export function collectSanitizedEnvKeys(
  prefixes: string[],
  multiVarNames: string[],
  minLength = 10
): { keys: string[]; warnings: string[] } {
  const ordered: string[] = [];
  const seen = new Set<string>();
  const warnings: string[] = [];

  const push = (val: string | undefined, sourceName: string) => {
    if (!val || !val.trim()) return;
    const res = sanitizeApiKey(val);
    if (res.hasMaskedEllipsis) {
      warnings.push(
        `${sourceName} appears masked/truncated ('...' or '…'); paste the complete raw key.`
      );
      return;
    }
    if (res.hadInvalidChars) {
      warnings.push(
        `${sourceName} contained non-ASCII/hidden characters that were auto-stripped.`
      );
    }
    if (res.isPlaceholder || res.value.length < minLength) return;
    if (!seen.has(res.value)) {
      seen.add(res.value);
      ordered.push(res.value);
    }
  };

  for (const prefix of prefixes) {
    for (let i = 1; i <= 10; i += 1) {
      push(process.env[`${prefix}_${i}`], `${prefix}_${i}`);
    }
    push(process.env[prefix], prefix);
  }
  for (const multi of multiVarNames) {
    const raw = process.env[multi];
    if (raw) {
      for (const part of raw.split(/[\r\n,;]+/)) {
        push(part, multi);
      }
    }
  }

  return { keys: ordered, warnings };
}
