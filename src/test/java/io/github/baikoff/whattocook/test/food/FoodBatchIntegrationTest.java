package io.github.baikoff.whattocook.test.food;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class FoodBatchIntegrationTest extends AbstractIntegrationTest {
	private static final long OWNER = 9001;
	private static final long OTHER = 9002;
	private static final FoodDraft DRAFT = new FoodDraft("Борщ", List.of(
			new FoodDraft.Ingredient("Свинина", "примерно 1.5 кг", List.of("Вроде корейка")),
			new FoodDraft.Ingredient("Капуста", null, List.of("Вес неизвестен"))), new BigDecimal("5"), null,
			List.of("Свёкла обжарена без масла"));
	private static final FoodDraftInput SOURCE = FoodDraftInput.initial(" Борщ\nиз свинины, вроде корейка. ")
			.clarify("Капусты не знаю; свёкла без масла. '");

	@Autowired private FoodBatchService batches;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private DataSource dataSource;

	@BeforeEach
	@AfterEach
	void clearOwnTestData() {
		jdbc.update("DELETE FROM food_batches WHERE telegram_user_id IN (?, ?)", OWNER, OTHER);
	}

	@Test
	@DisplayName("Снимок и исходные слова сохраняются точно, повтор того же ключа не перезаписывает данные")
	void snapshotAndSourceAreImmutablePerConfirmation() {
		var token = UUID.randomUUID();
		var first = batches.save(OWNER, OWNER, token, DRAFT, SOURCE);
		var replacement = new FoodDraft("Другой суп", List.of(new FoodDraft.Ingredient("Рис", "300 г", List.of())), null, null, List.of());
		var duplicate = batches.save(OWNER, OWNER, token, replacement, FoodDraftInput.initial("Другой текст"));
		assertThat(duplicate).isEqualTo(first);
		var read = batches.findById(OWNER, first.id()).orElseThrow();
		assertThat(read.draft()).isEqualTo(DRAFT);
		assertThat(read.source()).isEqualTo(SOURCE);
		assertThat(read.draft().ingredients().get(1).reportedQuantity()).isNull();
		assertThat(count(OWNER)).isEqualTo(1);
	}

	@Test
	@DisplayName("Каждый запрос фильтрует владельца, чужой ключ подтверждения не переносит право доступа")
	void ownerIsolationAppliesToDetailsConfirmationAndList() {
		var token = UUID.randomUUID();
		var saved = batches.save(OWNER, OWNER, token, DRAFT, SOURCE);
		assertThat(batches.findById(OTHER, saved.id())).isEmpty();
		assertThat(batches.findByConfirmation(OTHER, token)).isEmpty();
		assertThat(batches.list(OTHER, null).batches()).isEmpty();
		assertThatThrownBy(() -> batches.save(OTHER, OTHER, token, DRAFT, SOURCE)).isInstanceOf(IllegalStateException.class);
		assertThat(count(OTHER)).isZero();
		assertThat(batches.findById(OWNER, saved.id())).contains(saved);
	}

	@Test
	@DisplayName("Страницы не теряют и не дублируют партии и не содержат записи другого пользователя")
	void paginationReachesAllOwnBatches() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 11; i++) ids.add(batches.save(OWNER, OWNER, UUID.randomUUID(), DRAFT, SOURCE).id());
		batches.save(OTHER, OTHER, UUID.randomUUID(), DRAFT, SOURCE);
		var first = batches.list(OWNER, null);
		assertThat(first.batches()).hasSize(10);
		assertThat(first.nextBeforeId()).isEqualTo(first.batches().getLast().id());
		var second = batches.list(OWNER, first.nextBeforeId());
		assertThat(second.batches()).hasSize(1);
		assertThat(second.nextBeforeId()).isNull();
		var actual = new ArrayList<Long>();
		first.batches().forEach(batch -> actual.add(batch.id()));
		second.batches().forEach(batch -> actual.add(batch.id()));
		assertThat(actual).containsExactlyElementsOf(ids.reversed());
	}

	@Test
	@DisplayName("Два одновременных подтверждения одного ключа создают ровно одну партию")
	void concurrentConfirmationsAreIdempotentInDatabase() throws Exception {
		var token = UUID.randomUUID();
		try (var pool = Executors.newVirtualThreadPerTaskExecutor(); var blocker = dataSource.getConnection()) {
			blocker.setAutoCommit(false);
			try (var lock = blocker.createStatement()) { lock.execute("LOCK TABLE food_batches IN EXCLUSIVE MODE"); }
			var first = pool.submit(() -> batches.save(OWNER, OWNER, token, DRAFT, SOURCE));
			var second = pool.submit(() -> batches.save(OWNER, OWNER, token, DRAFT, SOURCE));
			try { awaitBlockedInserts(blocker); }
			finally { blocker.rollback(); }
			assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
		}
		assertThat(count(OWNER)).isEqualTo(1);
	}

	private long count(long userId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM food_batches WHERE telegram_user_id = ?", Long.class, userId);
	}

	private void awaitBlockedInserts(Connection connection) throws Exception {
		long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
		while (System.nanoTime() < deadline) {
			try (var query = connection.createStatement()) {
				query.execute("SELECT pg_stat_clear_snapshot()");
				try (var rows = query.executeQuery("""
						SELECT COUNT(*) FROM pg_stat_activity
						WHERE datname = current_database() AND cardinality(pg_blocking_pids(pid)) > 0
						AND query ILIKE '%INSERT INTO food_batches%'
						""")) {
					rows.next();
					if (rows.getInt(1) >= 2) return;
				}
			}
			Thread.sleep(25);
		}
		throw new AssertionError("Оба подтверждения должны одновременно дойти до заблокированной таблицы партий");
	}
}
