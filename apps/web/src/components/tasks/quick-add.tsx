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
      <form className="flex min-h-12 items-center gap-2 border-y border-[#1b1b1a] bg-[#fbfaf6]" onSubmit={handleSubmit}>
        <span className="hidden self-stretch border-r border-[#d8d2c2] px-3 py-3 font-mono text-[11px] uppercase tracking-[0.18em] text-[#5c5550] sm:block">
          Add
        </span>
        <input
          aria-label="添加任务"
          value={title}
          onChange={(event) => setTitle(event.target.value)}
          placeholder={placeholder}
          disabled={isSubmitting}
          className="h-11 min-w-0 flex-1 bg-transparent px-3 text-sm font-semibold text-[#1b1b1a] outline-none placeholder:text-[#8f887b]"
        />
        <button
          type="submit"
          disabled={isSubmitting || !title.trim()}
          className="mr-2 inline-flex h-8 w-8 items-center justify-center border border-[#1b1b1a] bg-[#1b1b1a] text-[#fbfaf6] transition hover:bg-[#a6300e] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#1b1b1a] disabled:cursor-not-allowed disabled:border-[#d8d2c2] disabled:bg-transparent disabled:text-[#8f887b]"
          aria-label="新增任务"
        >
          <Plus className="h-4 w-4" aria-hidden="true" />
        </button>
      </form>
      {error ? (
        <p role="alert" className="min-w-0 break-words border-b border-[#a6300e] bg-[#fff4ee] px-3 py-2 text-center text-sm font-semibold text-[#a6300e]">
          {error}
        </p>
      ) : null}
    </div>
  );
}
