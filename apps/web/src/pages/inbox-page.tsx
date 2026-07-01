import type { ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { QuickAdd } from "../components/tasks/quick-add";
import { TaskList, type TaskListItem } from "../components/tasks/task-list";
import { createTask, fetchTasks, taskQueryKey, type CreateTaskPayload, type TaskQuery } from "../lib/tasks";

export function InboxPage() {
  return <TaskPage title="收集箱" taskQuery={{ view: "inbox" }} />;
}

export interface TaskPageProps {
  title: string;
  taskQuery: TaskQuery;
  createContext?: Partial<Pick<CreateTaskPayload, "listId" | "dueDate">>;
  emptyLabel?: string;
  childrenBeforeQuickAdd?: ReactNode;
}

export function TaskPage({ title, taskQuery, createContext, emptyLabel, childrenBeforeQuickAdd }: TaskPageProps) {
  const queryClient = useQueryClient();
  const todayLabel = new Intl.DateTimeFormat("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    weekday: "short"
  }).format(new Date());
  const queryKey = taskQueryKey(taskQuery);
  const tasksQuery = useQuery({
    queryKey,
    queryFn: () => fetchTasks(taskQuery)
  });
  const createTaskMutation = useMutation({
    mutationFn: (title: string) =>
      createTask({
        title,
        priority: "none",
        ...createContext
      }),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey });
    }
  });

  return (
    <section className="mx-auto w-full max-w-5xl px-4 py-6 sm:px-6 lg:py-8">
      <header className="mb-5 border-b-2 border-[#1b1b1a] pb-4">
        <div className="mb-3 flex items-center justify-between gap-3 text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">
          <span>Daily index</span>
          <span>{todayLabel}</span>
        </div>
        <h2 className="truncate text-5xl font-black leading-none tracking-normal text-[#1b1b1a] sm:text-6xl">{title}</h2>
      </header>

      {childrenBeforeQuickAdd}
      <QuickAdd
        onAdd={async (taskTitle) => {
          await createTaskMutation.mutateAsync(taskTitle);
        }}
      />
      <TaskListState
        tasks={tasksQuery.data ?? []}
        isLoading={tasksQuery.isLoading}
        isError={tasksQuery.isError}
        error={tasksQuery.error}
        {...(emptyLabel ? { emptyLabel } : {})}
      />
    </section>
  );
}

interface TaskListStateProps {
  tasks: TaskListItem[];
  isLoading: boolean;
  isError: boolean;
  error: Error | null;
  emptyLabel?: string;
}

function TaskListState({ tasks, isLoading, isError, error, emptyLabel }: TaskListStateProps) {
  if (isLoading) {
    return (
      <div className="grid min-h-36 min-w-0 place-items-center border-y border-[#d8d2c2] px-3 text-center">
        <div>
          <p className="font-mono text-[11px] uppercase tracking-[0.18em] text-[#5c5550]">Loading</p>
          <p className="mt-2 text-sm font-semibold text-[#1b1b1a]">正在加载任务</p>
        </div>
      </div>
    );
  }

  if (isError) {
    return (
      <div
        role="alert"
        className="flex min-h-36 min-w-0 items-center justify-center break-words border-y border-[#a6300e] bg-[#fff4ee] px-3 text-center text-sm font-semibold text-[#a6300e]"
      >
        {error?.message ?? "任务加载失败"}
      </div>
    );
  }

  return <TaskList tasks={tasks} onSelect={() => undefined} {...(emptyLabel ? { emptyLabel } : {})} />;
}
