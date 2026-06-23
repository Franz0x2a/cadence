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
      <div className="flex min-h-32 items-center justify-center border-y border-neutral-200 text-sm text-neutral-500">
        {emptyLabel}
      </div>
    );
  }

  return (
    <ul className="divide-y-0 border-y border-neutral-200" aria-label="任务列表">
      {tasks.map((task) => (
        <TaskRow key={task.id} task={task} onSelect={onSelect} />
      ))}
    </ul>
  );
}
