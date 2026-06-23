import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";
import { customFieldValues, taskTags } from "../src/db/schema";
import { canChangeCustomFieldType, normalizeCustomFieldOptions } from "../src/routes/custom-fields";
import { hasDuplicateIds, normalizeSortOrders } from "../src/routes/lists";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  joins: unknown[];
  where?: unknown;
  limit?: number;
  orderBy?: unknown[];
};

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  updates: [] as Array<{ table: unknown; values?: unknown; where?: unknown }>,
  deletes: [] as Array<{ table: unknown; where?: unknown }>,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.queryCalls = [];
    this.inserts = [];
    this.updates = [];
    this.deletes = [];
  }
}));

function createSelectBuilder(selected?: Record<string, unknown>) {
  const call: QueryCall = { joins: [] };
  if (selected !== undefined) {
    call.selected = selected;
  }
  const builder = {
    from(table: unknown) {
      call.table = table;
      return builder;
    },
    innerJoin(table: unknown, condition: unknown) {
      call.joins.push({ table, condition });
      return builder;
    },
    where(condition: unknown) {
      call.where = condition;
      return builder;
    },
    orderBy(...orderBy: unknown[]) {
      call.orderBy = orderBy;
      return builder;
    },
    limit(limit: number) {
      call.limit = limit;
      return builder;
    },
    then(resolve: (value: unknown[]) => unknown, reject?: (reason: unknown) => unknown) {
      try {
        dbState.queryCalls.push(call);
        const result = dbState.queryResults.shift() ?? [];
        const rows = typeof result === "function" ? result(call) : result;
        return Promise.resolve(rows).then(resolve, reject);
      } catch (error) {
        return Promise.reject(error).then(resolve, reject);
      }
    }
  };

  return builder;
}

function createDbMock() {
  return {
    select: (selected?: Record<string, unknown>) => createSelectBuilder(selected),
    insert: (table: unknown) => ({
      values(values: unknown) {
        dbState.inserts.push({ table, values });
        return Promise.resolve();
      }
    }),
    update: (table: unknown) => {
      const call: { table: unknown; values?: unknown; where?: unknown } = { table };
      return {
        set(values: unknown) {
          call.values = values;
          return this;
        },
        where(condition: unknown) {
          call.where = condition;
          dbState.updates.push(call);
          return Promise.resolve();
        }
      };
    },
    delete: (table: unknown) => {
      const call: { table: unknown; where?: unknown } = { table };
      return {
        where(condition: unknown) {
          call.where = condition;
          dbState.deletes.push(call);
          return Promise.resolve();
        }
      };
    }
  };
}

vi.mock("../src/db/client", () => ({
  createDb: () => createDbMock()
}));

vi.mock("../src/services/sessions", () => ({
  findSessionUserId: vi.fn(async () => "usr_1")
}));

const env = {
  DB: {} as D1Database,
  APP_TIMEZONE: "Asia/Shanghai",
  COOKIE_NAME: "sid",
  SESSION_SECRET: "secret"
};

beforeEach(() => {
  dbState.reset();
});

async function apiRequest(path: string, init: RequestInit = {}) {
  return createApp().request(
    path,
    {
      ...init,
      headers: {
        cookie: "sid=session-token",
        ...(init.headers ?? {}),
        ...(init.body === undefined ? {} : { "content-type": "application/json" })
      }
    },
    env
  );
}

function expectEqCondition(where: unknown, column: unknown, value: string) {
  const queryChunks = (where as { queryChunks?: unknown[] }).queryChunks;

  expect(queryChunks).toEqual(expect.arrayContaining([column, expect.objectContaining({ value })]));
}

describe("normalizeSortOrders", () => {
  it("turns ordered ids into stable integer positions", () => {
    expect(normalizeSortOrders(["list_b", "list_a"])).toEqual([
      { id: "list_b", sortOrder: 1000 },
      { id: "list_a", sortOrder: 2000 }
    ]);
  });
});

