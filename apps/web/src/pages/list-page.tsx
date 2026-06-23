import { useParams } from "react-router-dom";
import { QuickAdd } from "../components/tasks/quick-add";
import { TaskList, type TaskListItem } from "../components/tasks/task-list";

const listTasks: TaskListItem[] = [
  {
    id: "personal-1",
    title: "处理个人事务清单",
    status: "open",
    priority: "low",
    dueDate: null
  }
];

export function ListPage() {
  const { listId } = useParams();
  const title = listId === "personal" ? "个人" : listId ?? "清单";

  return (
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">{title}</h2>
      </header>

      <QuickAdd />
      <TaskList tasks={listTasks} onSelect={() => undefined} emptyLabel="这个清单暂无任务" />
    </section>
  );
}
