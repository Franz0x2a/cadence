import { ImportExportSettings } from "../components/settings/import-export-settings";
import { NotificationSettings } from "../components/settings/notification-settings";

export function SettingsPage() {
  return (
    <section className="mx-auto w-full max-w-4xl px-4 py-5 sm:px-6">
      <header className="mb-4 flex h-9 items-center">
        <h2 className="truncate text-xl font-semibold text-neutral-950">设置</h2>
      </header>

      <div className="space-y-4">
        <NotificationSettings />
        <ImportExportSettings />
      </div>
    </section>
  );
}
