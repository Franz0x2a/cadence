const weekDays = ["一", "二", "三", "四", "五", "六", "日"];
const dayCells = Array.from({ length: 35 }, (_, index) => (index < 31 ? index + 1 : null));

export function MonthCalendar() {
  return (
    <div className="w-full" aria-label="月历网格">
      <div className="grid grid-cols-7 border-l border-t border-[#1b1b1a] bg-[#fbfaf6]">
        {weekDays.map((day) => (
          <div
            key={day}
            className="flex h-9 items-center justify-center border-b border-r border-[#d8d2c2] bg-[#f3efe5] font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]"
          >
            {day}
          </div>
        ))}

        {dayCells.map((day, index) => (
          <button
            key={index}
            aria-label={day === null ? `空白日期 ${index + 1}` : `${day} 日`}
            className="aspect-square min-h-16 border-b border-r border-[#d8d2c2] bg-[#fbfaf6] p-2 text-left font-mono text-sm font-bold text-[#1b1b1a] transition hover:bg-[#1b1b1a] hover:text-[#fbfaf6] disabled:bg-[#f3efe5] disabled:text-[#bbb3a1] sm:min-h-24"
            disabled={day === null}
            type="button"
          >
            <span>{day}</span>
            {day && day % 6 === 0 ? <span className="mt-3 block h-1 w-8 bg-[#a6300e]" aria-hidden={true} /> : null}
          </button>
        ))}
      </div>
    </div>
  );
}
