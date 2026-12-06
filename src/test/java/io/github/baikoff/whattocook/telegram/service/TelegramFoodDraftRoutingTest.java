package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramUpdate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelegramFoodDraftRoutingTest {
	private final TelegramRecommendationService recommendations = mock(TelegramRecommendationService.class);
	private final TelegramShoppingListService shopping = mock(TelegramShoppingListService.class);
	private final TelegramFoodDraftService food = mock(TelegramFoodDraftService.class);
	private final TelegramUpdateHandler handler = new TelegramUpdateHandler(Set.of(42L), recommendations, shopping, food);
	private final TelegramOutgoingMessage response = new TelegramOutgoingMessage(42, "Ответ", List.of());

	@Test
	@DisplayName("Включённый помощник доступен из стартового меню")
	void enabledAssistantAppearsInMenu() {
		assertThat(handler.handle(new TelegramUpdate(1, 42, 42, "/start")))
				.hasValueSatisfying(message -> assertThat(message.buttons()).extracting(TelegramButton::text)
						.contains("Описать приготовленное"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"FOOD_DRAFT_BEGIN", "FOOD_DRAFT_CANCEL", "FOOD_DRAFT_RETRY", "FOOD_DRAFT_CLARIFY",
			"FOOD_BATCH_REVIEW", "FOOD_BATCH_CONFIRM:invalid", "FOOD_DRAFT_BACK"})
	@DisplayName("Запрет доступа проверяется до обращения к помощнику")
	void unauthorizedUserCannotAccessAssistant(String action) {
		assertThat(handler.handle(TelegramUpdate.callback(1, 99, 99, "cb", action))).isEmpty();
		assertThat(handler.handle(new TelegramUpdate(2, 99, 99, "Мой суп"))).isEmpty();
		verifyNoInteractions(food, recommendations, shopping);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/start", "/shopping", "MENU", "SHOPPING_LIST", "SHOPPING_ADD", "SURPRISE", "SELECT_PRODUCTS", "CHANGE_PRODUCTS", "NEXT_PRODUCT"})
	@DisplayName("Переход к другой функции отменяет черновик еды")
	void navigationCancelsFoodDraft(String action) {
		when(shopping.show(42)).thenReturn(response);
		when(shopping.beginManualItem(42)).thenReturn(response);
		when(recommendations.surprise(42)).thenReturn(response);
		when(recommendations.beginProductSelection(42)).thenReturn(response);
		when(recommendations.nextProductRecommendation(42)).thenReturn(response);
		var update = action.startsWith("/") ? new TelegramUpdate(1, 42, 42, action)
				: TelegramUpdate.callback(1, 42, 42, "cb", action);
		handler.handle(update);
		verify(food).cancel(42);
	}

	@Test
	@DisplayName("Начало и повтор разбора отменяют другие диалоги")
	void beginningAndRetryingCancelOtherDialogs() {
		when(food.begin(42)).thenReturn(response);
		when(food.retry(42)).thenReturn(Optional.of(response));
		assertThat(handler.handle(TelegramUpdate.callback(1, 42, 42, "cb", "FOOD_DRAFT_BEGIN"))).contains(response);
		assertThat(handler.handle(TelegramUpdate.callback(2, 42, 42, "cb", "FOOD_DRAFT_RETRY"))).contains(response);
		verify(recommendations, times(2)).cancelProductSelection(42);
		verify(shopping, times(2)).cancelManualItem(42);
	}

	@Test
	@DisplayName("Кнопка уточнения направляется в текущий черновик, не затрагивая другие диалоги")
	void clarificationIsRoutedToCurrentDraft() {
		when(food.beginClarification(42)).thenReturn(response);
		assertThat(handler.handle(TelegramUpdate.callback(1, 42, 42, "cb", "FOOD_DRAFT_CLARIFY"))).contains(response);
		verify(food).beginClarification(42);
		verifyNoInteractions(recommendations, shopping);
	}

	@Test
	@DisplayName("Проверка и подтверждение получают личность пользователя, список отменяет текущие диалоги")
	void batchActionsUseActorAndNavigateSafely() {
		var batchAdapter = mock(TelegramFoodBatchService.class);
		var batchHandler = new TelegramUpdateHandler(Set.of(42L), recommendations, shopping, food, batchAdapter);
		when(food.review(42, 42)).thenReturn(response);
		when(food.confirm(42, 42, "FOOD_BATCH_CONFIRM:token")).thenReturn(response);
		assertThat(batchHandler.handle(TelegramUpdate.callback(1, 42, 42, "cb", "FOOD_BATCH_REVIEW"))).contains(response);
		assertThat(batchHandler.handle(TelegramUpdate.callback(2, 42, 42, "cb", "FOOD_BATCH_CONFIRM:token"))).contains(response);
		when(batchAdapter.supports("FOOD_BATCH_LIST")).thenReturn(true);
		when(batchAdapter.handle(42, 42, "FOOD_BATCH_LIST")).thenReturn(response);
		assertThat(batchHandler.handle(TelegramUpdate.callback(3, 42, 42, "cb", "FOOD_BATCH_LIST"))).contains(response);
		verify(food).review(42, 42);
		verify(food).confirm(42, 42, "FOOD_BATCH_CONFIRM:token");
		verify(food).cancel(42);
		verify(recommendations).cancelProductSelection(42);
		verify(shopping).cancelManualItem(42);
		assertThat(batchHandler.handle(TelegramUpdate.callback(4, 99, 99, "cb", "FOOD_BATCH_LIST"))).isEmpty();
		verify(batchAdapter, org.mockito.Mockito.never()).handle(99, 99, "FOOD_BATCH_LIST");
	}

	@Test
	@DisplayName("Описание направляется только активному помощнику, отмена возвращает меню")
	void textAndCancellationAreRouted() {
		when(food.isActive(42)).thenReturn(true);
		when(food.describe(42, "  Суп\n ")).thenReturn(Optional.of(response));
		assertThat(handler.handle(new TelegramUpdate(1, 42, 42, "  Суп\n "))).contains(response);
		verifyNoInteractions(recommendations);
		assertThat(handler.handle(TelegramUpdate.callback(2, 42, 42, "cb", "FOOD_DRAFT_CANCEL")))
				.hasValueSatisfying(message -> assertThat(message.text()).contains("Что приготовить?"));
		verify(food).cancel(42);
	}
}