describe("metadata API route edge cases", () => {
  it("returns 400 when list reorder ids contain duplicates", async () => {
    const response = await apiRequest("/api/lists/reorder", {
      method: "POST",
      body: JSON.stringify({ ids: ["list_1", "list_1"] })
    });

    await expect(response.json()).resolves.toEqual({ error: "Duplicate ids are not allowed" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 400 when section reorder ids contain duplicates", async () => {
    const response = await apiRequest("/api/sections/reorder", {
      method: "POST",
      body: JSON.stringify({ listId: "list_1", ids: ["sec_1", "sec_1"] })
    });

    await expect(response.json()).resolves.toEqual({ error: "Duplicate ids are not allowed" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not return sections for an archived list", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/sections?listId=list_archived");

    await expect(response.json()).resolves.toEqual({ error: "List not found" });
    expect(response.status).toBe(404);
    expect(dbState.queryCalls).toHaveLength(1);
  });

  it("returns 404 and does not update a section whose list is archived", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/sections/sec_1", {
      method: "PATCH",
      body: JSON.stringify({ name: "Renamed" })
    });

    await expect(response.json()).resolves.toEqual({ error: "Section not found" });
    expect(response.status).toBe(404);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not update a missing list", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/lists/list_missing", {
      method: "PATCH",
      body: JSON.stringify({ name: "Renamed" })
    });

    await expect(response.json()).resolves.toEqual({ error: "List not found" });
    expect(response.status).toBe(404);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not archive a missing list", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/lists/list_missing", {
      method: "DELETE"
    });

    await expect(response.json()).resolves.toEqual({ error: "List not found" });
    expect(response.status).toBe(404);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not update a missing tag", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/tags/tag_missing", {
      method: "PATCH",
      body: JSON.stringify({ name: "Urgent", color: "#f43f5e" })
    });

    await expect(response.json()).resolves.toEqual({ error: "Tag not found" });
    expect(response.status).toBe(404);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not update a custom field whose list is archived", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/custom-fields/field_1", {
      method: "PATCH",
      body: JSON.stringify({ name: "Effort", type: "number" })
    });

    await expect(response.json()).resolves.toEqual({ error: "Custom field not found" });
    expect(response.status).toBe(404);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 404 and does not delete a custom field whose list is archived", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/custom-fields/field_1", {
      method: "DELETE"
    });

    await expect(response.json()).resolves.toEqual({ error: "Custom field not found" });
    expect(response.status).toBe(404);
    expect(dbState.deletes).toHaveLength(0);
  });

  it("returns 400 with a clear message when non-select custom fields include options", async () => {
    dbState.setQueryResults([[{ id: "list_1" }]]);

    const response = await apiRequest("/api/custom-fields", {
      method: "POST",
      body: JSON.stringify({ listId: "list_1", name: "Effort", type: "number", options: ["High"] })
    });

    await expect(response.json()).resolves.toEqual({ error: "Only single_select custom fields can define options" });
    expect(response.status).toBe(400);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("returns 409 when changing a custom field type after values exist", async () => {
    dbState.setQueryResults([[{ id: "field_1", type: "text", listId: "list_1" }], [{ fieldId: "field_1" }]]);

    const response = await apiRequest("/api/custom-fields/field_1", {
      method: "PATCH",
      body: JSON.stringify({ name: "Effort", type: "number" })
    });

    await expect(response.json()).resolves.toEqual({ error: "Custom field type cannot be changed while values exist" });
    expect(response.status).toBe(409);
    expect(dbState.updates).toHaveLength(0);
  });

  it("checks tag delete references by taskTags.tagId", async () => {
    dbState.setQueryResults([[{ id: "tag_1" }], [{ tagId: "tag_1" }]]);

    const response = await apiRequest("/api/tags/tag_1", {
      method: "DELETE"
    });

    await expect(response.json()).resolves.toEqual({ error: "Tag is in use" });
    expect(response.status).toBe(409);
    expect(dbState.queryCalls[1]?.limit).toBe(1);
    expectEqCondition(dbState.queryCalls[1]?.where, taskTags.tagId, "tag_1");
    expect(dbState.deletes).toHaveLength(0);
  });

  it("checks custom field delete references by customFieldValues.fieldId", async () => {
    dbState.setQueryResults([[{ id: "field_1", type: "text", listId: "list_1" }], [{ fieldId: "field_1" }]]);

    const response = await apiRequest("/api/custom-fields/field_1", {
      method: "DELETE"
    });

    await expect(response.json()).resolves.toEqual({ error: "Custom field is in use" });
    expect(response.status).toBe(409);
    expect(dbState.queryCalls[1]?.limit).toBe(1);
    expectEqCondition(dbState.queryCalls[1]?.where, customFieldValues.fieldId, "field_1");
    expect(dbState.deletes).toHaveLength(0);
  });
});

describe("hasDuplicateIds", () => {
  it("detects duplicate ids", () => {
    expect(hasDuplicateIds(["a", "a"])).toBe(true);
    expect(hasDuplicateIds(["a", "b"])).toBe(false);
  });
});

describe("normalizeCustomFieldOptions", () => {
  it("rejects options on non-select custom fields", () => {
    expect(normalizeCustomFieldOptions({ type: "text", options: ["A"] })).toEqual({
      success: false,
      error: "Only single_select custom fields can define options"
    });
  });

  it("requires at least one option for single_select custom fields", () => {
    expect(normalizeCustomFieldOptions({ type: "single_select" })).toEqual({
      success: false,
      error: "single_select custom fields require at least one option"
    });
  });

  it("normalizes single_select options to JSON", () => {
    expect(normalizeCustomFieldOptions({ type: "single_select", options: ["A", "B"] })).toEqual({
      success: true,
      optionsJson: "[\"A\",\"B\"]"
    });
  });

  it("normalizes non-select options to null", () => {
    expect(normalizeCustomFieldOptions({ type: "text" })).toEqual({
      success: true,
      optionsJson: null
    });
  });
});

describe("canChangeCustomFieldType", () => {
  it("rejects type changes when values already reference the field", () => {
    expect(canChangeCustomFieldType({ currentType: "text", nextType: "number", hasValues: true })).toEqual({
      success: false,
      error: "Custom field type cannot be changed while values exist"
    });
  });

  it("allows same-type updates when values already reference the field", () => {
    expect(canChangeCustomFieldType({ currentType: "text", nextType: "text", hasValues: true })).toEqual({
      success: true
    });
  });
});
