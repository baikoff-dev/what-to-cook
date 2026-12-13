package io.github.baikoff.whattocook.nutrition.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class BatchNutritionRepository {
	private static final RowMapper<StoredCalculation> ROW = (result, index) -> new StoredCalculation(
			result.getLong("id"), result.getLong("batch_id"), result.getObject("confirmation_id", UUID.class),
			result.getTimestamp("saved_at").toInstant(), result.getString("calculation_json"));
	private final JdbcTemplate jdbc;
	public BatchNutritionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public void insertIfAbsent(long userId, long batchId, UUID confirmation, String snapshot, Instant savedAt) {
		jdbc.update("""
				INSERT INTO batch_nutrition_calculations (confirmation_id, batch_id, telegram_user_id, calculation_json, saved_at)
				VALUES (?, ?, ?, CAST(? AS jsonb), ?) ON CONFLICT (confirmation_id) DO NOTHING
				""", confirmation, batchId, userId, snapshot, Timestamp.from(savedAt));
	}

	public Optional<StoredCalculation> findByConfirmation(long userId, long batchId, UUID confirmation) {
		return jdbc.query("SELECT * FROM batch_nutrition_calculations WHERE telegram_user_id = ? AND batch_id = ? AND confirmation_id = ?",
				ROW, userId, batchId, confirmation).stream().findFirst();
	}

	public Optional<StoredCalculation> latest(long userId, long batchId) {
		return jdbc.query("SELECT * FROM batch_nutrition_calculations WHERE telegram_user_id = ? AND batch_id = ? ORDER BY id DESC LIMIT 1",
				ROW, userId, batchId).stream().findFirst();
	}

	public record StoredCalculation(long id, long batchId, UUID confirmationId, Instant savedAt, String json) {}
}
