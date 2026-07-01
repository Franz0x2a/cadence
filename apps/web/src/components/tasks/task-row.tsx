import { cn } from "../../lib/cn";
import type { TaskListItem } from "./task-list";

const priorityLabel: Record<TaskListItem["priority"], string> = {
  none: "无优先级",
  low: "低",
  medium: "中",
  high: "高"
};

const priorityClassName: Record<TaskListItem["priority"], string> = {
  none: "border-[#d8d2c2] text-[#5c5550]",
  low: "border-[#3e4a5c] text-[#3e4a5c]",
  medium: "border-[#1b1b1a] text-[#1b1b1a]",
  high: "border-[#a6300e] bg-[#a6300e] text-[#fbfaf6]"
};

export interface TaskRowProps {
  task: TaskListItem;
  onSelect: (taskId: string) => void;
}

export function TaskRow({ task, onSelect }: TaskRowProps) {
  const isCompleted = task.status === "completed";
  const formattedDate = task.dueDate ? formatDueDate(task.dueDate) : "";
  const accessibleLabel = `${isCompleted ? "已完成：" : ""}${task.title}${formattedDate ? `，日期 ${formattedDate}` : ""}`;

  return (
    <li>
      <button
        type="button"
        onClick={() => onSelect(task.id)}
        aria-label={accessibleLabel}
        className="grid min-h-16 w-full grid-cols-[1.5rem_minmax(0,1fr)_4.75rem] items-center gap-3 border-b border-[#d8d2c2] bg-[#fbfaf6] px-0 text-left transition last:border-b-0 hover:bg-[#f3efe5] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[#1b1b1a] sm:grid-cols-[2.25rem_minmax(0,1fr)_5.5rem]"
      >
        <span
          aria-hidden="true"
          className={cn(
            "ml-3 flex h-3.5 w-3.5 items-center justify-center border text-[10px] font-black sm:ml-4",
            isCompleted ? "border-[#1b1b1a] bg-[#1b1b1a] text-[#fbfaf6]" : "border-[#1b1b1a] bg-transparent text-transparent"
          )}
        >
          {isCompleted ? "✓" : ""}
        </span>

        <span className="min-w-0 border-l border-[#d8d2c2] py-2 pl-3">
          <span
            className={cn(
              "block truncate text-sm font-bold leading-5 text-[#1b1b1a] sm:text-[15px]",
              isCompleted && "text-[#5c5550] line-through decoration-[#5c5550]"
            )}
          >
            {task.title}
          </span>
          <span className="mt-1 flex min-h-5 items-center gap-2 text-xs text-[#5c5550]">
            <span className={cn("border px-1.5 py-0.5 font-mono text-[10px] uppercase leading-4", priorityClassName[task.priority])}>
              {priorityLabel[task.priority]}
            </span>
            {isCompleted ? <span className="font-mono text-[10px] uppercase leading-4 text-[#5c5550]">已完成</span> : null}
          </span>
        </span>

        <span className="self-stretch border-l border-[#d8d2c2] px-2 py-2 text-right font-mono text-xs font-bold leading-5 text-[#a6300e] sm:px-3">
          {formattedDate}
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
