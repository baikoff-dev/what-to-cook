package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.shopping.service.ShoppingListItemNotFoundException;
import io.github.baikoff.whattocook.shopping.service.model.ShoppingListEntry;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class TelegramShoppingListService {
	static final String SHOW_CALLBACK = "SHOPPING_LIST";
	static final String TOGGLE_CALLBACK_PREFIX = "SHOPPING_TOGGLE:";
	static final String ADD_CALLBACK = "SHOPPING_ADD";
	static final String UNIT_CALLBACK_PREFIX = "SHOPPING_UNIT:";

	private static final TelegramButton MENU_BUTTON =
			new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK);
	private static final TelegramButton CANCEL_BUTTON =
			new TelegramButton("Отмена", TelegramRecommendationService.MENU_CALLBACK);

	private final ShoppingListService shoppingListService;
	private final Map<Long, ManualItemSession> manualSessions = new ConcurrentHashMap<>();

	public TelegramShoppingListService(ShoppingListService shoppingListService) {
		this.shoppingListService = shoppingListService;
	}

	public TelegramOutgoingMessage show(long chatId) {
		var items = shoppingListService.getList();
		return TelegramOutgoingMessage.stacked(
				chatId,
				formatList(items),
				buttons(items));
	}

	public TelegramOutgoingMessage beginManualItem(long chatId) {
		manualSessions.put(chatId, new ManualItemSession(null, null));
		return prompt(chatId, "Какой продукт добавить? Напиши название (до 150 символов).");
	}

	public void cancelManualItem(long chatId) {
		manualSessions.remove(chatId);
	}

	public boolean awaitsManualInput(long chatId) {
		return manualSessions.containsKey(chatId);
	}

	public TelegramOutgoingMessage acceptManualInput(long chatId, String text) {
		var session = manualSessions.get(chatId);
		if (session == null) {
			return show(chatId);
		}
		if (session.ingredientName() == null) {
			var name = text.strip();
			if (name.isBlank() || name.length() > 150) {
				return prompt(chatId, "Укажи название продукта длиной от 1 до 150 символов.");
			}
			manualSessions.put(chatId, new ManualItemSession(name, null));
			return prompt(chatId, "Сколько нужно: " + name + "?\nНапиши число, например 2 или 1,5.");
		}
		if (session.amount() != null) {
			return unitPrompt(chatId, session);
		}
		var value = text.strip().replace(',', '.');
		if (!value.matches("\\d{1,7}(\\.\\d{1,3})?") || new BigDecimal(value).signum() <= 0) {
			return prompt(chatId, "Укажи количество больше нуля: до 7 цифр и до 3 знаков после запятой.");
		}
		var withAmount = new ManualItemSession(session.ingredientName(), new BigDecimal(value));
		manualSessions.put(chatId, withAmount);
		return unitPrompt(chatId, withAmount);
	}

	public boolean supportsUnitSelection(String callbackData) {
		return callbackData != null && callbackData.startsWith(UNIT_CALLBACK_PREFIX);
	}

	public TelegramOutgoingMessage selectManualUnit(long chatId, String callbackData) {
		var session = manualSessions.get(chatId);
		if (session == null || session.amount() == null) {
			return prompt(chatId, "Эта кнопка больше не активна. Открой список покупок и начни добавление заново.");
		}
		MeasurementUnit unit;
		try {
			unit = MeasurementUnit.valueOf(callbackData.substring(UNIT_CALLBACK_PREFIX.length()));
		} catch (IllegalArgumentException exception) {
			return unitPrompt(chatId, session);
		}
		List<ShoppingListEntry> items;
		try {
			items = shoppingListService.addManualItem(session.ingredientName(), session.amount(), unit);
		} catch (IllegalArgumentException exception) {
			manualSessions.put(chatId, new ManualItemSession(session.ingredientName(), null));
			return prompt(chatId, exception.getMessage() + "\nВведи другое количество или нажми «Отмена».");
		}
		manualSessions.remove(chatId);
		return TelegramOutgoingMessage.stacked(chatId, "Продукт добавлен.\n\n" + formatList(items), buttons(items));
	}

	private TelegramOutgoingMessage prompt(long chatId, String text) {
		return TelegramOutgoingMessage.stacked(chatId, text, List.of(CANCEL_BUTTON));
	}

	private TelegramOutgoingMessage unitPrompt(long chatId, ManualItemSession session) {
		var buttons = new java.util.ArrayList<>(Arrays.stream(MeasurementUnit.values())
				.map(unit -> new TelegramButton(unit.getDisplayName(), UNIT_CALLBACK_PREFIX + unit.name()))
				.toList());
		buttons.add(CANCEL_BUTTON);
		return TelegramOutgoingMessage.stacked(chatId,
				session.ingredientName() + " — " + session.amount().stripTrailingZeros().toPlainString()
						+ "\nВыбери единицу измерения:", buttons);
	}

	public boolean supports(String callbackData) {
		return callbackData != null && callbackData.startsWith(TOGGLE_CALLBACK_PREFIX);
	}

	public TelegramOutgoingMessage toggle(long chatId, long messageId, String callbackData) {
		var itemId = parseItemId(callbackData);
		var items = shoppingListService.getList();
		var item = items.stream()
				.filter(entry -> entry.id().equals(itemId))
				.findFirst();
		if (item.isPresent()) {
			try {
				items = shoppingListService.updatePurchased(itemId, !item.get().purchased());
			} catch (ShoppingListItemNotFoundException exception) {
				items = shoppingListService.getList();
			}
		}
		return TelegramOutgoingMessage.editStacked(
				chatId,
				messageId,
				formatList(items),
				buttons(items));
	}

	private long parseItemId(String callbackData) {
		try {
			return Long.parseLong(callbackData.substring(TOGGLE_CALLBACK_PREFIX.length()));
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException("Некорректная Telegram-кнопка списка покупок", exception);
		}
	}

	private List<TelegramButton> buttons(List<ShoppingListEntry> items) {
		var buttons = new java.util.ArrayList<TelegramButton>();
		items.forEach(item -> buttons.add(new TelegramButton(
				(item.purchased() ? "✅ " : "☐ ") + item.ingredientName(),
				TOGGLE_CALLBACK_PREFIX + item.id())));
		buttons.add(new TelegramButton("Добавить продукт", ADD_CALLBACK));
		buttons.add(MENU_BUTTON);
		return List.copyOf(buttons);
	}

	private String formatList(List<ShoppingListEntry> items) {
		if (items.isEmpty()) {
			return """
					🛒 Список покупок пока пуст.

					Добавь продукты из карточки рецепта или нажми «Добавить продукт» для ручного ввода.
					""";
		}
		var remaining = items.stream()
				.filter(item -> !item.purchased())
				.count();
		var text = new StringBuilder()
				.append("🛒 Список покупок\n\n")
				.append("Осталось ")
				.append(remaining)
				.append(" из ")
				.append(items.size());
		for (var item : items) {
			text.append("\n")
					.append(item.purchased() ? "✅ " : "☐ ")
					.append(item.ingredientName())
					.append(" — ")
					.append(item.amount().stripTrailingZeros().toPlainString())
					.append(" ")
					.append(item.unit().getDisplayName());
		}
		return text.toString();
	}

	private record ManualItemSession(String ingredientName, BigDecimal amount) {
	}
}
