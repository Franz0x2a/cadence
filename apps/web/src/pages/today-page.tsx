import { DailyCadencePanel } from "../components/cadence/daily-cadence-panel";
import { QuickAdd } from "../components/tasks/quick-add";
import { TaskList, type TaskListItem } from "../components/tasks/task-list";

const todayTasks: TaskListItem[] = [
  {
    id: "today-1",
    title: "确认接口联调结果",
    status: "open",
    priority: "high",
    dueDate: "2026-06-23"
  },
  {
    id: "today-2",
    title: "更新今日任务进度",
    status: "open",
    priority: "low",
    dueDate: "2026-06-23"
  }
];

export function TodayPage() {
  return (
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">今天</h2>
      </header>

      <DailyCadencePanel />
      <QuickAdd />
      <TaskList tasks={todayTasks} onSelect={() => undefined} />
    </section>
  );
}
