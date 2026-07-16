package com.cadence.api.cadence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Optional;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CadenceRepository {

    private static final String READ_COLUMNS = """
            id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
            """;

    private final Database database;

    @Inject
    public CadenceRepository(Database database) {
        this.database = database;
    }

    public Optional<CadenceRow> find(String userId, String date) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(
                        "select " + READ_COLUMNS
                                + " from daily_cadences where user_id = ? and date = ? limit 1")) {
                    statement.setString(1, userId);
                    statement.setString(2, date);
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(map(rows)) : Optional.empty();
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("read cadence", error);
        }
    }

    public CadenceRow upsert(CadenceUpsert values) {
        try {
            return database.immediateTransaction(connection -> {
                try (var statement = connection.prepareStatement("""
                        insert into daily_cadences (
                            id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        on conflict(user_id, date) do update set
                            focus_text = case when ? = 1 then excluded.focus_text else daily_cadences.focus_text end,
                            energy_level = case when ? = 1 then excluded.energy_level else daily_cadences.energy_level end,
                            mood = case when ? = 1 then excluded.mood else daily_cadences.mood end,
                            review_text = case when ? = 1 then excluded.review_text else daily_cadences.review_text end,
                            updated_at = excluded.updated_at
                        returning id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                        """)) {
                    statement.setString(1, values.id());
                    statement.setString(2, values.userId());
                    statement.setString(3, values.date());
                    statement.setString(4, values.patch().focusText());
                    setNullableInteger(statement, 5, values.patch().energyLevel());
                    statement.setString(6, values.patch().mood());
                    statement.setString(7, values.patch().reviewText());
                    statement.setString(8, values.now());
                    statement.setString(9, values.now());
                    statement.setInt(10, flag(values.patch().focusTextPresent()));
                    statement.setInt(11, flag(values.patch().energyLevelPresent()));
                    statement.setInt(12, flag(values.patch().moodPresent()));
                    statement.setInt(13, flag(values.patch().reviewTextPresent()));

                    try (var rows = statement.executeQuery()) {
                        if (!rows.next()) {
                            throw new SQLException("Cadence upsert returned no row");
                        }
                        return map(rows);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("write cadence", error);
        }
    }

    private static void setNullableInteger(java.sql.PreparedStatement statement, int index, Integer value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private static int flag(boolean value) {
        return value ? 1 : 0;
    }

    private static CadenceRow map(ResultSet rows) throws SQLException {
        Integer energyLevel = rows.getObject("energy_level") == null
                ? null
                : rows.getInt("energy_level");
        return new CadenceRow(
                rows.getString("id"),
                rows.getString("user_id"),
                rows.getString("date"),
                rows.getString("focus_text"),
                energyLevel,
                rows.getString("mood"),
                rows.getString("review_text"),
                rows.getString("created_at"),
                rows.getString("updated_at"));
    }

    private static IllegalStateException failure(String action, SQLException error) {
        return new IllegalStateException("Failed to " + action, error);
    }

    public record CadenceRow(
            String id,
            String userId,
            String date,
            String focusText,
            Integer energyLevel,
            String mood,
            String reviewText,
            String createdAt,
            String updatedAt) {
    }

    public record CadencePatch(
            boolean focusTextPresent,
            String focusText,
            boolean energyLevelPresent,
            Integer energyLevel,
            boolean moodPresent,
            String mood,
            boolean reviewTextPresent,
            String reviewText) {
    }

    public record CadenceUpsert(String id, String userId, String date, CadencePatch patch, String now) {
    }
}
