package io.github.baikoff.whattocook.product.translation;

import java.util.List;
import java.util.function.IntSupplier;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class ProductTranslationRepository {
	private static final long JOB_LOCK = 6041203;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transaction;
	public ProductTranslationRepository(JdbcTemplate jdbc, org.springframework.transaction.PlatformTransactionManager manager) {
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(manager);
	}
	public int withJobLock(IntSupplier action) {
		return jdbc.execute((ConnectionCallback<Integer>) connection -> {
			try (var statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
				statement.setLong(1, JOB_LOCK);
				try (var result = statement.executeQuery()) {
					result.next();
					if (!result.getBoolean(1)) throw new IllegalStateException("Перевод продуктов уже выполняется другим процессом");
				}
			}
			try { return action.getAsInt(); }
			finally {
				try (var statement = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
					statement.setLong(1, JOB_LOCK);
					statement.execute();
				}
			}
		});
	}
	public List<ProductTranslation.Input> pending(int limit) {
		return jdbc.query("""
				SELECT p.id, r.id AS revision_id, r.original_name, r.category
				FROM nutrition_products p JOIN nutrition_product_revisions r ON r.id = p.current_revision_id
				LEFT JOIN nutrition_product_translations t ON t.revision_id = r.id
				WHERE t.revision_id IS NULL AND p.name_ru IS NULL
				ORDER BY CASE r.category WHEN 'Cereal Grains and Pasta' THEN 0 WHEN 'Poultry Products' THEN 1
				    WHEN 'Vegetables and Vegetable Products' THEN 2 WHEN 'Dairy and Egg Products' THEN 3 ELSE 4 END,
				    p.id LIMIT ?
				""", (row, index) -> new ProductTranslation.Input(row.getLong("id"), row.getLong("revision_id"),
						row.getString("original_name"), row.getString("category")), limit);
	}
	public int save(List<ProductTranslation.Input> inputs, List<ProductTranslation> translations, String model) {
		return transaction.execute(status -> {
			int saved = 0;
			for (var translation : translations) {
				var input = inputs.stream().filter(p -> p.id() == translation.id()).findFirst().orElseThrow();
				// Новая ревизия, появившаяся во время запроса к модели, не получает старый перевод.
				saved += jdbc.update("""
						INSERT INTO nutrition_product_translations (revision_id, name_ru, category_ru, aliases, model, prompt_version)
						SELECT ?, ?, ?, ?, ?, ? WHERE EXISTS (
						    SELECT 1 FROM nutrition_products WHERE id = ? AND current_revision_id = ? AND name_ru IS NULL)
						ON CONFLICT (revision_id) DO NOTHING
						""", input.revisionId(), translation.nameRu(), translation.categoryRu(),
						String.join(" ", translation.aliases()), model, OllamaProductTranslator.PROMPT_VERSION,
						input.id(), input.revisionId());
			}
			return saved;
		});
	}
}
