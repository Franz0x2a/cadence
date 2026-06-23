import { cn } from "../../lib/cn";
import type { TaskListItem } from "./task-list";

const priorityLabel: Record<TaskListItem["priority"], string> = {
  none: "无优先级",
  low: "低",
  medium: "中",
  high: "高"
};

const priorityClassName: Record<TaskListItem["priority"], string> = {
  none: "border-neutral-200 text-neutral-500",
  low: "border-sky-200 text-sky-700",
  medium: "border-amber-200 text-amber-700",
  high: "border-red-200 text-red-700"
};

export interface TaskRowProps {
  task: TaskListItem;
  onSelect: (taskId: string) => void;
}

export function TaskRow({ task, onSelect }: TaskRowProps) {
  const isCompleted = task.status === "completed";

  return (
    <li>
      <button
        type="button"
        onClick={() => onSelect(task.id)}
        aria-label={isCompleted ? `已完成：${task.title}` : task.title}
        className="grid min-h-14 w-full grid-cols-[1.25rem_1fr_auto] items-center gap-3 border-b border-neutral-200 px-3 py-2 text-left transition hover:bg-neutral-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-neutral-900"
      >
        <span
          aria-hidden="true"
          className={cn(
            "flex h-4 w-4 items-center justify-center rounded-full border text-[10px] font-semibold",
            isCompleted ? "border-neutral-500 bg-neutral-100 text-neutral-700" : "border-neutral-400 bg-white text-transparent"
          )}
        >
          {isCompleted ? "✓" : ""}
        </span>

        <span className="min-w-0">
          <span
            className={cn(
              "block truncate text-sm font-medium leading-5 text-neutral-950",
              isCompleted && "text-neutral-500 line-through decoration-neutral-500"
            )}
          >
            {task.title}
          </span>
          <span className="mt-1 flex min-h-5 items-center gap-2 text-xs text-neutral-500">
            <span className={cn("rounded border px-1.5 py-0.5 leading-4", priorityClassName[task.priority])}>
              {priorityLabel[task.priority]}
            </span>
            {isCompleted ? <span className="leading-4 text-neutral-600">已完成</span> : null}
          </span>
        </span>

        <span className="min-w-[4.5rem] text-right text-xs leading-5 text-neutral-500">
          {task.dueDate ? formatDueDate(task.dueDate) : ""}
        </span>
      </button>
    </li>
  );
}

function formatDueDate(dueDate: string) {
  const date = new Date(`${dueDate}T00:00:00`);

  if (Number.isNaN(date.getTime())) {
    return dueDate;
  }

  return new Intl.DateTimeFormat("zh-CN", {
    month: "2-digit",
    day: "2-digit"
  }).format(date);
}
