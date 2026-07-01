import { MonthCalendar } from "../components/calendar/month-calendar";

export function CalendarPage() {
  return (
    <section className="mx-auto w-full max-w-6xl px-4 py-6 sm:px-6 lg:py-8">
      <header className="mb-5 border-b-2 border-[#1b1b1a] pb-4">
        <div className="mb-3 flex items-center justify-between gap-3 text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">
          <span>Month grid</span>
          <span>2026-06</span>
        </div>
        <h2 className="truncate text-5xl font-black leading-none tracking-normal text-[#1b1b1a] sm:text-6xl">月历</h2>
      </header>

      <MonthCalendar />
    </section>
  );
}
