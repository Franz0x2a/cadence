import { Download, Upload } from "lucide-react";

export function ImportExportSettings() {
  return (
    <section className="border border-[#1b1b1a] bg-[#fbfaf6]" aria-labelledby="import-export-settings-title">
      <div className="border-b border-[#d8d2c2] p-4">
        <p className="font-mono text-[10px] uppercase tracking-[0.18em] text-[#5c5550]">Backup</p>
        <h3 id="import-export-settings-title" className="mt-2 text-2xl font-black leading-none text-[#1b1b1a]">
          导入与导出
        </h3>
        <p className="mt-2 text-sm leading-6 text-[#5c5550]">JSON 数据导入导出入口占位，不执行写入。</p>
      </div>

      <div className="grid gap-3 p-4 sm:grid-cols-2">
        <button
          className="inline-flex h-10 items-center justify-center gap-2 border border-[#1b1b1a] bg-[#1b1b1a] px-3 text-sm font-bold text-[#fbfaf6] transition hover:bg-[#a6300e]"
          type="button"
        >
          <Download className="h-4 w-4" aria-hidden={true} />
          导出 JSON
        </button>

        <label className="inline-flex h-10 cursor-pointer items-center justify-center gap-2 border border-[#1b1b1a] bg-transparent px-3 text-sm font-bold text-[#1b1b1a] transition hover:bg-[#1b1b1a] hover:text-[#fbfaf6]">
          <Upload className="h-4 w-4" aria-hidden={true} />
          选择 JSON
          <input className="sr-only" type="file" accept="application/json,.json" />
        </label>
      </div>
    </section>
  );
}
