package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class TelegramFoodBatchWorkflowTest {
	private static final FoodDraft DRAFT = new FoodDraft("Борщ", List.of(
			new FoodDraft.Ingredient("Капуста", null, List.of("Вес неизвестен"))), null, null, List.of());
	private final FoodBatchService batches = mock(FoodBatchService.class);
	private final LinkedBlockingQueue<TelegramOutgoingMessage> messages = new LinkedBlockingQueue<>();
	private final AtomicInteger modelCalls = new AtomicInteger();

	@Test
	@DisplayName("Проверка не пишет в базу и фиксирует снимок без повторного вызова модели")
	void reviewDoesNotSaveOrCallModelAgain() throws Exception {
		try (var service = service()) {
			start(service);
			var review = service.review(42, 42);
			assertThat(review.text()).contains("Проверка перед сохранением", "Капуста", "количество неизвестно");
			assertThat(confirmation(review).getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(64);
			verifyNoInteractions(batches);
			assertThat(modelCalls).hasValue(1);
		}
	}

	@Test
	@DisplayName("Ошибка базы сохраняет черновик и то же подтверждение для безопасного повтора")
	void databaseFailureKeepsReviewForRetry() throws Exception {
		try (var service = service()) {
			start(service);
			var callback = confirmation(service.review(42, 42));
			var id = token(callback);
			when(batches.findByConfirmation(42, id)).thenReturn(Optional.empty());
			when(batches.save(eq(42L), eq(42L), eq(id), any(), any()))
					.thenThrow(new DataAccessResourceFailureException("секретные сведения подключения"))
					.thenReturn(saved(id));
			var error = service.confirm(42, 42, callback);
			assertThat(error.text()).contains("Не удалось", "повторить").doesNotContain("секретные");
			assertThat(error.buttons()).anySatisfy(button -> assertThat(button.callbackData()).isEqualTo(callback));
			assertThat(service.isActive(42)).isTrue();
			assertThat(service.confirm(42, 42, callback).text()).contains("сохранена");
			assertThat(service.isActive(42)).isFalse();
			verify(batches, times(2)).save(42, 42, id, DRAFT, FoodDraftInput.initial("Мой борщ"));
			assertThat(modelCalls).hasValue(1);
		}
	}

	@Test
	@DisplayName("Повтор уже выполненного подтверждения не сохраняет заново и не удаляет новый диалог")
	void repeatedSavedConfirmationDoesNotTouchNewDraft() throws Exception {
		try (var service = service()) {
			start(service);
			var callback = confirmation(service.review(42, 42));
			var id = token(callback);
			when(batches.findByConfirmation(42, id)).thenReturn(Optional.empty(), Optional.of(saved(id)));
			when(batches.save(eq(42L), eq(42L), eq(id), any(), any())).thenReturn(saved(id));
			service.confirm(42, 42, callback);
			service.begin(42);
			assertThat(service.confirm(42, 42, callback).text()).contains("Партия №7 сохранена");
			assertThat(service.isActive(42)).isTrue();
			verify(batches, times(1)).save(eq(42L), eq(42L), eq(id), any(), any());
			assertThat(modelCalls).hasValue(1);
		}
	}

	@Test
	@DisplayName("Переход к уточнениям и открытие новой проверки делают прежнее подтверждение недействительным")
	void editingAndReopeningReviewInvalidateOldToken() throws Exception {
		try (var service = service()) {
			start(service);
			var old = confirmation(service.review(42, 42));
			service.beginClarification(42);
			assertThat(service.confirm(42, 42, old).text()).contains("устарело");
			assertThat(service.review(42, 42).text()).contains("закончи уточнение");
			service.backToDraft(42);
			var current = confirmation(service.review(42, 42));
			assertThat(current).isNotEqualTo(old);
			assertThat(service.confirm(42, 42, old).text()).contains("устарело");
			verify(batches, never()).save(anyLong(), anyLong(), any(), any(), any());
			assertThat(modelCalls).hasValue(1);
		}
	}

	@Test
	@DisplayName("Некорректное подтверждение и попытка сохранить из группы не обращаются к базе")
	void malformedAndGroupActionsDoNotAccessDatabase() {
		try (var service = service()) {
			assertThat(service.confirm(42, 42, "FOOD_BATCH_CONFIRM:bad").text()).contains("устарело");
			assertThat(service.review(42, -100).text()).contains("личном чате");
			assertThat(service.confirm(42, -100, "FOOD_BATCH_CONFIRM:" + UUID.randomUUID()).text()).contains("личном чате");
			verifyNoInteractions(batches);
		}
	}

	private TelegramFoodDraftService service() {
		return new TelegramFoodDraftService(text -> { modelCalls.incrementAndGet(); return DRAFT; }, messages::add, batches);
	}

	private void start(TelegramFoodDraftService service) throws InterruptedException {
		service.begin(42);
		service.describe(42, "Мой борщ");
		for (int i = 0; i < 10; i++) {
			var message = messages.poll(2, TimeUnit.SECONDS);
			assertThat(message).isNotNull();
			if (message.text().contains("Черновик состава")) return;
		}
		throw new AssertionError("Черновик не получен");
	}

	private String confirmation(TelegramOutgoingMessage message) {
		return message.buttons().stream().filter(button -> button.text().equals("Подтвердить сохранение"))
				.findFirst().orElseThrow().callbackData();
	}

	private UUID token(String callback) { return UUID.fromString(callback.substring(TelegramFoodDraftService.CONFIRM_PREFIX.length())); }

	private FoodBatchDetails saved(UUID id) {
		return new FoodBatchDetails(7, id, 42, 42, Instant.parse("2026-12-06T09:00:00Z"), DRAFT, FoodDraftInput.initial("Мой борщ"));
	}
}
