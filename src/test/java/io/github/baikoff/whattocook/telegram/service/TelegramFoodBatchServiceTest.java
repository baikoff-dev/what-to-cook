package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchPage;
import io.github.baikoff.whattocook.food.service.model.FoodBatchSummary;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class TelegramFoodBatchServiceTest {
	private final FoodBatchService batches = mock(FoodBatchService.class);
	private final TelegramFoodBatchService telegram = new TelegramFoodBatchService(batches);

	@Test
	@DisplayName("Переход к ранним партиям использует курсор и владельца текущего пользователя")
	void paginationUsesOwnerAndCursor() {
		when(batches.list(42, 20L)).thenReturn(new FoodBatchPage(List.of(
				new FoodBatchSummary(19, "Борщ", Instant.parse("2026-12-06T09:00:00Z"))), 19L));
		var message = telegram.handle(42, 42, "FOOD_BATCH_LIST:20");
		assertThat(message.text()).contains("Мои партии");
		assertThat(message.buttons()).anySatisfy(button -> assertThat(button.callbackData()).isEqualTo("FOOD_BATCH_DETAILS:19"));
		assertThat(message.buttons()).anySatisfy(button -> assertThat(button.callbackData()).isEqualTo("FOOD_BATCH_LIST:19"));
		verify(batches).list(42, 20L);
	}

	@Test
	@DisplayName("Личные партии не раскрываются в группе и по некорректной кнопке")
	void groupsAndInvalidButtonsDoNotReadStorage() {
		assertThat(telegram.handle(42, -100, "FOOD_BATCH_LIST").text()).contains("личном чате");
		for (var callback : List.of("FOOD_BATCH_DETAILS:-1", "FOOD_BATCH_DETAILS:9999999999999999999", "FOOD_BATCH_LIST:0", "FOOD_BATCH_DETAILS:abc")) {
			assertThat(telegram.handle(42, 42, callback).text()).contains("недействительна");
		}
		verifyNoInteractions(batches);
	}

	@Test
	@DisplayName("Чужая или отсутствующая партия даёт одинаковый безопасный ответ")
	void unavailableBatchDoesNotLeakDetails() {
		when(batches.findById(43, 7)).thenReturn(Optional.empty());
		assertThat(telegram.handle(43, 43, "FOOD_BATCH_DETAILS:7").text()).contains("не найдена или недоступна");
		verify(batches).findById(43, 7);
	}

	@Test
	@DisplayName("Ошибка чтения не раскрывает технические сведения")
	void databaseErrorIsSafe() {
		when(batches.list(42, null)).thenThrow(new DataAccessResourceFailureException("секретный адрес базы"));
		assertThat(telegram.handle(42, 42, "FOOD_BATCH_LIST").text()).contains("Не удалось загрузить").doesNotContain("секретный");
	}
}
