import { CalendarDays, Inbox, ListTodo, Settings, Sun } from "lucide-react";
import { NavLink } from "react-router-dom";
import { cn } from "../../lib/cn";

const primaryItems = [
  { index: "01", label: "收集箱", to: "/app/inbox", icon: Inbox },
  { index: "02", label: "今天", to: "/app/today", icon: Sun },
  { index: "03", label: "最近 7 天", to: "/app/upcoming", icon: CalendarDays },
  { index: "04", label: "月历", to: "/app/calendar", icon: CalendarDays },
  { index: "05", label: "设置", to: "/app/settings", icon: Settings }
];

const listItems = [{ index: "A1", label: "个人", to: "/app/lists/personal" }];

export function Sidebar() {
  return (
    <aside className="hidden h-screen w-64 shrink-0 border-r border-[#d8d2c2] bg-[#fbfaf6] lg:flex lg:flex-col">
      <div className="border-b border-[#1b1b1a] px-4 py-5">
        <h1 className="truncate text-2xl font-black leading-none tracking-normal text-[#1b1b1a]">Cadence</h1>
        <p className="mt-2 text-[11px] uppercase tracking-[0.18em] text-[#5c5550]">Personal index</p>
      </div>

      <nav className="border-b border-[#d8d2c2]" aria-label="主导航">
        {primaryItems.map((item) => (
          <SidebarLink key={item.to} to={item.to} index={item.index} label={item.label} icon={item.icon} />
        ))}
      </nav>

      <div className="mt-7">
        <div className="px-4 pb-2 text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">清单</div>
        <nav className="border-y border-[#d8d2c2]" aria-label="清单列表">
          {listItems.map((item) => (
            <SidebarLink key={item.to} to={item.to} index={item.index} label={item.label} icon={ListTodo} />
          ))}
        </nav>
      </div>
    </aside>
  );
}

interface SidebarLinkProps {
  to: string;
  index: string;
  label: string;
  icon: React.ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
}

function SidebarLink({ to, index, label, icon: Icon }: SidebarLinkProps) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cn(
          "grid min-h-11 grid-cols-[2.25rem_1rem_1fr] items-center gap-2 border-b border-[#d8d2c2] px-4 text-sm font-semibold text-[#5c5550] transition last:border-b-0 hover:bg-[#f3efe5] hover:text-[#1b1b1a]",
          isActive && "bg-[#1b1b1a] text-[#fbfaf6] hover:bg-[#1b1b1a] hover:text-[#fbfaf6]"
        )
      }
    >
      <span className="font-mono text-[11px]" aria-hidden={true}>
        {index}
      </span>
      <Icon className="h-3.5 w-3.5 shrink-0" aria-hidden={true} />
      <span className="truncate">{label}</span>
    </NavLink>
  );
}
