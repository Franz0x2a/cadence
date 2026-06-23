import { apiFetch } from "./api";
import type { TaskListItem } from "../components/tasks/task-list";

export type TaskQuery =
  | { view: "inbox" }
  | { view: "today"; date: string }
  | { view: "upcoming"; date: string }
  | { listId: string };

export type CreateTaskPayload = {
  title: string;
  priority: TaskListItem["priority"];
  listId?: string;
  dueDate?: string;
};

export function taskQueryKey(query: TaskQuery) {
  return ["tasks", query] as const;
}

export async function fetchTasks(query: TaskQuery): Promise<TaskListItem[]> {
  const response = await apiFetch<{ tasks: TaskListItem[] }>(`/api/tasks?${buildTaskSearchParams(query)}`);

  return response.tasks;
}

export async function createTask(payload: CreateTaskPayload): Promise<{ id: string }> {
  return apiFetch<{ id: string }>("/api/tasks", {
    method: "POST",
    body: payload
  });
}

export function getLocalDateOnly(date = new Date()) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");

  return `${year}-${month}-${day}`;
}

function buildTaskSearchParams(query: TaskQuery) {
  const params = new URLSearchParams();

  if ("view" in query) {
    params.set("view", query.view);
  }

  if ("date" in query) {
    params.set("date", query.date);
  }

  if ("listId" in query) {
    params.set("listId", query.listId);
  }

  return params.toString();
}
