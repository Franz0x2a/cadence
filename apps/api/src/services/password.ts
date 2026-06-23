const ITERATIONS = 210000;
const KEY_LENGTH_BYTES = 32;
const HASH = "SHA-256";

export async function hashPassword(password: string): Promise<string> {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await deriveKey(password, salt, ITERATIONS);

  return `pbkdf2$${ITERATIONS}$${encodeBase64(salt)}$${encodeBase64(key)}`;
}

export async function verifyPassword(password: string, encoded: string): Promise<boolean> {
  const parts = encoded.split("$");
  if (parts.length !== 4) {
    return false;
  }

  const [scheme, iterationsValue, saltValue, expectedValue] = parts;
  const iterations = Number(iterationsValue);

  if (scheme !== "pbkdf2" || iterations !== ITERATIONS || !saltValue || !expectedValue) {
    return false;
  }

  try {
    const salt = decodeBase64(saltValue);
    const expected = decodeBase64(expectedValue);
    const actual = await deriveKey(password, salt, iterations);

    return timingSafeEqual(actual, expected);
  } catch {
    return false;
  }
}

async function deriveKey(password: string, salt: Uint8Array, iterations: number): Promise<Uint8Array> {
  const saltBuffer = new ArrayBuffer(salt.byteLength);
  new Uint8Array(saltBuffer).set(salt);
  const material = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: HASH, salt: saltBuffer, iterations },
    material,
    KEY_LENGTH_BYTES * 8
  );

  return new Uint8Array(bits);
}

function timingSafeEqual(actual: Uint8Array, expected: Uint8Array): boolean {
  let diff = actual.length ^ expected.length;
  const length = Math.max(actual.length, expected.length);

  for (let index = 0; index < length; index += 1) {
    diff |= (actual[index] ?? 0) ^ (expected[index] ?? 0);
  }

  return diff === 0;
}

const BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

function encodeBase64(bytes: Uint8Array): string {
  let output = "";

  for (let index = 0; index < bytes.length; index += 3) {
    const first = bytes[index] ?? 0;
    const second = bytes[index + 1] ?? 0;
    const third = bytes[index + 2] ?? 0;
    const value = (first << 16) | (second << 8) | third;

    output += BASE64_ALPHABET[(value >> 18) & 63];
    output += BASE64_ALPHABET[(value >> 12) & 63];
    output += index + 1 < bytes.length ? BASE64_ALPHABET[(value >> 6) & 63] : "=";
    output += index + 2 < bytes.length ? BASE64_ALPHABET[value & 63] : "=";
  }

  return output;
}

function decodeBase64(value: string): Uint8Array {
  if (value.length % 4 !== 0) {
    throw new Error("Invalid base64 length");
  }

  const padding = value.endsWith("==") ? 2 : value.endsWith("=") ? 1 : 0;
  const output = new Uint8Array((value.length / 4) * 3 - padding);
  let offset = 0;

  for (let index = 0; index < value.length; index += 4) {
    const chunk = [
      decodeBase64Char(value[index]),
      decodeBase64Char(value[index + 1]),
      value[index + 2] === "=" ? 0 : decodeBase64Char(value[index + 2]),
      value[index + 3] === "=" ? 0 : decodeBase64Char(value[index + 3])
    ];
    const first = chunk[0] ?? 0;
    const second = chunk[1] ?? 0;
    const third = chunk[2] ?? 0;
    const fourth = chunk[3] ?? 0;
    const combined = (first << 18) | (second << 12) | (third << 6) | fourth;

    if (offset < output.length) output[offset] = (combined >> 16) & 255;
    offset += 1;
    if (offset < output.length) output[offset] = (combined >> 8) & 255;
    offset += 1;
    if (offset < output.length) output[offset] = combined & 255;
    offset += 1;
  }

  return output;
}

function decodeBase64Char(value: string | undefined): number {
  if (!value) {
    throw new Error("Invalid base64 character");
  }
  const decoded = BASE64_ALPHABET.indexOf(value);
  if (decoded === -1) {
    throw new Error("Invalid base64 character");
  }
  return decoded;
}
