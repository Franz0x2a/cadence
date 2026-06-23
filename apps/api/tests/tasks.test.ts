import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  where?: unknown;
  limit?: number;
};

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  updates: [] as Array<{ table: unknown; values?: unknown; where?: unknown }>,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.queryCalls = [];
    this.inserts = [];
    this.updates = [];
  }
}));

function createSelectBuilder(selected?: Record<string, unknown>) {
  const call: QueryCall = {};
  const builder = {
    from(table: unknown) {
      call.table = table;
      return builder;
    },
    where(condition: unknown) {
      call.where = condition;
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

  if (selected !== undefined) {
    call.selected = selected;
  }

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

describe("buildSortUpdates", () => {
  it("turns ordered task ids into stable integer positions", async () => {
    const { buildSortUpdates } = await import("../src/services/task-service");

    expect(buildSortUpdates(["task_2", "task_1"])).toEqual([
      { id: "task_2", sortOrder: 1000 },
      { id: "task_1", sortOrder: 2000 }
    ]);
  });
});

describe("reorderTasks", () => {
  it("rejects duplicate task ids", async () => {
    const { reorderTasks } = await import("../src/services/task-service");

    await expect(
      reorderTasks({ DB: {} as D1Database } as never, "usr_1", {
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1", "task_1"]
      })
    ).rejects.toThrow("Duplicate task ids are not allowed");

    expect(dbState.queryCalls).toHaveLength(0);
    expect(dbState.updates).toHaveLength(0);
  });

  it("rejects task ids from another list", async () => {
    const { reorderTasks } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_2", sectionId: "sec_1" }
      ]
    ]);

    await expect(
      reorderTasks({ DB: {} as D1Database } as never, "usr_1", {
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1", "task_2"]
      })
    ).rejects.toThrow("Tasks must belong to the same list and section");

    expect(dbState.updates).toHaveLength(0);
  });

  it("rejects task ids from another section", async () => {
    const { reorderTasks } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_1", sectionId: "sec_2" }
      ]
    ]);

    await expect(
      reorderTasks({ DB: {} as D1Database } as never, "usr_1", {
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1", "task_2"]
      })
    ).rejects.toThrow("Tasks must belong to the same list and section");

    expect(dbState.updates).toHaveLength(0);
  });
});

describe("task service CRUD", () => {
  it("creates an open task scoped to the current user", async () => {
    const { createTask } = await import("../src/services/task-service");

    const result = await createTask(env, "usr_1", {
      listId: "list_1",
      sectionId: null,
      title: "Write plan",
      priority: "medium",
      dueDate: "2026-06-24",
      reminderAt: null
    });

    expect(result.id).toMatch(/^task_/);
    expect(dbState.inserts).toHaveLength(1);
    expect(dbState.inserts[0]?.values).toMatchObject({
      id: result.id,
      userId: "usr_1",
      listId: "list_1",
      sectionId: null,
      title: "Write plan",
      status: "open",
      priority: "medium",
      dueDate: "2026-06-24",
      repeatRuleId: null,
      deletedAt: null
    });
  });

  it("returns not found when completing a missing task", async () => {
    const { completeTask } = await import("../src/services/task-service");
    dbState.setQueryResults([[]]);

    await expect(completeTask(env, "usr_1", "task_missing")).rejects.toMatchObject({
      message: "Task not found",
      status: 404
    });

    expect(dbState.updates).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("completes a repeating task and inserts the next open task", async () => {
    const { completeTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        {
          id: "task_1",
          userId: "usr_1",
          listId: "list_1",
          sectionId: "sec_1",
          title: "Water plants",
          notes: "Kitchen first",
          status: "open",
          priority: "low",
          dueDate: "2026-06-20",
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: "rr_1",
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      [
        {
          id: "rr_1",
          userId: "usr_1",
          mode: "by_schedule",
          frequency: "daily",
          interval: 7,
          daysOfWeekJson: null,
          dayOfMonth: null,
          isMonthEnd: false,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ]
    ]);

    const result = await completeTask(env, "usr_1", "task_1");

    expect(result.id).toBe("task_1");
    expect(result.nextTaskId).toMatch(/^task_/);
    expect(dbState.updates[0]?.values).toMatchObject({
      status: "completed"
    });
    expect(dbState.inserts).toHaveLength(1);
    expect(dbState.inserts[0]?.values).toMatchObject({
      id: result.nextTaskId,
      userId: "usr_1",
      listId: "list_1",
      sectionId: "sec_1",
      title: "Water plants",
      notes: "Kitchen first",
      status: "open",
      priority: "low",
      dueDate: "2026-06-27",
      repeatRuleId: "rr_1",
      completedAt: null,
      deletedAt: null
    });
  });

  it("reopens a task by clearing completion fields", async () => {
    const { reopenTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        {
          id: "task_1",
          userId: "usr_1",
          listId: "list_1",
          sectionId: null,
          title: "Draft",
          notes: null,
          status: "completed",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: "2026-06-23T10:00:00.000Z",
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-23T10:00:00.000Z",
          deletedAt: null
        }
      ]
    ]);

    await reopenTask(env, "usr_1", "task_1");

    expect(dbState.updates).toHaveLength(1);
    expect(dbState.updates[0]?.values).toMatchObject({
      status: "open",
      completedAt: null
    });
  });

  it("soft deletes a task", async () => {
    const { softDeleteTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        {
          id: "task_1",
          userId: "usr_1",
          listId: "list_1",
          sectionId: null,
          title: "Draft",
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
      ]
    ]);

    await softDeleteTask(env, "usr_1", "task_1");

    expect(dbState.updates).toHaveLength(1);
    expect(dbState.updates[0]?.values).toEqual(
      expect.objectContaining({
        deletedAt: expect.any(String),
        updatedAt: expect.any(String)
      })
    );
  });
});

describe("task routes", () => {
  it("returns 400 when reorder task ids contain duplicates", async () => {
    const response = await apiRequest("/api/tasks/reorder", {
      method: "POST",
      body: JSON.stringify({
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1", "task_1"]
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "Duplicate task ids are not allowed" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
    expect(dbState.updates).toHaveLength(0);
  });

  it("returns 400 when reorder task ids cross sections", async () => {
    dbState.setQueryResults([
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_1", sectionId: "sec_2" }
      ]
    ]);

    const response = await apiRequest("/api/tasks/reorder", {
      method: "POST",
      body: JSON.stringify({
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1", "task_2"]
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "Tasks must belong to the same list and section" });
    expect(response.status).toBe(400);
    expect(dbState.updates).toHaveLength(0);
  });
});
