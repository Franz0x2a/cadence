import { CalendarDays, Inbox, ListTodo, Settings, Sun } from "lucide-react";
import { NavLink } from "react-router-dom";
import { cn } from "../../lib/cn";

const navItems = [
  { index: "01", label: "收集", to: "/app/inbox", icon: Inbox },
  { index: "02", label: "今天", to: "/app/today", icon: Sun },
  { index: "03", label: "7 天", to: "/app/upcoming", icon: CalendarDays },
  { index: "04", label: "月历", to: "/app/calendar", icon: CalendarDays },
  { index: "A1", label: "清单", to: "/app/lists/personal", icon: ListTodo },
  { index: "05", label: "设置", to: "/app/settings", icon: Settings }
];

export function BottomNav() {
  return (
    <nav
      aria-label="底部导航"
      className="fixed inset-x-0 bottom-0 z-20 grid h-14 grid-cols-6 border-t-2 border-[#1b1b1a] bg-[#fbfaf6] lg:hidden"
    >
      {navItems.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          className={({ isActive }) =>
            cn(
              "flex min-w-0 flex-col items-center justify-center gap-0.5 border-r border-[#d8d2c2] text-[10px] font-bold text-[#5c5550] last:border-r-0",
              isActive && "bg-[#1b1b1a] text-[#fbfaf6]"
            )
          }
        >
          <span className="font-mono text-[9px]" aria-hidden={true}>
            {item.index}
          </span>
          <item.icon className="h-3.5 w-3.5" aria-hidden={true} />
          <span className="max-w-full truncate">{item.label}</span>
        </NavLink>
      ))}
    </nav>
  );
}
