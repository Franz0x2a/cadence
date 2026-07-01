import { ImportExportSettings } from "../components/settings/import-export-settings";
import { NotificationSettings } from "../components/settings/notification-settings";

export function SettingsPage() {
  return (
    <section className="mx-auto w-full max-w-5xl px-4 py-6 sm:px-6 lg:py-8">
      <header className="mb-5 border-b-2 border-[#1b1b1a] pb-4">
        <div className="mb-3 text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">Controls</div>
        <h2 className="truncate text-5xl font-black leading-none tracking-normal text-[#1b1b1a] sm:text-6xl">设置</h2>
      </header>

      <div className="grid gap-4 lg:grid-cols-2">
        <NotificationSettings />
        <ImportExportSettings />
      </div>
    </section>
  );
}
