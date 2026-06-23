import { QuickAdd } from "../components/tasks/quick-add";
import { TaskList, type TaskListItem } from "../components/tasks/task-list";

const upcomingTasks: TaskListItem[] = [
  {
    id: "upcoming-1",
    title: "准备周会材料",
    status: "open",
    priority: "medium",
    dueDate: "2026-06-25"
  },
  {
    id: "upcoming-2",
    title: "检查下周发布清单",
    status: "open",
    priority: "high",
    dueDate: "2026-06-29"
  }
];

export function UpcomingPage() {
  return (
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">最近 7 天</h2>
      </header>

      <QuickAdd />
      <TaskList tasks={upcomingTasks} onSelect={() => undefined} />
    </section>
  );
}
