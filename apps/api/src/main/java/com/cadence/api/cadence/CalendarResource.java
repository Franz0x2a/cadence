package com.cadence.api.cadence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.cadence.api.cadence.CalendarRepository.CalendarMonthRows;
import com.cadence.api.cadence.CalendarRepository.TaskDayCounts;
import com.cadence.api.common.DateOnly;
import com.cadence.api.error.ApiException;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

@Path("/api/calendar")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class CalendarResource {

    private static final Pattern MONTH_PATTERN = Pattern.compile("^\\d{4}-\\d{2}$");

    private final CalendarRepository repository;
    private final CurrentUser currentUser;

    @Inject
    public CalendarResource(CalendarRepository repository, CurrentUser currentUser) {
        this.repository = repository;
        this.currentUser = currentUser;
    }

    @GET
    @Path("/month")
    public CalendarMonthResponse month(@QueryParam("month") String month) {
        if (!isValidMonth(month)) {
            throw new ApiException(400, "Invalid month");
        }

        LocalDate monthStartDate = DateOnly.parse(month + "-01");
        LocalDate monthEndDate = monthStartDate.withDayOfMonth(monthStartDate.lengthOfMonth());
        String monthStart = DateOnly.format(monthStartDate);
        String monthEnd = DateOnly.format(monthEndDate);
        CalendarMonthRows rows = repository.findMonth(currentUser.userId(), monthStart, monthEnd);

        Map<String, TaskDayCounts> taskCounts = new HashMap<>();
        for (TaskDayCounts counts : rows.taskCounts()) {
            taskCounts.put(counts.date(), counts);
        }

        List<CalendarDaySummary> days = new ArrayList<>(monthStartDate.lengthOfMonth());
        for (int day = 1; day <= monthStartDate.lengthOfMonth(); day++) {
            String date = DateOnly.format(monthStartDate.withDayOfMonth(day));
            TaskDayCounts counts = taskCounts.get(date);
            days.add(new CalendarDaySummary(
                    date,
                    counts == null ? 0 : counts.taskCount(),
                    counts == null ? 0 : counts.completedTaskCount(),
                    counts == null ? 0 : counts.openTaskCount(),
                    rows.cadenceDates().contains(date)));
        }
        return new CalendarMonthResponse(month, List.copyOf(days));
    }

    private static boolean isValidMonth(String month) {
        if (month == null || !MONTH_PATTERN.matcher(month).matches()) {
            return false;
        }
        int monthNumber = Integer.parseInt(month.substring(5, 7));
        return monthNumber >= 1 && monthNumber <= 12 && DateOnly.isValid(month + "-01");
    }

    public record CalendarMonthResponse(String month, List<CalendarDaySummary> days) {
    }

    public record CalendarDaySummary(
            String date,
            int taskCount,
            int completedTaskCount,
            int openTaskCount,
            boolean hasCadence) {
    }
}
