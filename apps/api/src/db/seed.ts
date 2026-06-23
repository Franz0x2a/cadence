import { createId } from "@cadence/shared";
import { hashPassword as defaultHashPassword } from "../services/password";

declare const process:
  | {
      env: Record<string, string | undefined>;
      argv: string[];
      exitCode?: number;
    }
  | undefined;

export interface SeedOptions {
  env?: Record<string, string | undefined>;
  executeSql?: (sql: string) => Promise<void>;
  createUserId?: () => string;
  hashPassword?: (password: string) => Promise<string>;
  now?: () => Date;
}

export async function seed(options: SeedOptions = {}) {
  const env = options.env ?? getProcessEnv();
  const email = requireValue(env.ADMIN_EMAIL, "ADMIN_EMAIL").trim().toLowerCase();
  const password = requireValue(env.ADMIN_PASSWORD, "ADMIN_PASSWORD");

  if (!email) {
    throw new Error("ADMIN_EMAIL is required");
  }
  if (!password) {
    throw new Error("ADMIN_PASSWORD is required");
  }
  if (!isValidEmail(email)) {
    throw new Error("ADMIN_EMAIL must be a valid email address");
  }
  if (password.trim().length === 0) {
    throw new Error("ADMIN_PASSWORD must not be empty");
  }

  const now = (options.now ?? (() => new Date()))().toISOString();
  const passwordHash = await (options.hashPassword ?? defaultHashPassword)(password);
  const sql = buildAdminUpsertSql({
    userId: (options.createUserId ?? (() => createId("usr")))(),
    email,
    passwordHash,
    now
  });

  await (options.executeSql ?? executeSqlWithWrangler)(sql);
}

function requireValue(value: string | undefined, name: string): string {
  if (value === undefined) {
    throw new Error(`${name} is required`);
  }

  return value;
}

interface AdminUpsertInput {
  userId: string;
  email: string;
  passwordHash: string;
  now: string;
}

function buildAdminUpsertSql(input: AdminUpsertInput): string {
  return `INSERT INTO users (id, email, password_hash, display_name, role, created_at, updated_at)
VALUES (${sqlString(input.userId)}, ${sqlString(input.email)}, ${sqlString(input.passwordHash)}, 'Administrator', 'admin', ${sqlString(input.now)}, ${sqlString(input.now)})
ON CONFLICT(email) DO UPDATE SET
  password_hash = excluded.password_hash,
  display_name = excluded.display_name,
  role = excluded.role,
  updated_at = excluded.updated_at;`;
}

function sqlString(value: string): string {
  return `'${value.replaceAll("'", "''")}'`;
}

function isValidEmail(value: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}

type NodeFsPromises = {
  mkdir(path: string, options: { recursive: boolean }): Promise<void>;
  writeFile(path: string, contents: string, encoding: "utf8"): Promise<void>;
  unlink(path: string): Promise<void>;
};

type NodeChildProcess = {
  spawn(command: string, args: string[], options: { stdio: "inherit"; shell: boolean }): SpawnedProcess;
};

type SpawnedProcess = {
  on(event: "close", listener: (code: number | null) => void): SpawnedProcess;
  on(event: "error", listener: (error: Error) => void): SpawnedProcess;
};

const dynamicImport = new Function("specifier", "return import(specifier)") as (specifier: string) => Promise<unknown>;

async function executeSqlWithWrangler(sql: string): Promise<void> {
  const args = getProcessArgv();
  const isRemote = args.includes("--remote");
  const mode = isRemote ? "--remote" : "--local";
  const database = isRemote ? "cadence" : "cadence-local";
  const sqlFile = `.wrangler/admin-seed-${Date.now()}.sql`;
  const { mkdir, writeFile, unlink } = (await dynamicImport("node:fs/promises")) as NodeFsPromises;

  await mkdir(".wrangler", { recursive: true });
  await writeFile(sqlFile, sql, "utf8");

  try {
    const exitCode = await runCommand("wrangler", ["d1", "execute", database, mode, "--file", sqlFile]);
    if (exitCode !== 0) {
      throw new Error(`Admin seed failed with exit code ${exitCode}`);
    }
  } finally {
    await unlink(sqlFile).catch(() => undefined);
  }
}

async function runCommand(command: string, args: string[]): Promise<number> {
  const { spawn } = (await dynamicImport("node:child_process")) as NodeChildProcess;

  return new Promise((resolve, reject) => {
    spawn(command, args, { stdio: "inherit", shell: true })
      .on("error", reject)
      .on("close", (code) => resolve(code ?? 1));
  });
}

function isSeedEntrypoint(): boolean {
  const entrypoint = getProcessArgv()[1]?.replaceAll("\\", "/");

  return Boolean(entrypoint?.endsWith("/src/db/seed.ts"));
}

if (isSeedEntrypoint()) {
  try {
    await seed();
    console.info("Admin seed applied.");
  } catch (error) {
    console.error(error instanceof Error ? error.message : String(error));
    if (typeof process !== "undefined") {
      process.exitCode = 1;
    }
  }
}

function getProcessEnv(): Record<string, string | undefined> {
  return typeof process === "undefined" ? {} : process.env;
}

function getProcessArgv(): string[] {
  return typeof process === "undefined" ? [] : process.argv;
}
