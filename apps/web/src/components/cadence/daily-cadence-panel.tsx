const energyOptions = ["低", "中", "高"];
const moodOptions = ["平稳", "紧张", "积极"];

export function DailyCadencePanel() {
  return (
    <section className="mb-4 border-y border-[#d8d2c2] bg-[#fbfaf6]" aria-labelledby="daily-cadence-title">
      <div className="grid gap-3 border-b border-[#d8d2c2] px-0 py-3 sm:grid-cols-[8rem_1fr_auto] sm:items-center">
        <h3 id="daily-cadence-title" className="text-2xl font-black leading-none text-[#1b1b1a]">
          今日节奏
        </h3>
        <p className="text-sm leading-6 text-[#5c5550]">用一行重点、两个状态和一段复盘约束今天。</p>
        <span className="shrink-0 border border-[#d8d2c2] px-2 py-1 font-mono text-[10px] uppercase tracking-[0.16em] text-[#5c5550]">
          本地草稿
        </span>
      </div>

      <div className="grid gap-0 sm:grid-cols-[minmax(0,1fr)_11rem_11rem]">
        <label className="min-w-0 border-b border-[#d8d2c2] py-3 text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550] sm:border-b-0 sm:border-r sm:pr-3">
          今日重点
          <input
            className="mt-2 h-10 w-full border border-[#d8d2c2] bg-transparent px-3 text-sm font-semibold normal-case tracking-normal text-[#1b1b1a] outline-none transition focus:border-[#1b1b1a]"
            placeholder="写下今天最重要的一件事"
            type="text"
          />
        </label>

        <fieldset className="min-w-0 border-b border-[#d8d2c2] py-3 sm:border-b-0 sm:border-r sm:px-3">
          <legend className="text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550]">能量</legend>
          <div className="mt-1 grid grid-cols-3 gap-1">
            {energyOptions.map((option) => (
              <button
                key={option}
                className="h-9 border border-[#d8d2c2] bg-transparent text-xs font-bold text-[#5c5550] transition hover:border-[#1b1b1a] hover:bg-[#1b1b1a] hover:text-[#fbfaf6]"
                type="button"
              >
                {option}
              </button>
            ))}
          </div>
        </fieldset>

        <fieldset className="min-w-0 py-3 sm:pl-3">
          <legend className="text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550]">心情</legend>
          <div className="mt-1 grid grid-cols-3 gap-1">
            {moodOptions.map((option) => (
              <button
                key={option}
                className="h-9 border border-[#d8d2c2] bg-transparent text-xs font-bold text-[#5c5550] transition hover:border-[#a6300e] hover:bg-[#a6300e] hover:text-[#fbfaf6]"
                type="button"
              >
                {option}
              </button>
            ))}
          </div>
        </fieldset>
      </div>

      <label className="block border-t border-[#d8d2c2] py-3 text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550]">
        复盘
        <textarea
          className="mt-2 min-h-16 w-full resize-y border border-[#d8d2c2] bg-transparent px-3 py-2 text-sm normal-case leading-6 tracking-normal text-[#1b1b1a] outline-none transition focus:border-[#1b1b1a]"
          placeholder="记录今天的偏差、完成情况或下一步"
        />
      </label>
    </section>
  );
}
