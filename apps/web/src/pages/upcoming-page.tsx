import { getLocalDateOnly } from "../lib/tasks";
import { TaskPage } from "./inbox-page";

export function UpcomingPage() {
  return <TaskPage title="最近 7 天" taskQuery={{ view: "upcoming", date: getLocalDateOnly() }} />;
}
