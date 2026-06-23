import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  where?: unknown;
  limit?: number;
  orderBy?: unknown[];
};

function createTaskRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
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
    repeatRuleId: null,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    deletedAt: null,
    ...overrides
  };
}

function createRepeatRuleRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: "rr_1",
    userId: "usr_1",
    mode: "by_schedule",
    frequency: "daily",
    interval: 7,
    daysOfWeekJson: null,
    dayOfMonth: null,
    isMonthEnd: false,
    createdAt: "2026-06-01T00:00:00.000Z",
    updatedAt: "2026-06-01T00:00:00.000Z",
    ...overrides
  };
}

function conditionHasColumnValue(condition: unknown, columnName: string, value: unknown): boolean {
  const seen = new WeakSet<object>();
  let foundColumn = false;
  let foundValue = false;

  function visit(node: unknown): void {
    if (node === null || typeof node !== "object" || seen.has(node)) {
      return;
    }
    seen.add(node);

    const record = node as Record<string, unknown>;
    if (record.name === columnName) {
      foundColumn = true;
    }
    if (record.value === value) {
      foundValue = true;
    }

    for (const child of Object.values(record)) {
      visit(child);
    }
  }

  visit(condition);
  return foundColumn && foundValue;
}

function conditionHasColumn(condition: unknown, column: unknown): boolean {
  const seen = new WeakSet<object>();

  function visit(node: unknown): boolean {
    if (node === column) {
      return true;
    }
    if (node === null || typeof node !== "object" || seen.has(node)) {
      return false;
    }
    if (isDrizzleColumn(node)) {
      return false;
    }
    seen.add(node);

    return Object.values(node as Record<string, unknown>).some(visit);
  }

  return visit(condition);
}

function isDrizzleColumn(node: object): boolean {
  const record = node as Record<string, unknown>;
  return typeof record.name === "string" && typeof record.columnType === "string" && typeof record.dataType === "string";
}

function conditionHasValue(condition: unknown, value: unknown): boolean {
  const seen = new WeakSet<object>();

  function visit(node: unknown): boolean {
    if (node === null || typeof node !== "object" || seen.has(node)) {
      return false;
    }
    seen.add(node);

    const record = node as Record<string, unknown>;
    if (record.value === value) {
      return true;
    }

    return Object.values(record).some(visit);
  }

  return visit(condition);
}

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  updateResults: [] as unknown[][],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  updates: [] as Array<{ table: unknown; values?: unknown; where?: unknown }>,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  setUpdateResults(results: unknown[][]) {
    this.updateResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.updateResults = [];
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
          return {
            returning() {
              return Promise.resolve(dbState.updateResults.shift() ?? [{ id: "task_1" }]);
            },
            then(resolve: (value: void) => unknown, reject?: (reason: unknown) => unknown) {
              return Promise.resolve().then(resolve, reject);
            }
          };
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

  it("rejects partial reorder payloads for a section", async () => {
    const { reorderTasks } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [{ id: "task_1", listId: "list_1", sectionId: "sec_1" }],
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_1", sectionId: "sec_1" }
      ]
    ]);

    await expect(
      reorderTasks({ DB: {} as D1Database } as never, "usr_1", {
        listId: "list_1",
        sectionId: "sec_1",
        orderedTaskIds: ["task_1"]
      })
    ).rejects.toMatchObject({
      message: "Reorder must include every task in the section",
      status: 400
    });

    expect(dbState.updates).toHaveLength(0);
  });
});

