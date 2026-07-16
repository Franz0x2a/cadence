import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { extname, join, relative } from "node:path";

const root = process.cwd();
const failures = [];

function fail(message) {
  failures.push(message);
}

function read(path) {
  return readFileSync(join(root, path), "utf8");
}

function readJson(path) {
  return JSON.parse(read(path));
}

function assertOrdered(scriptName, fragments) {
  const script = readJson("package.json").scripts?.[scriptName];
  if (typeof script !== "string") {
    fail(`Missing root script: ${scriptName}`);
    return;
  }
  let previous = -1;
  for (const fragment of fragments) {
    const index = script.indexOf(fragment);
    if (index === -1) {
      fail(`Root ${scriptName} script is missing: ${fragment}`);
    } else if (index <= previous) {
      fail(`Root ${scriptName} script has the wrong command order`);
    }
    previous = index;
  }
}

function walk(path) {
  const absolute = join(root, path);
  if (!existsSync(absolute)) {
    return [];
  }
  const ignoredDirectories = new Set(["node_modules", "target", "dist", ".git", ".worktrees"]);
  const result = [];
  for (const entry of readdirSync(absolute)) {
    const child = join(absolute, entry);
    const childRelative = relative(root, child).replaceAll("\\", "/");
    if (statSync(child).isDirectory()) {
      if (!ignoredDirectories.has(entry)) {
        result.push(...walk(childRelative));
      }
    } else {
      result.push(childRelative);
    }
  }
  return result;
}

assertOrdered("build", [
  "pnpm --filter @cadence/shared build",
  "pnpm --filter @cadence/web build",
  "pnpm --filter @cadence/api build"
]);
assertOrdered("test", [
  "pnpm --filter @cadence/shared test",
  "pnpm --filter @cadence/web test",
  "pnpm --filter @cadence/api test"
]);

const expectedApiScripts = {
  dev: "mvn quarkus:dev",
  lint: "mvn -DskipTests compile",
  typecheck: "mvn -DskipTests compile",
  test: "mvn test",
  build: "mvn -DskipTests package"
};
const apiPackage = readJson("apps/api/package.json");
if (JSON.stringify(apiPackage.scripts) !== JSON.stringify(expectedApiScripts)) {
  fail("apps/api/package.json does not expose the Maven wrapper scripts");
}
if (Object.hasOwn(apiPackage, "dependencies") || Object.hasOwn(apiPackage, "devDependencies")) {
  fail("apps/api/package.json still declares the legacy JavaScript runtime dependencies");
}

const removedPaths = [
  "apps/api/drizzle.config.ts",
  "apps/api/migrations",
  "apps/api/tsconfig.json",
  "apps/api/vitest.config.ts",
  "apps/api/wrangler.toml",
  "apps/api/tests",
  "docs/deployment/cloudflare.md"
];
for (const path of removedPaths) {
  if (existsSync(join(root, path))) {
    fail(`Legacy runtime path still exists: ${path}`);
  }
}
for (const path of walk("apps/api/src")) {
  if (extname(path) === ".ts") {
    fail(`Legacy TypeScript API source still exists: ${path}`);
  }
}

const forbiddenPatterns = [
  ["wrangler", /\bwrangler\b/i],
  ["Cloudflare Pages", /Cloudflare Pages/i],
  ["Cron Triggers", /Cron Triggers/i],
  ["D1Database", /\bD1Database\b/],
  ["@cloudflare/workers-types", /@cloudflare\/workers-types/],
  ["drizzle-orm", /\bdrizzle-orm\b/],
  ["drizzle-kit", /\bdrizzle-kit\b/]
];
const activeFiles = [
  "package.json",
  "pnpm-lock.yaml",
  "README.md",
  ...walk("apps/api"),
  ...walk("docs/deployment")
].filter((path, index, all) => all.indexOf(path) === index);
for (const path of activeFiles) {
  const extension = extname(path);
  if (!["", ".java", ".json", ".md", ".mjs", ".properties", ".toml", ".ts", ".tsx", ".xml", ".yaml", ".yml"]
    .includes(extension)) {
    continue;
  }
  const content = read(path);
  for (const [label, pattern] of forbiddenPatterns) {
    if (pattern.test(content)) {
      fail(`Active runtime reference ${label} remains in ${path}`);
    }
  }
}

if (!existsSync(join(root, "Dockerfile"))) {
  fail("Dockerfile is missing");
} else {
  const dockerfile = read("Dockerfile");
  const stages = dockerfile.match(/^FROM /gm) ?? [];
  if (stages.length !== 3) fail("Dockerfile must contain exactly three stages");
  if (!dockerfile.includes("node:24-alpine")) fail("Dockerfile is missing the Node 24 web stage");
  if (!dockerfile.includes("maven:3.9-eclipse-temurin-21")) fail("Dockerfile is missing the Java 21 Maven stage");
  if (!dockerfile.includes("eclipse-temurin:21-jre")) fail("Dockerfile is missing the Java 21 runtime stage");
  const sharedBuildIndex = dockerfile.indexOf("pnpm --filter @cadence/shared build");
  const tsconfigCopyIndex = dockerfile.search(/^COPY .*\btsconfig\.base\.json\b.*$/m);
  const parityCopyIndex = dockerfile.search(/^COPY parity(?:\s|$).*$/m);
  if (tsconfigCopyIndex === -1 || tsconfigCopyIndex > sharedBuildIndex) {
    fail("Dockerfile must copy tsconfig.base.json before building the shared package");
  }
  if (parityCopyIndex === -1 || parityCopyIndex > sharedBuildIndex) {
    fail("Dockerfile must copy parity fixtures before building the shared package");
  }
  if (!dockerfile.includes("sqlite3")) fail("Dockerfile runtime does not install sqlite3");
  if (!/^USER cadence$/m.test(dockerfile)) fail("Dockerfile runtime does not switch to the cadence user");
  if (!dockerfile.includes('CMD ["java", "-jar", "/app/quarkus-run.jar"]')) {
    fail("Dockerfile does not use the required exec-form Java command");
  }
}

if (!existsSync(join(root, ".dockerignore"))) {
  fail(".dockerignore is missing");
} else {
  const dockerignore = read(".dockerignore");
  for (const entry of [".git", ".worktrees", ".superpowers", ".playwright-mcp", ".agents", "node_modules", "dist", "target", ".env", "backups"]) {
    if (!dockerignore.includes(entry)) {
      fail(`.dockerignore is missing: ${entry}`);
    }
  }
}

if (!existsSync(join(root, "docs/deployment/docker.md"))) {
  fail("Docker deployment documentation is missing");
}

if (failures.length > 0) {
  console.error(`Runtime verification failed (${failures.length}):`);
  failures.forEach((failure, index) => console.error(`${index + 1}. ${failure}`));
  process.exitCode = 1;
} else {
  console.log("Runtime verification passed");
}
