import type { TaskListItem } from "./task-list";

export interface TaskEditorProps {
  task?: TaskListItem | null;
}

export function TaskEditor({ task }: TaskEditorProps) {
  return (
    <div className="space-y-5">
      <div className="space-y-2">
        <label className="block font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]" htmlFor="task-editor-title">
          标题
        </label>
        <input
          id="task-editor-title"
          value={task?.title ?? ""}
          readOnly
          placeholder="选择任务"
          className="h-11 w-full border border-[#d8d2c2] bg-transparent px-3 text-sm font-semibold text-[#1b1b1a] outline-none placeholder:text-[#8f887b]"
        />
      </div>

      <div className="space-y-2">
        <label className="block font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]" htmlFor="task-editor-notes">
          备注
        </label>
        <textarea
          id="task-editor-notes"
          readOnly
          placeholder="暂无备注"
          rows={5}
          className="w-full resize-none border border-[#d8d2c2] bg-transparent px-3 py-2 text-sm leading-6 text-[#1b1b1a] outline-none placeholder:text-[#8f887b]"
        />
      </div>

      <div className="border-t border-[#d8d2c2] pt-4 text-xs leading-5 text-[#5c5550]">
        选择一条任务后，这里会作为边注展示备注、重复规则、提醒和自定义字段。
      </div>
    </div>
  );
}
