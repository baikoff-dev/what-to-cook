package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramUpdate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class TelegramUpdateHandler {

	private static final String WELCOME_TEXT = """
			Что приготовить?

			Я помогу выбрать блюдо из твоего каталога рецептов.
			""";

	private final Set<Long> allowedUserIds;
	private final TelegramRecommendationService recommendationService;
	private final TelegramShoppingListService shoppingListService;
	private final TelegramFoodDraftService foodDraftService;
	private final TelegramFoodBatchService foodBatchService;
	private final TelegramBatchNutritionService nutritionService;

	public TelegramUpdateHandler(
			Set<Long> allowedUserIds,
			TelegramRecommendationService recommendationService,
			TelegramShoppingListService shoppingListService) {
		this(allowedUserIds, recommendationService, shoppingListService, null);
	}

	public TelegramUpdateHandler(
			Set<Long> allowedUserIds,
			TelegramRecommendationService recommendationService,
			TelegramShoppingListService shoppingListService,
			TelegramFoodDraftService foodDraftService) {
		this(allowedUserIds, recommendationService, shoppingListService, foodDraftService, null);
	}

	public TelegramUpdateHandler(Set<Long> allowedUserIds, TelegramRecommendationService recommendationService,
			TelegramShoppingListService shoppingListService, TelegramFoodDraftService foodDraftService,
			TelegramFoodBatchService foodBatchService) {
		this(allowedUserIds, recommendationService, shoppingListService, foodDraftService, foodBatchService, null);
	}

	public TelegramUpdateHandler(Set<Long> allowedUserIds, TelegramRecommendationService recommendationService,
			TelegramShoppingListService shoppingListService, TelegramFoodDraftService foodDraftService,
			TelegramFoodBatchService foodBatchService, TelegramBatchNutritionService nutritionService) {
		this.allowedUserIds = Set.copyOf(allowedUserIds);
		this.recommendationService = recommendationService;
		this.shoppingListService = shoppingListService;
		this.foodDraftService = foodDraftService;
		this.foodBatchService = foodBatchService;
		this.nutritionService = nutritionService;
	}

	public Optional<TelegramOutgoingMessage> handle(TelegramUpdate update) {
		if (!allowedUserIds.contains(update.userId())) {
			return Optional.empty();
		}
		if (nutritionService != null) {
			if (nutritionService.supports(update.callbackData())) {
				cancelFoodDraft(update.chatId());
				recommendationService.cancelProductSelection(update.chatId());
				shoppingListService.cancelManualItem(update.chatId());
				return Optional.of(nutritionService.handle(update.userId(), update.chatId(), update.callbackData()));
			}
			if (update.callbackData() != null || isStartCommand(update.text()) || isShoppingCommand(update.text())) {
				nutritionService.cancel(update.chatId());
			}
		}
		if (foodDraftService != null) {
			if (TelegramFoodDraftService.REVIEW_CALLBACK.equals(update.callbackData())) {
				return Optional.of(foodDraftService.review(update.userId(), update.chatId()));
			}
			if (update.callbackData() != null && update.callbackData().startsWith(TelegramFoodDraftService.CONFIRM_PREFIX)) {
				return Optional.of(foodDraftService.confirm(update.userId(), update.chatId(), update.callbackData()));
			}
			if (TelegramFoodDraftService.BACK_CALLBACK.equals(update.callbackData())) {
				return Optional.of(foodDraftService.backToDraft(update.chatId()));
			}
			if (TelegramFoodDraftService.CLARIFY_CALLBACK.equals(update.callbackData())) {
				return Optional.of(foodDraftService.beginClarification(update.chatId()));
			}
			if (TelegramFoodDraftService.BEGIN_CALLBACK.equals(update.callbackData())) {
				recommendationService.cancelProductSelection(update.chatId());
				shoppingListService.cancelManualItem(update.chatId());
				return Optional.of(foodDraftService.begin(update.chatId()));
			}
			if (TelegramFoodDraftService.CANCEL_CALLBACK.equals(update.callbackData())) {
				foodDraftService.cancel(update.chatId());
				return Optional.of(startMessage(update.chatId()));
			}
			if (TelegramFoodDraftService.RETRY_CALLBACK.equals(update.callbackData())) {
				recommendationService.cancelProductSelection(update.chatId());
				shoppingListService.cancelManualItem(update.chatId());
				return foodDraftService.retry(update.chatId());
			}
		}
		if (foodBatchService != null && foodBatchService.supports(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(foodBatchService.handle(update.userId(), update.chatId(), update.callbackData()));
		}
		if (isStartCommand(update.text())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(startMessage(update.chatId()));
		}
		if (isShoppingCommand(update.text())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(shoppingListService.show(update.chatId()));
		}
		if (TelegramShoppingListService.SHOW_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(shoppingListService.show(update.chatId()));
		}
		if (TelegramShoppingListService.ADD_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			return Optional.of(shoppingListService.beginManualItem(update.chatId()));
		}
		if (shoppingListService.supportsUnitSelection(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			return Optional.of(shoppingListService.selectManualUnit(update.chatId(), update.callbackData()));
		}
		if (shoppingListService.supports(update.callbackData()) && update.messageId() != null) {
			cancelFoodDraft(update.chatId());
			return Optional.of(shoppingListService.toggle(
					update.chatId(),
					update.messageId(),
					update.callbackData()));
		}
		if (TelegramRecommendationService.SURPRISE_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(recommendationService.surprise(update.chatId()));
		}
		if (TelegramRecommendationService.SELECT_PRODUCTS_CALLBACK.equals(update.callbackData())
				|| TelegramRecommendationService.CHANGE_PRODUCTS_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(recommendationService.beginProductSelection(update.chatId()));
		}
		if (TelegramRecommendationService.NEXT_PRODUCT_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(recommendationService.nextProductRecommendation(update.chatId()));
		}
		if (TelegramRecommendationService.MENU_CALLBACK.equals(update.callbackData())) {
			cancelFoodDraft(update.chatId());
			recommendationService.cancelProductSelection(update.chatId());
			shoppingListService.cancelManualItem(update.chatId());
			return Optional.of(startMessage(update.chatId()));
		}
		if (nutritionService != null && nutritionService.isActive(update.chatId()) && update.text() != null) {
			return Optional.of(nutritionService.acceptText(update.userId(), update.chatId(), update.text()));
		}
		if (foodDraftService != null && foodDraftService.isActive(update.chatId()) && update.text() != null) {
			return foodDraftService.describe(update.chatId(), update.text());
		}
		if (shoppingListService.awaitsManualInput(update.chatId()) && update.text() != null) {
			return Optional.of(shoppingListService.acceptManualInput(update.chatId(), update.text()));
		}
		if (recommendationService.awaitsProductInput(update.chatId()) && hasText(update.text())) {
			return Optional.of(recommendationService.recommendByProducts(update.chatId(), update.text()));
		}
		return Optional.empty();
	}

	private TelegramOutgoingMessage startMessage(long chatId) {
		var buttons = new java.util.ArrayList<>(List.of(
				new TelegramButton("Удиви меня", TelegramRecommendationService.SURPRISE_CALLBACK),
				new TelegramButton("Подобрать по продуктам", TelegramRecommendationService.SELECT_PRODUCTS_CALLBACK),
				new TelegramButton("🛒 Список покупок", TelegramShoppingListService.SHOW_CALLBACK)));
		if (foodDraftService != null) {
			buttons.add(new TelegramButton("Описать приготовленное", TelegramFoodDraftService.BEGIN_CALLBACK));
		}
		if (foodBatchService != null) buttons.add(new TelegramButton("Мои партии", TelegramFoodBatchService.LIST_CALLBACK));
		return new TelegramOutgoingMessage(
				chatId,
				WELCOME_TEXT,
				buttons);
	}

	private void cancelFoodDraft(long chatId) {
		if (foodDraftService != null) foodDraftService.cancel(chatId);
	}

	private boolean hasText(String text) {
		return text != null && !text.isBlank();
	}

	private boolean isStartCommand(String text) {
		return isCommand(text, "/start");
	}

	private boolean isShoppingCommand(String text) {
		return isCommand(text, "/shopping");
	}

	private boolean isCommand(String text, String expectedCommand) {
		if (text == null || text.isBlank()) {
			return false;
		}
		var command = text.strip().split("\\s+", 2)[0];
		return command.equals(expectedCommand) || command.startsWith(expectedCommand + "@");
	}
}
