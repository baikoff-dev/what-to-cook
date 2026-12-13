package io.github.baikoff.whattocook.test.food;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import io.github.baikoff.whattocook.nutrition.model.ConfirmedMass;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import io.github.baikoff.whattocook.nutrition.repository.BatchNutritionRepository;
import io.github.baikoff.whattocook.nutrition.service.BatchNutritionService;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class BatchNutritionIntegrationTest extends AbstractIntegrationTest {
	private static final long OWNER = 9101;
	private static final long OTHER = 9102;
	@Autowired private FoodBatchService batches;
	@Autowired private BatchNutritionService nutrition;
	@Autowired private BatchNutritionRepository repository;
	@Autowired private JdbcTemplate jdbc;

	@BeforeEach
	@AfterEach
	void clearOwnData() { jdbc.update("DELETE FROM food_batches WHERE telegram_user_id IN (?, ?)", OWNER, OTHER); }

	@Test
	@DisplayName("Повторное подтверждение сохраняет первоначальный снимок, уточнение создаёт отдельную версию")
	void idempotentSnapshotsAndLatestRevision() {
		var batch = batch();
		var token = UUID.randomUUID();
		var partial = nutrition.save(OWNER, batch.id(), token, rows(null));
		var repeated = nutrition.save(OWNER, batch.id(), token, rows(new BigDecimal("100")));
		assertThat(repeated).isEqualTo(partial);
		assertThat(partial.snapshot().totals().energyKcal()).isNull();
		var complete = nutrition.save(OWNER, batch.id(), UUID.randomUUID(), rows(new BigDecimal("100")));
		assertThat(nutrition.latest(OWNER, batch.id())).contains(complete);
		assertThat(complete.snapshot().totals().complete()).isTrue();
		assertThat(complete.snapshot().totals().energyKcal()).isEqualByComparingTo("120");
		assertThat(count(batch.id())).isEqualTo(2);
		assertThat(batches.findById(OWNER, batch.id())).contains(batch);
		assertThat(repository.findByConfirmation(OWNER, batch.id(), token)).isPresent();
	}

	@Test
	@DisplayName("Владелец проверяется при чтении, записи и внешним ключом базы")
	void isolationAlsoEnforcedByForeignKey() {
		var batch = batch();
		nutrition.save(OWNER, batch.id(), UUID.randomUUID(), rows(null));
		assertThat(nutrition.latest(OTHER, batch.id())).isEmpty();
		assertThatThrownBy(() -> nutrition.save(OTHER, batch.id(), UUID.randomUUID(), rows(null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> repository.insertIfAbsent(OTHER, batch.id(), UUID.randomUUID(), "{}", Instant.now()))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(count(batch.id())).isOne();
	}

	@Test
	@DisplayName("Нельзя сохранять расчёт с потерянными или переименованными ингредиентами")
	void rejectsChangedComposition() {
		var batch = batch();
		assertThatThrownBy(() -> nutrition.save(OWNER, batch.id(), UUID.randomUUID(), List.of())).isInstanceOf(IllegalArgumentException.class);
		var row = rows(null).getFirst();
		assertThatThrownBy(() -> nutrition.save(OWNER, batch.id(), UUID.randomUUID(), List.of(
				new NutritionIngredient(0, "Другой продукт", row.product(), row.mass())))).isInstanceOf(IllegalArgumentException.class);
		assertThat(count(batch.id())).isZero();
	}

	@Test
	@DisplayName("Общий ключ подтверждения не переносит доступ к другой партии или другому пользователю")
	void confirmationCannotBeRebound() {
		var first = batch();
		var second = batch();
		var token = UUID.randomUUID();
		nutrition.save(OWNER, first.id(), token, rows(null));
		assertThatThrownBy(() -> nutrition.save(OWNER, second.id(), token, rows(null))).isInstanceOf(IllegalStateException.class);
		assertThat(count(second.id())).isZero();
	}

	@Test
	@DisplayName("Одновременные сохранения одной версии идемпотентны")
	void concurrentSavesCreateOneSnapshot() throws Exception {
		var batch = batch();
		var token = UUID.randomUUID();
		var start = new CountDownLatch(1);
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = pool.submit(() -> { start.await(); return nutrition.save(OWNER, batch.id(), token, rows(null)); });
			var second = pool.submit(() -> { start.await(); return nutrition.save(OWNER, batch.id(), token, rows(null)); });
			start.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
		}
		assertThat(count(batch.id())).isOne();
	}

	private FoodBatchDetails batch() {
		return batches.save(OWNER, OWNER, UUID.randomUUID(), new FoodDraft("Еда", List.of(
				new FoodDraft.Ingredient("Курица", "примерно 100 г", List.of())), null, null, List.of()), FoodDraftInput.initial("Еда"));
	}
	private List<NutritionIngredient> rows(BigDecimal grams) {
		var product = new NutritionProduct("TEST_CHICKEN", "Тестовая курица", NutritionProduct.FoodState.RAW,
				new NutritionValues(new BigDecimal("120"), new BigDecimal("20"), new BigDecimal("2"), BigDecimal.ZERO),
				new NutritionProduct.Source("Тестовый источник", "chicken", "https://example.org/chicken", "v1"));
		return List.of(new NutritionIngredient(0, "Курица", product, new ConfirmedMass(grams, grams != null)));
	}
	private long count(long batchId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM batch_nutrition_calculations WHERE batch_id = ?", Long.class, batchId);
	}
}
