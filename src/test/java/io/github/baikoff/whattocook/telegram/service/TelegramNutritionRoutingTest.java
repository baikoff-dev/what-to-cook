package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramUpdate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelegramNutritionRoutingTest {
	private final TelegramRecommendationService recommendations = mock(TelegramRecommendationService.class);
	private final TelegramShoppingListService shopping = mock(TelegramShoppingListService.class);
	private final TelegramFoodDraftService draft = mock(TelegramFoodDraftService.class);
	private final TelegramFoodBatchService batches = mock(TelegramFoodBatchService.class);
	private final TelegramBatchNutritionService nutrition = mock(TelegramBatchNutritionService.class);
	private final TelegramUpdateHandler handler = new TelegramUpdateHandler(Set.of(42L), recommendations, shopping, draft, batches, nutrition);
	private final TelegramOutgoingMessage response = new TelegramOutgoingMessage(42, "Ответ", List.of());

	@Test
	@DisplayName("Белый список проверяется раньше доступа к расчёту и его состоянию")
	void unauthorizedUserCannotAccessNutrition() {
		assertThat(handler.handle(TelegramUpdate.callback(1, 99, 99, "cb", "NUT_VIEW:7"))).isEmpty();
		assertThat(handler.handle(new TelegramUpdate(2, 99, 99, "100 г"))).isEmpty();
		verifyNoInteractions(nutrition, batches, draft, recommendations, shopping);
	}

	@Test
	@DisplayName("Кнопка расчёта отменяет другие диалоги, но не текущую сессию расчёта")
	void calculationCallbackDoesNotCancelItself() {
		when(nutrition.supports("NUT_BEGIN:7")).thenReturn(true);
		when(nutrition.handle(42, 42, "NUT_BEGIN:7")).thenReturn(response);
		assertThat(handler.handle(TelegramUpdate.callback(1, 42, 42, "cb", "NUT_BEGIN:7"))).contains(response);
		verify(draft).cancel(42);
		verify(shopping).cancelManualItem(42);
		verify(recommendations).cancelProductSelection(42);
		verify(nutrition, org.mockito.Mockito.never()).cancel(42);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/start", "/shopping", "MENU", "FOOD_BATCH_LIST", "FOOD_BATCH_DETAILS:7", "FOOD_DRAFT_BEGIN", "SURPRISE"})
	@DisplayName("Переход к другой функции уничтожает неподтверждённый расчёт")
	void navigationCancelsNutrition(String action) {
		when(shopping.show(42)).thenReturn(response);
		when(draft.begin(42)).thenReturn(response);
		when(recommendations.surprise(42)).thenReturn(response);
		when(batches.supports("FOOD_BATCH_LIST")).thenReturn(true);
		when(batches.supports("FOOD_BATCH_DETAILS:7")).thenReturn(true);
		when(batches.handle(42, 42, action)).thenReturn(response);
		handler.handle(action.startsWith("/") ? new TelegramUpdate(1, 42, 42, action) : TelegramUpdate.callback(1, 42, 42, "cb", action));
		verify(nutrition).cancel(42);
	}

	@Test
	@DisplayName("В активном расчёте текст массы не отправляется ИИ или другим текстовым диалогам")
	void textGoesOnlyToActiveNutritionSession() {
		when(nutrition.isActive(42)).thenReturn(true);
		when(nutrition.acceptText(42, 42, "100 г")).thenReturn(response);
		assertThat(handler.handle(new TelegramUpdate(1, 42, 42, "100 г"))).contains(response);
		verifyNoInteractions(draft, recommendations);
	}
}
