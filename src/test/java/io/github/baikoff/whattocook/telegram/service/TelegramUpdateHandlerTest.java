package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramUpdate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;

class TelegramUpdateHandlerTest {

	private final TelegramRecommendationService recommendationService =
			mock(TelegramRecommendationService.class);
	private final TelegramShoppingListService shoppingListService =
			mock(TelegramShoppingListService.class);
	private final TelegramUpdateHandler handler =
			new TelegramUpdateHandler(Set.of(42L), recommendationService, shoppingListService);

	@Test
	@DisplayName("Разрешённый пользователь получает стартовое меню")
	void allowedUserReceivesStartMenu() {
		var response = handler.handle(new TelegramUpdate(1001L, 42L, 42L, "/start"));

		assertThat(response).hasValueSatisfying(message -> {
			assertThat(message.chatId()).isEqualTo(42L);
			assertThat(message.text()).contains("Что приготовить?");
			assertThat(message.buttons())
					.extracting(TelegramButton::text, TelegramButton::callbackData)
					.containsExactly(
							tuple("Удиви меня", "SURPRISE"),
							tuple("Подобрать по продуктам", "SELECT_PRODUCTS"),
							tuple("🛒 Список покупок", "SHOPPING_LIST"));
		});
		verify(recommendationService).cancelProductSelection(42L);
		verify(shoppingListService).cancelManualItem(42L);
	}

	@Test
	@DisplayName("Начало ручного добавления отменяет подбор рецепта, а текст направляется в покупки")
	void manualItemInputIsRoutedToShopping() {
		var shopping = mock(ShoppingListService.class);
		var dialog = new TelegramShoppingListService(shopping);
		var handlerWithDialog = new TelegramUpdateHandler(Set.of(42L), recommendationService, dialog);
		handlerWithDialog.handle(TelegramUpdate.callback(1, 42, 42, "cb", "SHOPPING_ADD"));
		verify(recommendationService).cancelProductSelection(42);
		assertThat(handlerWithDialog.handle(new TelegramUpdate(2, 42, 42, "Молоко")))
				.hasValueSatisfying(message -> assertThat(message.text()).contains("Сколько нужно: Молоко"));
		verifyNoInteractions(shopping);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/start", "/shopping", "MENU", "SHOPPING_LIST", "SELECT_PRODUCTS", "SURPRISE", "NEXT_PRODUCT"})
	@DisplayName("Навигация отменяет незавершённое ручное добавление")
	void navigationCancelsManualDialog(String action) {
		var shopping = mock(ShoppingListService.class);
		when(shopping.getList()).thenReturn(List.of());
		var dialog = new TelegramShoppingListService(shopping);
		var handlerWithDialog = new TelegramUpdateHandler(Set.of(42L), recommendationService, dialog);
		dialog.beginManualItem(42);
		var message = new TelegramOutgoingMessage(42, "Рецепт", List.of());
		when(recommendationService.beginProductSelection(42)).thenReturn(message);
		when(recommendationService.surprise(42)).thenReturn(message);
		when(recommendationService.nextProductRecommendation(42)).thenReturn(message);
		var update = action.startsWith("/")
				? new TelegramUpdate(1, 42, 42, action)
				: TelegramUpdate.callback(1, 42, 42, "cb", action);
		handlerWithDialog.handle(update);
		assertThat(dialog.awaitsManualInput(42)).isFalse();
	}

	@Test
	@DisplayName("Кнопка списка покупок открывает текущий список")
	void shoppingListCallbackShowsCurrentList() {
		var expectedMessage = new TelegramOutgoingMessage(
				42L,
				"Список покупок пока пуст",
				List.of(new TelegramButton("Вернуться в меню", "MENU")));
		when(shoppingListService.show(42L)).thenReturn(expectedMessage);

		var response = handler.handle(TelegramUpdate.callback(
				1006L,
				42L,
				42L,
				"callback-4",
				"SHOPPING_LIST"));

		assertThat(response).contains(expectedMessage);
		verify(recommendationService).cancelProductSelection(42L);
		verify(shoppingListService).show(42L);
	}

	@Test
	@DisplayName("Кнопка подбора запускает ввод продуктов")
	void productSelectionCallbackStartsProductInput() {
		var expectedMessage = new TelegramOutgoingMessage(
				42L,
				"Напиши продукты через запятую",
				List.of(new TelegramButton("Вернуться в меню", "MENU")));
		when(recommendationService.beginProductSelection(42L)).thenReturn(expectedMessage);

		var response = handler.handle(TelegramUpdate.callback(
				1004L,
				42L,
				42L,
				"callback-3",
				"SELECT_PRODUCTS"));

		assertThat(response).contains(expectedMessage);
		verify(recommendationService).beginProductSelection(42L);
	}

	@Test
	@DisplayName("Список продуктов передаётся в подбор, когда бот ожидает ввод")
	void productListIsPassedToRecommendation() {
		var expectedMessage = new TelegramOutgoingMessage(
				42L,
				"Подходящий рецепт",
				List.of(new TelegramButton("Изменить продукты", "CHANGE_PRODUCTS")));
		when(recommendationService.awaitsProductInput(42L)).thenReturn(true);
		when(recommendationService.recommendByProducts(42L, "картофель, чеснок, лук"))
				.thenReturn(expectedMessage);

		var response = handler.handle(new TelegramUpdate(
				1005L,
				42L,
				42L,
				"картофель, чеснок, лук"));

		assertThat(response).contains(expectedMessage);
		verify(recommendationService).recommendByProducts(
				42L,
				"картофель, чеснок, лук");
	}

	@Test
	@DisplayName("Кнопка SURPRISE запрашивает рекомендацию для текущего чата")
	void surpriseCallbackRequestsRecommendation() {
		var expectedMessage = new TelegramOutgoingMessage(
				42L,
				"Рекомендация",
				List.of(new TelegramButton("Удиви ещё раз", "SURPRISE")));
		when(recommendationService.surprise(42L)).thenReturn(expectedMessage);

		var response = handler.handle(TelegramUpdate.callback(
				1002L,
				42L,
				42L,
				"callback-1",
				"SURPRISE"));

		assertThat(response).contains(expectedMessage);
		verify(recommendationService).surprise(42L);
	}

	@Test
	@DisplayName("Сообщение пользователя вне списка доступа игнорируется")
	void unknownUserIsIgnored() {
		var response = handler.handle(TelegramUpdate.callback(
				1003L,
				99L,
				99L,
				"callback-2",
				"SURPRISE"));

		assertThat(response).isEmpty();
		verifyNoInteractions(recommendationService);
	}
}