describe("task service CRUD", () => {
  it("lists all current-user non-deleted tasks by default without inbox or date filters", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([
      [
        createTaskRow({ id: "task_inbox", listId: null, sectionId: null, title: "Inbox task" }),
        createTaskRow({ id: "task_list", listId: "list_1", sectionId: "sec_1", title: "List task" })
      ]
    ]);

    const result = await listTasks(env, "usr_1");

    expect(result.map((task) => task.id)).toEqual(["task_inbox", "task_list"]);
    expect(dbState.queryCalls).toHaveLength(1);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.userId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.deletedAt)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.listId)).toBe(false);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(false);
  });

  it("lists inbox tasks scoped to the current user and excluding deleted tasks", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([
      [
        createTaskRow({ id: "task_1", listId: null, sectionId: null, sortOrder: 1000, title: "Inbox open" }),
        createTaskRow({
          id: "task_2",
          listId: null,
          sectionId: null,
          status: "completed",
          completedAt: "2026-06-20T10:00:00.000Z",
          sortOrder: 2000,
          title: "Inbox done"
        })
      ]
    ]);

    const result = await listTasks(env, "usr_1", { view: "inbox" });

    expect(result).toEqual([
      expect.objectContaining({
        id: "task_1",
        title: "Inbox open",
        status: "open",
        priority: "low",
        dueDate: "2026-06-20",
        listId: null,
        sectionId: null,
        notes: "Kitchen first",
        reminderAt: null,
        completedAt: null,
        sortOrder: 1000
      }),
      expect.objectContaining({
        id: "task_2",
        title: "Inbox done",
        status: "completed",
        listId: null,
        sortOrder: 2000
      })
    ]);
    expect(dbState.queryCalls).toHaveLength(1);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.userId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.deletedAt)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.listId)).toBe(true);
    expect(dbState.queryCalls[0]?.orderBy?.length).toBeGreaterThan(0);
  });

  it("lists tasks for a date-only calendar query", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_calendar", dueDate: "2026-06-23" })]]);

    const result = await listTasks(env, "usr_1", { date: "2026-06-23" });

    expect(result.map((task) => task.id)).toEqual(["task_calendar"]);
    expect(dbState.queryCalls).toHaveLength(1);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.listId)).toBe(false);
  });

  it("lists today and upcoming tasks using a deterministic date query", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([
      [createTaskRow({ id: "task_today", dueDate: "2026-06-23" })],
      [createTaskRow({ id: "task_next", dueDate: "2026-06-29" })]
    ]);

    const todayTasks = await listTasks(env, "usr_1", { view: "today", date: "2026-06-23" });
    const upcomingTasks = await listTasks(env, "usr_1", { view: "upcoming", date: "2026-06-23" });

    expect(todayTasks.map((task) => task.id)).toEqual(["task_today"]);
    expect(upcomingTasks.map((task) => task.id)).toEqual(["task_next"]);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "2026-06-29")).toBe(true);
  });

  it("uses a seven-day upcoming window ending at base date plus six days", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_next", dueDate: "2026-06-29" })]]);

    const result = await listTasks(env, "usr_1", { view: "upcoming", date: "2026-06-23" });

    expect(result.map((task) => task.id)).toEqual(["task_next"]);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-29")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-30")).toBe(false);
  });

  it("lists tasks for a user-owned active list", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { lists, tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[{ id: "list_1" }], [createTaskRow({ id: "task_1", listId: "list_1" })]]);

    const result = await listTasks(env, "usr_1", { listId: "list_1" });

    expect(result.map((task) => task.id)).toEqual(["task_1"]);
    expect(dbState.queryCalls).toHaveLength(2);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, lists.id)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, lists.userId)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, lists.archivedAt)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.listId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "list_1")).toBe(true);
  });

  it("combines list and date filters for a user-owned active list", async () => {
    const { listTasks } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[{ id: "list_1" }], [createTaskRow({ id: "task_1", listId: "list_1", dueDate: "2026-06-23" })]]);

    const result = await listTasks(env, "usr_1", { listId: "list_1", date: "2026-06-23" });

    expect(result.map((task) => task.id)).toEqual(["task_1"]);
    expect(dbState.queryCalls).toHaveLength(2);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.listId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "list_1")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "2026-06-23")).toBe(true);
  });

  it("rejects task list reads for lists outside the current user", async () => {
    const { listTasks } = await import("../src/services/task-service");
    dbState.setQueryResults([[]]);

    await expect(listTasks(env, "usr_1", { listId: "list_missing" })).rejects.toMatchObject({
      message: "List not found",
      status: 404
    });

    expect(dbState.queryCalls).toHaveLength(1);
  });

  it("returns one current-user non-deleted task by id", async () => {
    const { getTask } = await import("../src/services/task-service");
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_1", title: "Read detail" })]]);

    const task = await getTask(env, "usr_1", "task_1");

    expect(task).toEqual(
      expect.objectContaining({
        id: "task_1",
        title: "Read detail",
        status: "open",
        priority: "low",
        dueDate: "2026-06-20",
        listId: "list_1",
        sectionId: "sec_1",
        notes: "Kitchen first",
        reminderAt: null,
        completedAt: null,
        sortOrder: 1000
      })
    );
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.id)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.userId)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.deletedAt)).toBe(true);
    expect(dbState.queryCalls[0]?.limit).toBe(1);
  });

  it("returns null when task detail is missing or not visible to the current user", async () => {
    const { getTask } = await import("../src/services/task-service");
    dbState.setQueryResults([[]]);

    await expect(getTask(env, "usr_1", "task_missing")).resolves.toBeNull();
  });

  it("creates an open task scoped to the current user", async () => {
    const { createTask } = await import("../src/services/task-service");
    dbState.setQueryResults([[{ id: "list_1" }]]);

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

  it("rejects unknown lists when creating a task", async () => {
    const { createTask } = await import("../src/services/task-service");
    dbState.setQueryResults([[]]);

    await expect(
      createTask(env, "usr_1", {
        listId: "list_missing",
        sectionId: null,
        title: "Write plan",
        priority: "medium",
        dueDate: null,
        reminderAt: null
      })
    ).rejects.toMatchObject({
      message: "List not found",
      status: 404
    });

    expect(dbState.inserts).toHaveLength(0);
  });

  it("rejects sections outside the selected list when creating a task", async () => {
    const { createTask } = await import("../src/services/task-service");
    dbState.setQueryResults([[{ id: "list_1" }], [{ id: "sec_2", listId: "list_2" }]]);

    await expect(
      createTask(env, "usr_1", {
        listId: "list_1",
        sectionId: "sec_2",
        title: "Write plan",
        priority: "medium",
        dueDate: null,
        reminderAt: null
      })
    ).rejects.toMatchObject({
      message: "Section must belong to the selected list",
      status: 400
    });

    expect(dbState.inserts).toHaveLength(0);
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
      [createTaskRow({ repeatRuleId: "rr_1" })],
      [createRepeatRuleRow()]
    ]);

    const result = await completeTask(env, "usr_1", "task_1");

    expect(result.id).toBe("task_1");
    expect(result.nextTaskId).toMatch(/^task_/);
    expect(dbState.updates[0]?.values).toMatchObject({
      status: "completed"
    });
    expect(conditionHasColumnValue(dbState.updates[0]?.where, "status", "open")).toBe(true);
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

  it("rejects a raced repeating task completion when the open-to-completed update misses", async () => {
    const { completeTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [createTaskRow({ repeatRuleId: "rr_1" })],
      [createRepeatRuleRow()]
    ]);
    dbState.setUpdateResults([[]]);

    await expect(completeTask(env, "usr_1", "task_1")).rejects.toMatchObject({
      message: "Task is already completed",
      status: 400
    });

    expect(dbState.updates).toHaveLength(1);
    expect(conditionHasColumnValue(dbState.updates[0]?.where, "status", "open")).toBe(true);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("rejects completing an already completed repeating task without inserting the next task", async () => {
    const { completeTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        createTaskRow({
          status: "completed",
          completedAt: "2026-06-23T10:00:00.000Z",
          repeatRuleId: "rr_1"
        })
      ]
    ]);

    await expect(completeTask(env, "usr_1", "task_1")).rejects.toMatchObject({
      message: "Task is already completed",
      status: 400
    });

    expect(dbState.updates).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it.each(['["bad"]', "{}"])(
    "rejects invalid repeat rule daysOfWeekJson %s before updating the completed task",
    async (daysOfWeekJson) => {
      const { completeTask } = await import("../src/services/task-service");
      dbState.setQueryResults([
        [createTaskRow({ repeatRuleId: "rr_1" })],
        [createRepeatRuleRow({ frequency: "weekly", daysOfWeekJson })]
      ]);

      await expect(completeTask(env, "usr_1", "task_1")).rejects.toMatchObject({
        message: "Invalid repeat rule",
        status: 400
      });

      expect(dbState.updates).toHaveLength(0);
      expect(dbState.inserts).toHaveLength(0);
    }
  );

  it("rejects invalid repeat rules before updating the completed task", async () => {
    const { completeTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [createTaskRow({ repeatRuleId: "rr_1" })],
      [createRepeatRuleRow({ frequency: "weekly", daysOfWeekJson: "not json" })]
    ]);

    await expect(completeTask(env, "usr_1", "task_1")).rejects.toMatchObject({
      message: "Invalid repeat rule",
      status: 400
    });

    expect(dbState.updates).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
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

  it("rejects reopening completed repeating tasks", async () => {
    const { reopenTask } = await import("../src/services/task-service");
    dbState.setQueryResults([
      [
        createTaskRow({
          status: "completed",
          completedAt: "2026-06-23T10:00:00.000Z",
          repeatRuleId: "rr_1"
        })
      ]
    ]);

    await expect(reopenTask(env, "usr_1", "task_1")).rejects.toMatchObject({
      message: "Repeating tasks cannot be reopened after completion",
      status: 400
    });

    expect(dbState.updates).toHaveLength(0);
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
  it("returns all visible tasks from the bare list read route", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([
      [
        createTaskRow({ id: "task_inbox", listId: null, sectionId: null, title: "Inbox task" }),
        createTaskRow({ id: "task_list", listId: "list_1", sectionId: "sec_1", title: "List task" })
      ]
    ]);

    const response = await apiRequest("/api/tasks");

    await expect(response.json()).resolves.toEqual({
      tasks: [
        expect.objectContaining({ id: "task_inbox", listId: null }),
        expect.objectContaining({ id: "task_list", listId: "list_1" })
      ]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.listId)).toBe(false);
  });

  it("returns tasks from the list read route", async () => {
    dbState.setQueryResults([[createTaskRow({ id: "task_1", listId: null, sectionId: null, title: "Inbox open" })]]);

    const response = await apiRequest("/api/tasks?view=inbox");

    await expect(response.json()).resolves.toEqual({
      tasks: [
        expect.objectContaining({
          id: "task_1",
          title: "Inbox open",
          status: "open",
          priority: "low",
          dueDate: "2026-06-20",
          listId: null,
          sectionId: null,
          notes: "Kitchen first",
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000
        })
      ]
    });
    expect(response.status).toBe(200);
  });

  it("returns tasks from the date-only calendar read route", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_calendar", dueDate: "2026-06-23" })]]);

    const response = await apiRequest("/api/tasks?date=2026-06-23");

    await expect(response.json()).resolves.toEqual({
      tasks: [expect.objectContaining({ id: "task_calendar", dueDate: "2026-06-23" })]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.listId)).toBe(false);
  });

  it("returns today tasks using the date query as the base date", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_today", dueDate: "2026-06-23" })]]);

    const response = await apiRequest("/api/tasks?view=today&date=2026-06-23");

    await expect(response.json()).resolves.toEqual({
      tasks: [expect.objectContaining({ id: "task_today", dueDate: "2026-06-23" })]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
  });

  it("returns upcoming tasks through the base date plus six days", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[createTaskRow({ id: "task_upcoming", dueDate: "2026-06-29" })]]);

    const response = await apiRequest("/api/tasks?view=upcoming&date=2026-06-23");

    await expect(response.json()).resolves.toEqual({
      tasks: [expect.objectContaining({ id: "task_upcoming", dueDate: "2026-06-29" })]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-29")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-30")).toBe(false);
  });

  it("returns tasks from a user-owned active list", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[{ id: "list_1" }], [createTaskRow({ id: "task_1", listId: "list_1" })]]);

    const response = await apiRequest("/api/tasks?listId=list_1");

    await expect(response.json()).resolves.toEqual({
      tasks: [expect.objectContaining({ id: "task_1", listId: "list_1" })]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.listId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "list_1")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.dueDate)).toBe(false);
  });

  it("returns tasks for a list and date combination", async () => {
    const { tasks } = await import("../src/db/schema");
    dbState.setQueryResults([[{ id: "list_1" }], [createTaskRow({ id: "task_1", listId: "list_1", dueDate: "2026-06-23" })]]);

    const response = await apiRequest("/api/tasks?listId=list_1&date=2026-06-23");

    await expect(response.json()).resolves.toEqual({
      tasks: [expect.objectContaining({ id: "task_1", listId: "list_1", dueDate: "2026-06-23" })]
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.listId)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, tasks.dueDate)).toBe(true);
  });

  it("returns 400 when inbox view is combined with a list id", async () => {
    const response = await apiRequest("/api/tasks?view=inbox&listId=list_1");

    await expect(response.json()).resolves.toEqual({ error: "Invalid task query" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it.each(["later", "done"])("returns 400 for invalid task view %s", async (view) => {
    const response = await apiRequest(`/api/tasks?view=${view}`);

    await expect(response.json()).resolves.toEqual({ error: "Invalid task query" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it.each(["tagId=tag_1", "view=upcoming&foo=bar"])("returns 400 for unknown task query parameter %s", async (query) => {
    const response = await apiRequest(`/api/tasks?${query}`);

    await expect(response.json()).resolves.toEqual({ error: "Invalid task query" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it.each(["2026-6-23", "2026-02-31", "not-a-date"])("returns 400 for invalid task date %s", async (date) => {
    const response = await apiRequest(`/api/tasks?view=today&date=${date}`);

    await expect(response.json()).resolves.toEqual({ error: "Invalid task query" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it("keeps the task reorder route ahead of task detail routes", async () => {
    dbState.setQueryResults([
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_1", sectionId: "sec_1" }
      ],
      [
        { id: "task_1", listId: "list_1", sectionId: "sec_1" },
        { id: "task_2", listId: "list_1", sectionId: "sec_1" }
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

    await expect(response.json()).resolves.toEqual({ ok: true });
    expect(response.status).toBe(200);
    expect(dbState.updates).toHaveLength(2);
    expect(dbState.queryCalls).toHaveLength(2);
  });

  it("returns 404 for list reads when the list is not active for the current user", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/tasks?listId=list_missing");

    await expect(response.json()).resolves.toEqual({ error: "List not found" });
    expect(response.status).toBe(404);
  });

  it("returns one task from the detail read route", async () => {
    dbState.setQueryResults([[createTaskRow({ id: "task_1", title: "Read detail" })]]);

    const response = await apiRequest("/api/tasks/task_1");

    await expect(response.json()).resolves.toEqual({
      task: expect.objectContaining({
        id: "task_1",
        title: "Read detail",
        status: "open",
        priority: "low",
        dueDate: "2026-06-20",
        listId: "list_1",
        sectionId: "sec_1",
        notes: "Kitchen first",
        reminderAt: null,
        completedAt: null,
        sortOrder: 1000
      })
    });
    expect(response.status).toBe(200);
  });

  it("returns 404 for task detail reads outside the current user scope", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/tasks/task_missing");

    await expect(response.json()).resolves.toEqual({ error: "Task not found" });
    expect(response.status).toBe(404);
  });

  it("returns 404 from task creation when list does not belong to the user", async () => {
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/tasks", {
      method: "POST",
      body: JSON.stringify({
        listId: "list_missing",
        title: "Write plan",
        priority: "medium"
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "List not found" });
    expect(response.status).toBe(404);
    expect(dbState.inserts).toHaveLength(0);
  });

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
