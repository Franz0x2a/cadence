const weekDays = ["一", "二", "三", "四", "五", "六", "日"];
const dayCells = Array.from({ length: 35 }, (_, index) => (index < 31 ? index + 1 : null));

export function MonthCalendar() {
  return (
    <div className="w-full" aria-label="月历网格">
      <div className="grid grid-cols-7 border-l border-t border-neutral-200">
        {weekDays.map((day) => (
          <div
            key={day}
            className="flex h-8 items-center justify-center border-b border-r border-neutral-200 bg-neutral-50 text-xs font-medium text-neutral-500"
          >
            {day}
          </div>
        ))}

        {dayCells.map((day, index) => (
          <button
            key={index}
            aria-label={day === null ? `空白日期 ${index + 1}` : `${day} 日`}
            className="aspect-square min-h-14 border-b border-r border-neutral-200 bg-white p-2 text-left text-sm font-medium text-neutral-800 transition hover:bg-neutral-50 disabled:bg-neutral-50 disabled:text-neutral-300 sm:min-h-20"
            disabled={day === null}
            type="button"
          >
            {day}
          </button>
        ))}
      </div>
    </div>
  );
}
