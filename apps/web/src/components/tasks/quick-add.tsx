import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";

export interface QuickAddProps {
  onAdd?: (title: string) => void;
  placeholder?: string;
}

export function QuickAdd({ onAdd, placeholder = "添加任务" }: QuickAddProps) {
  const [title, setTitle] = useState("");

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const nextTitle = title.trim();

    if (!nextTitle) {
      return;
    }

    onAdd?.(nextTitle);
    setTitle("");
  }

  return (
    <form className="flex h-11 items-center gap-2 border-y border-neutral-200 bg-white px-3" onSubmit={handleSubmit}>
      <input
        aria-label="添加任务"
        value={title}
        onChange={(event) => setTitle(event.target.value)}
        placeholder={placeholder}
        className="h-9 min-w-0 flex-1 bg-transparent text-sm text-neutral-950 outline-none placeholder:text-neutral-400"
      />
      <button
        type="submit"
        className="inline-flex h-8 w-8 items-center justify-center rounded-md border border-neutral-300 text-neutral-700 transition hover:bg-neutral-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-neutral-900"
        aria-label="新增任务"
      >
        <Plus className="h-4 w-4" aria-hidden="true" />
      </button>
    </form>
  );
}
