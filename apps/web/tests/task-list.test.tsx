import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
import { Sidebar } from "../src/components/layout/sidebar";
import { TaskList, type TaskListItem } from "../src/components/tasks/task-list";

const tasks: TaskListItem[] = [
  {
    id: "task-1",
    title: "整理收集箱",
    status: "open",
    priority: "medium",
    dueDate: "2026-06-23"
  },
  {
    id: "task-2",
    title: "归档已完成事项",
    status: "completed",
    priority: "none",
    dueDate: null
  }
];

describe("TaskList", () => {
  afterEach(() => {
    cleanup();
  });

  it("renders task titles", () => {
    render(<TaskList tasks={tasks} onSelect={() => undefined} />);

    expect(screen.getByRole("list", { name: "日计划任务列表" })).toBeInTheDocument();
    expect(screen.getByText("整理收集箱")).toBeInTheDocument();
    expect(screen.getByText("归档已完成事项")).toBeInTheDocument();
  });

  it("calls onSelect with the selected task id", async () => {
    const onSelect = vi.fn();

    render(<TaskList tasks={tasks} onSelect={onSelect} />);

    await userEvent.click(screen.getByRole("button", { name: "整理收集箱，日期 06/23" }));

    expect(onSelect).toHaveBeenCalledWith("task-1");
  });

  it("marks completed tasks with a visible completed affordance", () => {
    render(<TaskList tasks={tasks} onSelect={() => undefined} />);

    expect(screen.getByLabelText("已完成：归档已完成事项")).toBeInTheDocument();
    expect(screen.getByText("已完成")).toBeInTheDocument();
  });

  it("renders the default empty state when there are no tasks", () => {
    render(<TaskList tasks={[]} onSelect={() => undefined} />);

    expect(screen.getByText("暂无任务")).toBeInTheDocument();
  });
});

describe("Sidebar", () => {
  afterEach(() => {
    cleanup();
  });

  it("renders workspace navigation items once their routes are available", () => {
    render(
      <MemoryRouter>
        <Sidebar />
      </MemoryRouter>
    );

    expect(screen.getByRole("link", { name: "月历" })).toHaveAttribute("href", "/app/calendar");
    expect(screen.getByRole("link", { name: "设置" })).toHaveAttribute("href", "/app/settings");
  });
});
