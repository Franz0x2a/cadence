import type { Env } from "../env";

export interface ExportPayload {
  version: 1;
  exportedAt: string;
  userId: string;
  data: Record<string, unknown[]>;
}

export function exportUserData(_env: Env, userId: string): ExportPayload {
  return {
    version: 1,
    exportedAt: new Date().toISOString(),
    userId,
    data: {}
  };
}

export function validateImportPayload(value: unknown): value is ExportPayload {
  if (value === null || typeof value !== "object" || Array.isArray(value)) {
    return false;
  }

  const payload = value as Record<string, unknown>;
  return payload.version === 1 && typeof payload.exportedAt === "string" && isNonEmptyString(payload.userId);
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === "string" && value.length > 0;
}
