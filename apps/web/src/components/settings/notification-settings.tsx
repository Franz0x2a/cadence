import { Bell, Send } from "lucide-react";

export function NotificationSettings() {
  return (
    <section className="border border-[#1b1b1a] bg-[#fbfaf6]" aria-labelledby="notification-settings-title">
      <div className="grid gap-3 border-b border-[#d8d2c2] p-4 sm:grid-cols-[1rem_1fr]">
        <Bell className="mt-1 h-4 w-4 shrink-0 text-[#a6300e]" aria-hidden={true} />
        <div className="min-w-0">
          <p className="font-mono text-[10px] uppercase tracking-[0.18em] text-[#5c5550]">Channel</p>
          <h3 id="notification-settings-title" className="mt-2 text-2xl font-black leading-none text-[#1b1b1a]">
            通知
          </h3>
          <p className="mt-2 text-sm leading-6 text-[#5c5550]">Telegram 通知占位配置，当前不保存。</p>
        </div>
      </div>

      <div className="grid gap-0 sm:grid-cols-2">
        <label className="border-b border-[#d8d2c2] p-4 text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550] sm:border-b-0 sm:border-r">
          Bot 状态
          <input
            className="mt-2 h-10 w-full border border-[#d8d2c2] bg-[#f3efe5] px-3 text-sm font-semibold normal-case tracking-normal text-[#5c5550]"
            readOnly
            value="未连接"
          />
        </label>
        <label className="p-4 text-xs font-bold uppercase tracking-[0.12em] text-[#5c5550]">
          Chat ID
          <input
            className="mt-2 h-10 w-full border border-[#d8d2c2] bg-transparent px-3 text-sm font-semibold normal-case tracking-normal text-[#1b1b1a] outline-none transition focus:border-[#1b1b1a]"
            placeholder="待配置"
            type="text"
          />
        </label>
      </div>

      <button
        className="m-4 inline-flex h-10 items-center gap-2 border border-[#1b1b1a] bg-[#1b1b1a] px-3 text-sm font-bold text-[#fbfaf6] transition hover:bg-[#a6300e]"
        type="button"
      >
        <Send className="h-4 w-4" aria-hidden={true} />
        测试通知
      </button>
    </section>
  );
}
