import { Download, Upload } from "lucide-react";

export function ImportExportSettings() {
  return (
    <section className="rounded-md border border-neutral-200 bg-white p-4" aria-labelledby="import-export-settings-title">
      <div className="mb-4">
        <h3 id="import-export-settings-title" className="text-sm font-semibold text-neutral-950">
          导入与导出
        </h3>
        <p className="mt-1 text-sm text-neutral-500">JSON 数据导入导出入口占位，不执行写入。</p>
      </div>

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <button
          className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-neutral-200 bg-white px-3 text-sm font-medium text-neutral-700 transition hover:border-neutral-300 hover:text-neutral-950"
          type="button"
        >
          <Download className="h-4 w-4" aria-hidden={true} />
          导出 JSON
        </button>

        <label className="inline-flex h-9 cursor-pointer items-center justify-center gap-2 rounded-md border border-neutral-200 bg-white px-3 text-sm font-medium text-neutral-700 transition hover:border-neutral-300 hover:text-neutral-950">
          <Upload className="h-4 w-4" aria-hidden={true} />
          选择 JSON
          <input className="sr-only" type="file" accept="application/json,.json" />
        </label>
      </div>
    </section>
  );
}
