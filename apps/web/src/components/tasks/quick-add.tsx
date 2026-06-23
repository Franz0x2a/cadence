import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";

export interface QuickAddProps {
  onAdd?: (title: string) => Promise<void> | void;
  placeholder?: string;
}

export function QuickAdd({ onAdd, placeholder = "添加任务" }: QuickAddProps) {
  const [title, setTitle] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const nextTitle = title.trim();

    if (isSubmitting || !nextTitle) {
      return;
    }

    setError(null);
    setIsSubmitting(true);

    try {
      await onAdd?.(nextTitle);
      setTitle("");
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "任务创建失败");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <div>
      <form className="flex h-11 items-center gap-2 border-y border-neutral-200 bg-white px-3" onSubmit={handleSubmit}>
        <input
          aria-label="添加任务"
          value={title}
          onChange={(event) => setTitle(event.target.value)}
          placeholder={placeholder}
          disabled={isSubmitting}
          className="h-9 min-w-0 flex-1 bg-transparent text-sm text-neutral-950 outline-none placeholder:text-neutral-400"
        />
        <button
          type="submit"
          disabled={isSubmitting || !title.trim()}
          className="inline-flex h-8 w-8 items-center justify-center rounded-md border border-neutral-300 text-neutral-700 transition hover:bg-neutral-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-neutral-900 disabled:cursor-not-allowed disabled:text-neutral-400"
          aria-label="新增任务"
        >
          <Plus className="h-4 w-4" aria-hidden="true" />
        </button>
      </form>
      {error ? (
        <p role="alert" className="min-w-0 break-words border-b border-red-100 bg-red-50 px-3 py-2 text-center text-sm text-red-700">
          {error}
        </p>
      ) : null}
    </div>
  );
}
