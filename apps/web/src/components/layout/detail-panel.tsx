import { TaskEditor } from "../tasks/task-editor";

export function DetailPanel() {
  return (
    <aside className="hidden h-screen w-80 shrink-0 border-l border-[#d8d2c2] bg-[#fbfaf6] xl:block">
      <div className="border-b-2 border-[#1b1b1a] px-4 py-5">
        <p className="font-mono text-[11px] uppercase tracking-[0.18em] text-[#5c5550]">Side note</p>
        <h2 className="mt-3 text-2xl font-black leading-none text-[#1b1b1a]">任务详情</h2>
        <p className="mt-2 text-xs leading-5 text-[#5c5550]">未选择任务</p>
      </div>

      <div className="px-4 py-5">
        <TaskEditor />
      </div>
    </aside>
  );
}
