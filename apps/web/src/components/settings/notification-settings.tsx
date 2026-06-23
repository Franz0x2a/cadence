import { Bell, Send } from "lucide-react";

export function NotificationSettings() {
  return (
    <section className="rounded-md border border-neutral-200 bg-white p-4" aria-labelledby="notification-settings-title">
      <div className="mb-4 flex items-start gap-3">
        <Bell className="mt-0.5 h-4 w-4 shrink-0 text-neutral-500" aria-hidden={true} />
        <div className="min-w-0">
          <h3 id="notification-settings-title" className="text-sm font-semibold text-neutral-950">
            通知
          </h3>
          <p className="mt-1 text-sm text-neutral-500">Telegram 通知占位配置，当前不保存。</p>
        </div>
      </div>

      <div className="grid gap-3 sm:grid-cols-2">
        <label className="text-xs font-medium text-neutral-600">
          Bot 状态
          <input
            className="mt-1 h-9 w-full rounded-md border border-neutral-200 bg-neutral-50 px-3 text-sm text-neutral-700"
            readOnly
            value="未连接"
          />
        </label>
        <label className="text-xs font-medium text-neutral-600">
          Chat ID
          <input
            className="mt-1 h-9 w-full rounded-md border border-neutral-200 bg-white px-3 text-sm text-neutral-950 outline-none transition focus:border-neutral-400"
            placeholder="待配置"
            type="text"
          />
        </label>
      </div>

      <button
        className="mt-4 inline-flex h-9 items-center gap-2 rounded-md border border-neutral-200 bg-white px-3 text-sm font-medium text-neutral-700 transition hover:border-neutral-300 hover:text-neutral-950"
        type="button"
      >
        <Send className="h-4 w-4" aria-hidden={true} />
        测试通知
      </button>
    </section>
  );
}
