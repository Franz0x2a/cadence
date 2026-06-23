import { CalendarDays, CheckSquare, Inbox, ListTodo, Settings, Sun } from "lucide-react";
import { NavLink } from "react-router-dom";
import { cn } from "../../lib/cn";

const primaryItems = [
  { label: "收集箱", to: "/app/inbox", icon: Inbox },
  { label: "今天", to: "/app/today", icon: Sun },
  { label: "最近 7 天", to: "/app/upcoming", icon: CalendarDays },
  { label: "月历", to: "/app/calendar", icon: CheckSquare },
  { label: "设置", to: "/app/settings", icon: Settings }
];

const listItems = [{ label: "个人", to: "/app/lists/personal" }];

export function Sidebar() {
  return (
    <aside className="hidden h-screen w-64 shrink-0 border-r border-neutral-200 bg-neutral-100/80 px-3 py-4 lg:flex lg:flex-col">
      <div className="px-2 pb-4">
        <h1 className="truncate text-lg font-semibold text-neutral-950">Cadence</h1>
      </div>

      <nav className="space-y-1" aria-label="主导航">
        {primaryItems.map((item) => (
          <SidebarLink key={item.to} to={item.to} label={item.label} icon={item.icon} />
        ))}
      </nav>

      <div className="mt-6">
        <div className="px-2 pb-2 text-xs font-medium text-neutral-500">清单</div>
        <nav className="space-y-1" aria-label="清单列表">
          {listItems.map((item) => (
            <SidebarLink key={item.to} to={item.to} label={item.label} icon={ListTodo} />
          ))}
        </nav>
      </div>
    </aside>
  );
}

interface SidebarLinkProps {
  to: string;
  label: string;
  icon: React.ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
}

function SidebarLink({ to, label, icon: Icon }: SidebarLinkProps) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cn(
          "flex h-9 items-center gap-2 rounded-md px-2 text-sm font-medium text-neutral-700 transition hover:bg-white hover:text-neutral-950",
          isActive && "bg-white text-neutral-950 shadow-sm"
        )
      }
    >
      <Icon className="h-4 w-4 shrink-0" aria-hidden={true} />
      <span className="truncate">{label}</span>
    </NavLink>
  );
}
