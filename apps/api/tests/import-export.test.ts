import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";
import { importUserData, validateImportPayload } from "../src/services/import-export-service";
import type { ExportPayload } from "../src/services/import-export-service";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  joins: unknown[];
  where?: unknown;
  orderBy?: unknown[];
};

type DbMock = {
  select: (selected?: Record<string, unknown>) => ReturnType<typeof createSelectBuilder>;
  insert: (table: unknown) => { values: (values: unknown) => Promise<void> };
  delete: (table: unknown) => { where: (condition: unknown) => Promise<void> };
  transaction?: <T>(callback: (tx: DbMock) => Promise<T> | T) => Promise<T>;
};

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  deletes: [] as Array<{ table: unknown; where?: unknown }>,
  transactionCalls: 0,
  failInsertTable: undefined as unknown,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.queryCalls = [];
    this.inserts = [];
    this.deletes = [];
    this.transactionCalls = 0;
    this.failInsertTable = undefined;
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

function createDbMock(): DbMock {
  const db = createDbMockBase();
  db.transaction = async <T>(callback: (tx: DbMock) => Promise<T> | T) => {
    dbState.transactionCalls += 1;
    const staged = {
      inserts: [] as Array<{ table: unknown; values: unknown }>,
      deletes: [] as Array<{ table: unknown; where?: unknown }>
    };
    const tx = createDbMockBase(staged);
    const result = await callback(tx);
    dbState.inserts.push(...staged.inserts);
    dbState.deletes.push(...staged.deletes);
    return result;
  };
  return db;
}

