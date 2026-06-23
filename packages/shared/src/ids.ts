export function createId(prefix: string): string {
  const random = createUuid().replaceAll("-", "");
  return `${prefix}_${random}`;
}

function createUuid(): string {
  const runtimeCrypto = (globalThis as { crypto?: { randomUUID?: () => string } }).crypto;
  if (runtimeCrypto?.randomUUID) {
    return runtimeCrypto.randomUUID();
  }

  return "10000000-1000-4000-8000-100000000000".replace(/[018]/g, (value) =>
    (Number(value) ^ (Math.random() * 16) >> (Number(value) / 4)).toString(16)
  );
}
