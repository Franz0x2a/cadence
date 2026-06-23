import { CalendarDays, Inbox, ListTodo, Settings, Sun } from "lucide-react";
import { NavLink } from "react-router-dom";
import { cn } from "../../lib/cn";

const navItems = [
  { label: "收集", to: "/app/inbox", icon: Inbox },
  { label: "今天", to: "/app/today", icon: Sun },
  { label: "7 天", to: "/app/upcoming", icon: CalendarDays },
  { label: "月历", to: "/app/calendar", icon: CalendarDays },
  { label: "清单", to: "/app/lists/personal", icon: ListTodo },
  { label: "设置", to: "/app/settings", icon: Settings }
];

export function BottomNav() {
  return (
    <nav
      aria-label="底部导航"
      className="fixed inset-x-0 bottom-0 z-20 grid h-14 grid-cols-6 border-t border-neutral-200 bg-white lg:hidden"
    >
      {navItems.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          className={({ isActive }) =>
            cn(
              "flex min-w-0 flex-col items-center justify-center gap-0.5 text-[11px] font-medium text-neutral-500",
              isActive && "text-neutral-950"
            )
          }
        >
          <item.icon className="h-4 w-4" aria-hidden={true} />
          <span className="max-w-full truncate">{item.label}</span>
        </NavLink>
      ))}
    </nav>
  );
}