function createDbMockBase(staged?: {
  inserts: Array<{ table: unknown; values: unknown }>;
  deletes: Array<{ table: unknown; where?: unknown }>;
}): DbMock {
  const target = staged ?? dbState;
  return {
    select: (selected?: Record<string, unknown>) => createSelectBuilder(selected),
    insert: (table: unknown) => ({
      values(values: unknown) {
        if (table === dbState.failInsertTable) {
          return Promise.reject(new Error("insert failed"));
        }
        target.inserts.push({ table, values });
        return Promise.resolve();
      }
    }),
    delete: (table: unknown) => {
      const call: { table: unknown; where?: unknown } = { table };
      return {
        where(condition: unknown) {
          call.where = condition;
          target.deletes.push(call);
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
  vi.clearAllMocks();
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

describe("validateImportPayload", () => {
  it("accepts a version 1 export payload", () => {
    expect(
      validateImportPayload({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: {}
      })
    ).toBe(true);
  });

  it("rejects invalid payloads", () => {
    expect(validateImportPayload(null)).toBe(false);
    expect(validateImportPayload({ version: 2, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: 123, userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1", data: null })).toBe(
      false
    );
    expect(
      validateImportPayload({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: { lists: {} }
      })
    ).toBe(false);
  });
});

describe("import/export routes", () => {
  it("returns current-user application data without auth secrets", async () => {
    dbState.setQueryResults([
      [
        {
          id: "list_1",
          userId: "usr_1",
          name: "Work",
          color: "#0f766e",
          sortOrder: 1000,
          archivedAt: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      [],
      [],
      [
        {
          id: "task_1",
          userId: "usr_1",
          listId: "list_1",
          sectionId: null,
          title: "Plan",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      [],
      [
        {
          id: "tag_1",
          userId: "usr_1",
          name: "Focus",
          color: null
        }
      ],
      [{ taskId: "task_1", tagId: "tag_1" }],
      [],
      [],
      [],
      []
    ]);

    const response = await apiRequest("/api/export");
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toMatchObject({
      version: 1,
      exportedAt: expect.any(String),
      userId: "usr_1",
      data: {
        lists: [expect.objectContaining({ id: "list_1", userId: "usr_1", name: "Work" })],
        sections: [],
        repeatRules: [],
        tasks: [expect.objectContaining({ id: "task_1", userId: "usr_1", title: "Plan" })],
        checklistItems: [],
        tags: [expect.objectContaining({ id: "tag_1", userId: "usr_1", name: "Focus" })],
        taskTags: [{ taskId: "task_1", tagId: "tag_1" }],
        customFieldDefinitions: [],
        customFieldValues: [],
        reminderDeliveries: [],
        dailyCadences: []
      }
    });
    expect(JSON.stringify(body)).not.toContain("passwordHash");
    expect(JSON.stringify(body)).not.toContain("tokenHash");
    expect(JSON.stringify(body)).not.toContain("sessions");
    expect(JSON.stringify(body)).not.toContain("users");
    expect(dbState.queryCalls).toHaveLength(11);
  });

  it("does not export task tag joins outside current-user tasks and tags", async () => {
    dbState.setQueryResults([
      [],
      [],
      [],
      [{ id: "task_1", userId: "usr_1", title: "Owned task" }],
      [],
      [{ id: "tag_1", userId: "usr_1", name: "Owned tag" }],
      [
        { taskId: "task_1", tagId: "tag_1" },
        { taskId: "task_other", tagId: "tag_1" },
        { taskId: "task_1", tagId: "tag_other" }
      ],
      [],
      [],
      [],
      []
    ]);

    const response = await apiRequest("/api/export");
    const body = (await response.json()) as { data: { taskTags: unknown[] } };

    expect(response.status).toBe(200);
    expect(body.data.taskTags).toEqual([{ taskId: "task_1", tagId: "tag_1" }]);
  });

  it("returns 400 for invalid import payloads", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload: { version: 2 } })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("returns 400 and does not mutate data when import rows are missing required fields", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({
        overwrite: true,
        payload: {
          version: 1,
          exportedAt: "2026-06-23T10:00:00.000Z",
          userId: "usr_export",
          data: { lists: [{}] }
        }
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
    expect(dbState.transactionCalls).toBe(0);
  });

  it("returns 400 for invalid JSON import bodies", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: "{"
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("requires overwrite confirmation for imports", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({
        overwrite: false,
        payload: createExportPayload()
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "Import overwrite confirmation is required" });
    expect(response.status).toBe(400);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("rejects rows that reference foreign keys outside the imported payload without mutating data", async () => {
    const payload = createExportPayload({
      lists: [
        {
          id: "list_imported",
          userId: "usr_other",
          name: "Imported",
          color: null,
          sortOrder: 1000,
          archivedAt: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      sections: [
        {
          id: "section_external_list",
          userId: "usr_other",
          listId: "list_external",
          name: "External list",
          sortOrder: 1000,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      tasks: [
        {
          id: "task_imported",
          userId: "usr_other",
          listId: "list_imported",
          sectionId: null,
          title: "Imported task",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        },
        {
          id: "task_external_list",
          userId: "usr_other",
          listId: "list_external",
          sectionId: null,
          title: "External list",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 2000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      checklistItems: [
        {
          id: "checklist_imported",
          userId: "usr_other",
          taskId: "task_imported",
          title: "Imported item",
          checked: false,
          sortOrder: 1000,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        },
        {
          id: "checklist_external_task",
          userId: "usr_other",
          taskId: "task_external",
          title: "External task",
          checked: false,
          sortOrder: 2000,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      customFieldDefinitions: [
        {
          id: "field_imported",
          userId: "usr_other",
          listId: "list_imported",
          name: "Imported field",
          type: "text",
          optionsJson: null,
          sortOrder: 1000,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        },
        {
          id: "field_external_list",
          userId: "usr_other",
          listId: "list_external",
          name: "External list field",
          type: "text",
          optionsJson: null,
          sortOrder: 2000,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      customFieldValues: [
        {
          id: "field_value_imported",
          userId: "usr_other",
          taskId: "task_imported",
          fieldId: "field_imported",
          valueJson: "\"ok\"",
          updatedAt: "2026-06-01T00:00:00.000Z"
        },
        {
          id: "field_value_external_field",
          userId: "usr_other",
          taskId: "task_imported",
          fieldId: "field_external",
          valueJson: "\"bad\"",
          updatedAt: "2026-06-01T00:00:00.000Z"
        },
        {
          id: "field_value_external_task",
          userId: "usr_other",
          taskId: "task_external",
          fieldId: "field_imported",
          valueJson: "\"bad\"",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      reminderDeliveries: [
        {
          id: "delivery_imported",
          userId: "usr_other",
          taskId: "task_imported",
          reminderAt: "2026-06-02T09:00:00.000Z",
          channel: "telegram",
          status: "sent",
          attemptCount: 1,
          lastError: null,
          sentAt: "2026-06-02T09:00:01.000Z",
          createdAt: "2026-06-02T09:00:00.000Z"
        },
        {
          id: "delivery_external_task",
          userId: "usr_other",
          taskId: "task_external",
          reminderAt: "2026-06-02T10:00:00.000Z",
          channel: "telegram",
          status: "sent",
          attemptCount: 1,
          lastError: null,
          sentAt: "2026-06-02T10:00:01.000Z",
          createdAt: "2026-06-02T10:00:00.000Z"
        }
      ]
    });

    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
    expect(validateImportPayload(payload)).toBe(false);
    expect(dbState.transactionCalls).toBe(0);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
    expect(payload.data.sections).toHaveLength(1);
    expect(payload.data.tasks).toHaveLength(2);
    expect(payload.data.checklistItems).toHaveLength(2);
    expect(payload.data.customFieldDefinitions).toHaveLength(2);
    expect(payload.data.customFieldValues).toHaveLength(3);
    expect(payload.data.reminderDeliveries).toHaveLength(2);
  });

  it("rejects tasks whose section belongs to a different list", async () => {
    const payload = createExportPayload({
      lists: [
        createListRow({ id: "list_task" }),
        createListRow({ id: "list_section" })
      ],
      sections: [createSectionRow({ id: "section_other", listId: "list_section" })],
      tasks: [createTaskRow({ id: "task_imported", listId: "list_task", sectionId: "section_other" })]
    });

    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
    expect(validateImportPayload(payload)).toBe(false);
    expect(dbState.transactionCalls).toBe(0);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("rejects custom field values whose field belongs to a different task list", async () => {
    const payload = createExportPayload({
      lists: [
        createListRow({ id: "list_task" }),
        createListRow({ id: "list_field" })
      ],
      tasks: [createTaskRow({ id: "task_imported", listId: "list_task" })],
      customFieldDefinitions: [createCustomFieldDefinitionRow({ id: "field_imported", listId: "list_field" })],
      customFieldValues: [
        {
          id: "field_value_imported",
          userId: "usr_other",
          taskId: "task_imported",
          fieldId: "field_imported",
          valueJson: "\"bad\"",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ]
    });

    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
    expect(validateImportPayload(payload)).toBe(false);
    expect(dbState.transactionCalls).toBe(0);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("rolls back staged deletes and inserts when an insert fails during import", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.failInsertTable = tasks;
    const payload = createExportPayload({
      lists: [createListRow({ id: "list_imported" })],
      tasks: [createTaskRow({ id: "task_imported", listId: "list_imported" })]
    });

    await expect(importUserData(env, "usr_1", payload)).rejects.toThrow("insert failed");
    expect(dbState.transactionCalls).toBe(1);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("overwrites current-user data, rewrites direct userId fields, and returns a summary", async () => {
    const { lists, taskTags, tasks } = await import("../src/db/schema");
    const payload = createExportPayload({
      lists: [
        {
          id: "list_imported",
          userId: "usr_other",
          name: "Imported",
          color: null,
          sortOrder: 1000,
          archivedAt: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      tasks: [
        {
          id: "task_imported",
          userId: "usr_other",
          listId: "list_imported",
          sectionId: null,
          title: "Imported task",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      tags: [{ id: "tag_imported", userId: "usr_other", name: "Imported tag", color: null }],
      taskTags: [{ taskId: "task_imported", tagId: "tag_imported" }]
    });

    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload })
    });
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toEqual({
      ok: true,
      summary: {
        lists: 1,
        sections: 0,
        repeatRules: 0,
        tasks: 1,
        checklistItems: 0,
        tags: 1,
        taskTags: 1,
        customFieldDefinitions: 0,
        customFieldValues: 0,
        reminderDeliveries: 0,
        dailyCadences: 0
      }
    });
    expect(dbState.transactionCalls).toBe(1);
    expect(dbState.deletes.length).toBeGreaterThan(0);
    expect(dbState.deletes.some((operation) => operation.table === taskTags)).toBe(true);
    expect(dbState.deletes.some((operation) => operation.table === tasks)).toBe(true);
    expect(dbState.inserts).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          table: lists,
          values: [expect.objectContaining({ id: "list_imported", userId: "usr_1", name: "Imported" })]
        }),
        expect.objectContaining({
          table: tasks,
          values: [expect.objectContaining({ id: "task_imported", userId: "usr_1", title: "Imported task" })]
        }),
        expect.objectContaining({
          table: taskTags,
          values: [{ taskId: "task_imported", tagId: "tag_imported" }]
        })
      ])
    );
    const insertedValues = dbState.inserts.flatMap((operation) => (Array.isArray(operation.values) ? operation.values : [operation.values]));
    expect(insertedValues.some((value) => value !== null && typeof value === "object" && (value as { userId?: unknown }).userId === "usr_other")).toBe(
      false
    );
  });
});

function createExportPayload(data: Partial<Record<string, unknown[]>> = {}): ExportPayload {
  return {
    version: 1,
    exportedAt: "2026-06-23T10:00:00.000Z",
    userId: "usr_export",
    data: {
      lists: [],
      sections: [],
      repeatRules: [],
      tasks: [],
      checklistItems: [],
      tags: [],
      taskTags: [],
      customFieldDefinitions: [],
      customFieldValues: [],
      reminderDeliveries: [],
      dailyCadences: [],
      ...data
    }
  };
}

function createListRow(overrides: Record<string, unknown> = {}) {
  return {
    id: "list_imported",
    userId: "usr_other",
    name: "Imported",
    color: null,
    sortOrder: 1000,
    archivedAt: null,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    ...overrides
  };
}

function createSectionRow(overrides: Record<string, unknown> = {}) {
  return {
    id: "section_imported",
    userId: "usr_other",
    listId: "list_imported",
    name: "Imported section",
    sortOrder: 1000,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    ...overrides
  };
}

function createTaskRow(overrides: Record<string, unknown> = {}) {
  return {
    id: "task_imported",
    userId: "usr_other",
    listId: "list_imported",
    sectionId: null,
    title: "Imported task",
    notes: null,
    status: "open",
    priority: "none",
    dueDate: null,
    startAt: null,
    reminderAt: null,
    completedAt: null,
    sortOrder: 1000,
    repeatRuleId: null,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    deletedAt: null,
    ...overrides
  };
}

function createCustomFieldDefinitionRow(overrides: Record<string, unknown> = {}) {
  return {
    id: "field_imported",
    userId: "usr_other",
    listId: "list_imported",
    name: "Imported field",
    type: "text",
    optionsJson: null,
    sortOrder: 1000,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    ...overrides
  };
}
