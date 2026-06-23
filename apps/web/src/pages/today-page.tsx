import { DailyCadencePanel } from "../components/cadence/daily-cadence-panel";
import { getLocalDateOnly } from "../lib/tasks";
import { TaskPage } from "./inbox-page";

export function TodayPage() {
  const today = getLocalDateOnly();

  return (
    <TaskPage
      title="今天"
      taskQuery={{ view: "today", date: today }}
      createContext={{ dueDate: today }}
      childrenBeforeQuickAdd={<DailyCadencePanel />}
    />
  );
}
