import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ReactElement } from "react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import type { TaskListItem } from "../src/components/tasks/task-list";
import { InboxPage } from "../src/pages/inbox-page";
import { ListPage } from "../src/pages/list-page";
import { TodayPage } from "../src/pages/today-page";
import { UpcomingPage } from "../src/pages/upcoming-page";

describe("task pages", () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    vi.setSystemTime(new Date("2026-06-23T12:00:00"));
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it("renders inbox tasks from the API instead of hard-coded samples", async () => {
    const fetchMock = vi.spyOn(window, "fetch").mockResolvedValue(
      jsonResponse({
        tasks: [task({ id: "task-api-inbox", title: "接口返回的收集箱任务" })]
      })
    );

    renderWithQueryClient(<InboxPage />);

    expect(await screen.findByText("接口返回的收集箱任务")).toBeInTheDocument();
    expect(screen.queryByText("整理本周会议待办")).not.toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith("/api/tasks?view=inbox", expect.objectContaining({ credentials: "include" }));
  });

  it("posts a today quick-add task with today's due date and refetches the task query", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const today = "2026-06-23";
    let readCount = 0;
    const fetchMock = vi.spyOn(window, "fetch").mockImplementation(async (input, init) => {
      const url = String(input);

      if (url === `/api/tasks?view=today&date=${today}`) {
        readCount += 1;
        return jsonResponse({
          tasks: readCount === 1 ? [] : [task({ id: "task-created", title: "接口新增任务", dueDate: today })]
        });
      }

      if (url === "/api/tasks" && init?.method === "POST") {
        return jsonResponse({ id: "task-created" }, 201);
      }

      throw new Error(`Unexpected fetch: ${url}`);
    });

    renderWithQueryClient(<TodayPage />);

    expect(await screen.findByText("暂无任务")).toBeInTheDocument();

    await user.type(screen.getByLabelText("添加任务"), "接口新增任务");
    await user.click(screen.getByRole("button", { name: "新增任务" }));

    await waitFor(() => {
      expect(getPostedBody(fetchMock)).toEqual({
        title: "接口新增任务",
        priority: "none",
        dueDate: today
      });
    });
    expect(await screen.findByText("接口新增任务")).toBeInTheDocument();
    expect(readCount).toBeGreaterThanOrEqual(2);
  });

  it("renders upcoming tasks from the API using today's date as the base", async () => {
    const today = "2026-06-23";
    const fetchMock = vi.spyOn(window, "fetch").mockResolvedValue(
      jsonResponse({
        tasks: [task({ id: "task-upcoming", title: "接口返回的最近任务", dueDate: today })]
      })
    );

    renderWithQueryClient(<UpcomingPage />);

    expect(await screen.findByText("接口返回的最近任务")).toBeInTheDocument();
    expect(screen.queryByText("准备周会材料")).not.toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/tasks?view=upcoming&date=${today}`,
      expect.objectContaining({ credentials: "include" })
    );
  });

  it("locks quick-add while a task is being created", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    let postCount = 0;
    const createTaskRequest = deferred<Response>();
    vi.spyOn(window, "fetch").mockImplementation(async (input, init) => {
      const url = String(input);

      if (url === "/api/tasks?view=inbox") {
        return jsonResponse({ tasks: [] });
      }

      if (url === "/api/tasks" && init?.method === "POST") {
        postCount += 1;
        return createTaskRequest.promise;
      }

      throw new Error(`Unexpected fetch: ${url}`);
    });

    renderWithQueryClient(<InboxPage />);

    expect(await screen.findByText("暂无任务")).toBeInTheDocument();

    const input = screen.getByLabelText("添加任务");
    const submitButton = screen.getByRole("button", { name: "新增任务" });

    expect(submitButton).toBeDisabled();

    await user.type(input, "请求中的任务");
    expect(submitButton).toBeEnabled();

    await user.click(submitButton);

    await waitFor(() => {
      expect(postCount).toBe(1);
    });
    expect(input).toBeDisabled();
    expect(submitButton).toBeDisabled();

    await user.click(input);
    await user.keyboard("{Enter}");
    expect(postCount).toBe(1);

    createTaskRequest.resolve(jsonResponse({ id: "task-created" }, 201));
  });

  it("shows the quick-add API error and keeps the typed title", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const fetchMock = vi.spyOn(window, "fetch").mockImplementation(async (input, init) => {
      const url = String(input);

      if (url === "/api/tasks?view=inbox") {
        return jsonResponse({ tasks: [] });
      }

      if (url === "/api/tasks" && init?.method === "POST") {
        return jsonResponse({ error: "Unable to create task" }, 500);
      }

      throw new Error(`Unexpected fetch: ${url}`);
    });

    renderWithQueryClient(<InboxPage />);

    expect(await screen.findByText("暂无任务")).toBeInTheDocument();

    await user.type(screen.getByLabelText("添加任务"), "保留的任务标题");
    await user.click(screen.getByRole("button", { name: "新增任务" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Unable to create task");
    expect(screen.getByLabelText("添加任务")).toHaveValue("保留的任务标题");
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("posts list quick-add tasks with the current dynamic list id", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const fetchMock = vi.spyOn(window, "fetch").mockImplementation(async (input, init) => {
      const url = String(input);

      if (url === "/api/tasks?listId=team-alpha") {
        return jsonResponse({ tasks: [] });
      }

      if (url === "/api/tasks" && init?.method === "POST") {
        return jsonResponse({ id: "task-list-created" }, 201);
      }

      throw new Error(`Unexpected fetch: ${url}`);
    });

    renderWithQueryClient(
      <Routes>
        <Route path="/app/lists/:listId" element={<ListPage />} />
      </Routes>,
      "/app/lists/team-alpha"
    );

    expect(await screen.findByText("这个清单暂无任务")).toBeInTheDocument();

    await user.type(screen.getByLabelText("添加任务"), "个人清单任务");
    await user.click(screen.getByRole("button", { name: "新增任务" }));

    await waitFor(() => {
      expect(getPostedBody(fetchMock)).toEqual({
        title: "个人清单任务",
        priority: "none",
        listId: "team-alpha"
      });
    });
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/tasks?listId=team-alpha",
      expect.objectContaining({ credentials: "include" })
    );
  });
});

function renderWithQueryClient(element: ReactElement, route = "/app/inbox") {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        gcTime: 0
      },
      mutations: {
        retry: false
      }
    }
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[route]}>{element}</MemoryRouter>
    </QueryClientProvider>
  );
}

function task(overrides: Partial<TaskListItem> = {}): TaskListItem {
  return {
    id: "task-1",
    title: "接口任务",
    status: "open",
    priority: "medium",
    dueDate: null,
    ...overrides
  };
}

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" }
  });
}

function getPostedBody(fetchMock: { mock: { calls: Array<Parameters<typeof fetch>> } }) {
  const postCall = fetchMock.mock.calls.find((call) => String(call[0]) === "/api/tasks" && call[1]?.method === "POST");
  expect(postCall).toBeDefined();

  return JSON.parse(String(postCall?.[1]?.body));
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((promiseResolve, promiseReject) => {
    resolve = promiseResolve;
    reject = promiseReject;
  });

  return { promise, resolve, reject };
}
