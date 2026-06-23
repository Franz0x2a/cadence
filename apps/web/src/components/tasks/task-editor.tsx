import type { TaskListItem } from "./task-list";

export interface TaskEditorProps {
  task?: TaskListItem | null;
}

export function TaskEditor({ task }: TaskEditorProps) {
  return (
    <div className="space-y-4">
      <div className="space-y-2">
        <label className="block text-xs font-medium text-neutral-500" htmlFor="task-editor-title">
          标题
        </label>
        <input
          id="task-editor-title"
          value={task?.title ?? ""}
          readOnly
          placeholder="选择任务"
          className="h-10 w-full rounded-md border border-neutral-300 bg-white px-3 text-sm text-neutral-950 outline-none placeholder:text-neutral-400"
        />
      </div>

      <div className="space-y-2">
        <label className="block text-xs font-medium text-neutral-500" htmlFor="task-editor-notes">
          备注
        </label>
        <textarea
          id="task-editor-notes"
          readOnly
          placeholder="暂无备注"
          rows={5}
          className="w-full resize-none rounded-md border border-neutral-300 bg-white px-3 py-2 text-sm text-neutral-950 outline-none placeholder:text-neutral-400"
        />
      </div>
    </div>
  );
}
