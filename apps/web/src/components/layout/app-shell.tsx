import { Outlet } from "react-router-dom";
import { BottomNav } from "./bottom-nav";
import { DetailPanel } from "./detail-panel";
import { Sidebar } from "./sidebar";

export function AppShell() {
  return (
    <div className="min-h-screen bg-white text-neutral-950">
      <div className="flex min-h-screen">
        <Sidebar />
        <main className="min-w-0 flex-1 pb-14 lg:pb-0">
          <Outlet />
        </main>
        <DetailPanel />
      </div>
      <BottomNav />
    </div>
  );
}
