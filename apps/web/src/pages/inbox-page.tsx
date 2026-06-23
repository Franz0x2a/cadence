import { QuickAdd } from "../components/tasks/quick-add";
import { TaskList, type TaskListItem } from "../components/tasks/task-list";

const inboxTasks: TaskListItem[] = [
  {
    id: "inbox-1",
    title: "整理本周会议待办",
    status: "open",
    priority: "medium",
    dueDate: "2026-06-23"
  },
  {
    id: "inbox-2",
    title: "补充项目验收清单",
    status: "open",
    priority: "high",
    dueDate: "2026-06-24"
  },
  {
    id: "inbox-3",
    title: "归档旧任务记录",
    status: "completed",
    priority: "none",
    dueDate: null
  }
];

export function InboxPage() {
  return <TaskPage title="收集箱" tasks={inboxTasks} />;
}

interface TaskPageProps {
  title: string;
  tasks: TaskListItem[];
}

function TaskPage({ title, tasks }: TaskPageProps) {
  return (
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">{title}</h2>
      </header>

      <QuickAdd />
      <TaskList tasks={tasks} onSelect={() => undefined} />
    </section>
  );
}
