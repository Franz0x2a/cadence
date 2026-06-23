import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import { AppShell } from "./components/layout/app-shell";
import { CalendarPage } from "./pages/calendar-page";
import { InboxPage } from "./pages/inbox-page";
import { ListPage } from "./pages/list-page";
import { LoginPage } from "./pages/login-page";
import { SettingsPage } from "./pages/settings-page";
import { TodayPage } from "./pages/today-page";
import { UpcomingPage } from "./pages/upcoming-page";

export function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/app" element={<AppShell />}>
          <Route index element={<Navigate to="/app/inbox" replace />} />
          <Route path="inbox" element={<InboxPage />} />
          <Route path="today" element={<TodayPage />} />
          <Route path="upcoming" element={<UpcomingPage />} />
          <Route path="calendar" element={<CalendarPage />} />
          <Route path="settings" element={<SettingsPage />} />
          <Route path="lists/:listId" element={<ListPage />} />
          <Route path="*" element={<Navigate to="/app/inbox" replace />} />
        </Route>
        <Route path="*" element={<Navigate to="/app/inbox" replace />} />
      </Routes>
    </BrowserRouter>
  );
}
