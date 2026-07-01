import { TaskRow } from "./task-row";

export type TaskStatus = "open" | "completed";
export type TaskPriority = "none" | "low" | "medium" | "high";

export interface TaskListItem {
  id: string;
  title: string;
  status: TaskStatus;
  priority: TaskPriority;
  dueDate?: string | null;
}

export interface TaskListProps {
  tasks: TaskListItem[];
  onSelect: (taskId: string) => void;
  emptyLabel?: string;
}

export function TaskList({ tasks, onSelect, emptyLabel = "暂无任务" }: TaskListProps) {
  if (tasks.length === 0) {
    return (
      <div className="grid min-h-36 place-items-center border-y border-[#d8d2c2] bg-[#fbfaf6] px-4 text-center">
        <div>
          <p className="font-mono text-[11px] uppercase tracking-[0.18em] text-[#5c5550]">No entries</p>
          <p className="mt-2 text-sm font-semibold text-[#1b1b1a]">{emptyLabel}</p>
        </div>
      </div>
    );
  }

  return (
    <ul className="border-y border-[#1b1b1a]" aria-label="日计划任务列表">
      {tasks.map((task) => (
        <TaskRow key={task.id} task={task} onSelect={onSelect} />
      ))}
    </ul>
  );
}
