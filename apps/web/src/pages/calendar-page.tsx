import { MonthCalendar } from "../components/calendar/month-calendar";

export function CalendarPage() {
  return (
    <section className="mx-auto w-full max-w-5xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center justify-between gap-3">
        <h2 className="truncate text-xl font-semibold text-neutral-950">月历</h2>
        <span className="shrink-0 text-sm text-neutral-500">2026-06</span>
      </header>

      <MonthCalendar />
    </section>
  );
}
