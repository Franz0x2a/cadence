import { beforeEach, describe, expect, it, vi } from "vitest";
import { getUserDtoById } from "../src/services/auth-service";
import { hashPassword, verifyPassword } from "../src/services/password";
import { shouldUseSecureCookie } from "../src/routes/auth";

const db = vi.hoisted(() => ({
  query: {
    users: {
      findFirst: vi.fn()
    }
  }
}));

vi.mock("../src/db/client", () => ({
  createDb: () => db
}));

describe("password service", () => {
  it("verifies a correct password and rejects an incorrect password", async () => {
    const hash = await hashPassword("correct horse battery staple");

    await expect(verifyPassword("correct horse battery staple", hash)).resolves.toBe(true);
    await expect(verifyPassword("wrong password", hash)).resolves.toBe(false);
  });

  it("rejects malformed password hashes", async () => {
    await expect(verifyPassword("password", "bad scheme$210000$AAAA$AAAA")).resolves.toBe(false);
    await expect(verifyPassword("password", "pbkdf2$210000$!!!!$AAAA")).resolves.toBe(false);
    await expect(verifyPassword("password", "pbkdf2$not-a-number$AAAA$AAAA")).resolves.toBe(false);
    await expect(verifyPassword("password", "pbkdf2$999999999$AAAA$AAAA")).resolves.toBe(false);
    await expect(verifyPassword("password", "pbkdf2$210000$AAAA$AAAA$extra")).resolves.toBe(false);
  });
});

describe("auth service", () => {
  beforeEach(() => {
    db.query.users.findFirst.mockReset();
  });

  it("returns a safe user DTO by id", async () => {
    db.query.users.findFirst.mockResolvedValue({
      id: "usr_1",
      email: "admin@example.com",
      passwordHash: "pbkdf2$secret",
      displayName: "Admin",
      role: "admin",
      createdAt: "2026-06-23T00:00:00.000Z",
      updatedAt: "2026-06-23T00:00:00.000Z"
    });

    const user = await getUserDtoById({ DB: {} as D1Database, APP_TIMEZONE: "Asia/Shanghai", COOKIE_NAME: "sid", SESSION_SECRET: "secret" }, "usr_1");

    expect(user).toEqual({
      id: "usr_1",
      email: "admin@example.com",
      displayName: "Admin",
      role: "admin"
    });
    expect(user).not.toHaveProperty("passwordHash");
  });
});

describe("shouldUseSecureCookie", () => {
  it("allows insecure cookies for local HTTP development only", () => {
    expect(shouldUseSecureCookie("http://localhost:8787/api/auth/login")).toBe(false);
    expect(shouldUseSecureCookie("http://127.0.0.1:8787/api/auth/login")).toBe(false);
    expect(shouldUseSecureCookie("https://localhost:8787/api/auth/login")).toBe(true);
    expect(shouldUseSecureCookie("https://cadence.example.com/api/auth/login")).toBe(true);
    expect(shouldUseSecureCookie("http://cadence.example.com/api/auth/login")).toBe(true);
  });
});
