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
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">{title}</h2>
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
      <div className="flex min-h-32 min-w-0 items-center justify-center border-y border-neutral-200 px-3 text-center text-sm text-neutral-500">
        正在加载任务
      </div>
    );
  }

  if (isError) {
    return (
      <div
        role="alert"
        className="flex min-h-32 min-w-0 items-center justify-center break-words border-y border-red-100 bg-red-50 px-3 text-center text-sm text-red-700"
      >
        {error?.message ?? "任务加载失败"}
      </div>
    );
  }

  return <TaskList tasks={tasks} onSelect={() => undefined} {...(emptyLabel ? { emptyLabel } : {})} />;
}
