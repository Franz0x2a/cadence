import { createTaskSchema, isValidDateOnly } from "@cadence/shared";
import type { Context } from "hono";
import { Hono } from "hono";
import { z } from "zod";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import {
  completeTask,
  createTask,
  getTask,
  listTasks,
  reopenTask,
  reorderTasks,
  softDeleteTask,
  TaskServiceError
} from "../services/task-service";

const listTasksQuerySchema = z
  .object({
    view: z.enum(["inbox", "today", "upcoming"]).optional(),
    listId: z.string().min(1).optional(),
    date: z.string().refine(isValidDateOnly).optional()
  })
  .strict()
  .refine((query) => query.view !== "inbox" || query.listId === undefined, {
    message: "Inbox view cannot be combined with listId"
  });

const reorderSchema = z.object({
  listId: z.string().min(1).nullable(),
  sectionId: z.string().min(1).nullable(),
  orderedTaskIds: z.array(z.string().min(1)).min(1)
});

export function taskRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const parsed = listTasksQuerySchema.safeParse(context.req.query());
    if (!parsed.success) {
      return context.json({ error: "Invalid task query" }, 400);
    }

    try {
      const tasks = await listTasks(context.env, context.get("userId"), parsed.data);
      return context.json({ tasks });
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  app.post("/", async (context) => {
    const parsed = createTaskSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid task payload" }, 400);
    }

    try {
      const result = await createTask(context.env, context.get("userId"), parsed.data);
      return context.json(result, 201);
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  app.post("/reorder", async (context) => {
    const parsed = reorderSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid reorder payload" }, 400);
    }

    try {
      await reorderTasks(context.env, context.get("userId"), parsed.data);
      return context.json({ ok: true });
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  app.get("/:id", async (context) => {
    const task = await getTask(context.env, context.get("userId"), context.req.param("id"));
    if (!task) {
      return context.json({ error: "Task not found" }, 404);
    }

    return context.json({ task });
  });

  app.post("/:id/complete", async (context) => {
    try {
      const result = await completeTask(context.env, context.get("userId"), context.req.param("id"));
      return context.json(result);
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  app.post("/:id/reopen", async (context) => {
    try {
      await reopenTask(context.env, context.get("userId"), context.req.param("id"));
      return context.json({ ok: true });
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  app.delete("/:id", async (context) => {
    try {
      await softDeleteTask(context.env, context.get("userId"), context.req.param("id"));
      return context.json({ ok: true });
    } catch (error) {
      return handleTaskServiceError(context, error);
    }
  });

  return app;
}

function handleTaskServiceError(context: Context<AppBindings>, error: unknown) {
  if (error instanceof TaskServiceError) {
    return context.json({ error: error.message }, error.status);
  }

  throw error;
}
