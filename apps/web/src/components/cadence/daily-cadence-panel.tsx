const energyOptions = ["低", "中", "高"];
const moodOptions = ["平稳", "紧张", "积极"];

export function DailyCadencePanel() {
  return (
    <section className="mb-4 rounded-md border border-neutral-200 bg-neutral-50 p-3" aria-labelledby="daily-cadence-title">
      <div className="mb-3 flex items-center justify-between gap-3">
        <h3 id="daily-cadence-title" className="text-sm font-semibold text-neutral-950">
          今日节奏
        </h3>
        <span className="shrink-0 text-xs text-neutral-500">本地草稿</span>
      </div>

      <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_11rem_11rem]">
        <label className="min-w-0 text-xs font-medium text-neutral-600">
          今日重点
          <input
            className="mt-1 h-9 w-full rounded-md border border-neutral-200 bg-white px-3 text-sm text-neutral-950 outline-none transition focus:border-neutral-400"
            placeholder="写下今天最重要的一件事"
            type="text"
          />
        </label>

        <fieldset className="min-w-0">
          <legend className="text-xs font-medium text-neutral-600">能量</legend>
          <div className="mt-1 grid grid-cols-3 gap-1">
            {energyOptions.map((option) => (
              <button
                key={option}
                className="h-9 rounded-md border border-neutral-200 bg-white text-xs font-medium text-neutral-700 transition hover:border-neutral-300 hover:text-neutral-950"
                type="button"
              >
                {option}
              </button>
            ))}
          </div>
        </fieldset>

        <fieldset className="min-w-0">
          <legend className="text-xs font-medium text-neutral-600">心情</legend>
          <div className="mt-1 grid grid-cols-3 gap-1">
            {moodOptions.map((option) => (
              <button
                key={option}
                className="h-9 rounded-md border border-neutral-200 bg-white text-xs font-medium text-neutral-700 transition hover:border-neutral-300 hover:text-neutral-950"
                type="button"
              >
                {option}
              </button>
            ))}
          </div>
        </fieldset>
      </div>

      <label className="mt-3 block text-xs font-medium text-neutral-600">
        复盘
        <textarea
          className="mt-1 min-h-16 w-full resize-y rounded-md border border-neutral-200 bg-white px-3 py-2 text-sm text-neutral-950 outline-none transition focus:border-neutral-400"
          placeholder="记录今天的偏差、完成情况或下一步"
        />
      </label>
    </section>
  );
}
