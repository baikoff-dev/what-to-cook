package io.github.baikoff.whattocook.food.repository;

import io.github.baikoff.whattocook.food.service.model.FoodBatchSummary;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class FoodBatchRepository {
	private static final RowMapper<StoredBatch> ROW = (result, index) -> new StoredBatch(
			result.getLong("id"), result.getObject("confirmation_id", UUID.class), result.getLong("telegram_user_id"),
			result.getLong("telegram_chat_id"), result.getTimestamp("saved_at").toInstant(),
			result.getString("draft_json"), result.getString("source_json"));
	private final JdbcTemplate jdbc;

	public FoodBatchRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public void insertIfAbsent(UUID confirmationId, long userId, long chatId, String dish,
			String draftJson, String sourceJson, Instant savedAt) {
		jdbc.update("""
				INSERT INTO food_batches (confirmation_id, telegram_user_id, telegram_chat_id, dish_name,
				    draft_json, source_json, saved_at)
				VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)
				ON CONFLICT (confirmation_id) DO NOTHING
				""", confirmationId, userId, chatId, dish, draftJson, sourceJson, Timestamp.from(savedAt));
	}

	public Optional<StoredBatch> findByConfirmation(long userId, UUID confirmationId) {
		return jdbc.query("SELECT * FROM food_batches WHERE telegram_user_id = ? AND confirmation_id = ?",
				ROW, userId, confirmationId).stream().findFirst();
	}

	public Optional<StoredBatch> findById(long userId, long id) {
		return jdbc.query("SELECT * FROM food_batches WHERE telegram_user_id = ? AND id = ?",
				ROW, userId, id).stream().findFirst();
	}

	public List<FoodBatchSummary> list(long userId, Long beforeId, int limit) {
		RowMapper<FoodBatchSummary> summary = (result, index) -> new FoodBatchSummary(result.getLong("id"),
				result.getString("dish_name"), result.getTimestamp("saved_at").toInstant());
		if (beforeId == null) {
			return jdbc.query("SELECT id, dish_name, saved_at FROM food_batches WHERE telegram_user_id = ? ORDER BY id DESC LIMIT ?",
					summary, userId, limit);
		}
		return jdbc.query("SELECT id, dish_name, saved_at FROM food_batches WHERE telegram_user_id = ? AND id < ? ORDER BY id DESC LIMIT ?",
				summary, userId, beforeId, limit);
	}

	public record StoredBatch(long id, UUID confirmationId, long userId, long chatId,
			Instant savedAt, String draftJson, String sourceJson) {}
}
