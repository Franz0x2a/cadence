import { TaskEditor } from "../tasks/task-editor";

export function DetailPanel() {
  return (
    <aside className="hidden h-screen w-80 shrink-0 border-l border-neutral-200 bg-neutral-50 px-4 py-5 xl:block">
      <div className="mb-5">
        <h2 className="text-sm font-semibold text-neutral-950">任务详情</h2>
        <p className="mt-1 text-xs leading-5 text-neutral-500">未选择任务</p>
      </div>

      <TaskEditor />
    </aside>
  );
}
