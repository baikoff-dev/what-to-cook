package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.nutrition.service.BatchNutritionService;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TelegramFoodBatchService {
	public static final String LIST_CALLBACK = "FOOD_BATCH_LIST";
	public static final String PAGE_PREFIX = "FOOD_BATCH_LIST:";
	public static final String DETAILS_PREFIX = "FOOD_BATCH_DETAILS:";
	private static final Logger LOGGER = LoggerFactory.getLogger(TelegramFoodBatchService.class);
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.forLanguageTag("ru"))
			.withZone(ZoneId.of("Europe/Moscow"));
	private final FoodBatchService batches;
	private final BatchNutritionService nutrition;
	private final TelegramFoodDraftFormatter formatter = new TelegramFoodDraftFormatter();

	public TelegramFoodBatchService(FoodBatchService batches) { this(batches, null); }
	public TelegramFoodBatchService(FoodBatchService batches, BatchNutritionService nutrition) {
		this.batches = batches;
		this.nutrition = nutrition;
	}

	public boolean supports(String callback) {
		return callback != null && (LIST_CALLBACK.equals(callback) || callback.startsWith(PAGE_PREFIX) || callback.startsWith(DETAILS_PREFIX));
	}

	public TelegramOutgoingMessage handle(long userId, long chatId, String callback) {
		if (userId != chatId || userId <= 0) return personalOnly(chatId);
		try {
			if (LIST_CALLBACK.equals(callback)) return list(userId, chatId, null);
			if (callback != null && callback.startsWith(PAGE_PREFIX)) return list(userId, chatId, positiveId(callback, PAGE_PREFIX));
			if (callback != null && callback.startsWith(DETAILS_PREFIX)) {
				var batch = batches.findById(userId, positiveId(callback, DETAILS_PREFIX));
				if (batch.isEmpty()) return message(chatId, "Партия не найдена или недоступна.", navigation());
				var value = batch.orElseThrow();
				var buttons = new ArrayList<TelegramButton>();
				if (nutrition != null) {
					buttons.add(new TelegramButton("Рассчитать КБЖУ", TelegramBatchNutritionService.BEGIN_PREFIX + value.id()));
					if (nutrition.latest(userId, value.id()).isPresent()) {
						buttons.add(new TelegramButton("Посмотреть расчёт", TelegramBatchNutritionService.VIEW_PREFIX + value.id()));
					}
				}
				buttons.addAll(navigation());
				return message(chatId, formatter.contents("Сохранённая партия №" + value.id(), value.draft())
						+ "\n\nДата записи (Москва): " + DATE.format(value.savedAt())
						+ "\nЭто дата сохранения, не установленная дата приготовления."
						+ (nutrition == null ? " КБЖУ пока не рассчитывается." : " Расчёт пищевой ценности доступен отдельным действием.")
						+ "\n\nТвоё исходное описание и уточнения:\n" + value.source().sourceText(), buttons);
			}
			return message(chatId, "Кнопка партии недействительна. Открой список заново.", navigation());
		} catch (IllegalArgumentException exception) {
			return message(chatId, "Кнопка партии недействительна. Открой список заново.", navigation());
		} catch (RuntimeException exception) {
			LOGGER.warn("Не удалось прочитать партии ({})", exception.getClass().getSimpleName());
			return message(chatId, "Не удалось загрузить партии. Попробуй открыть список ещё раз.", navigation());
		}
	}

	public static TelegramOutgoingMessage personalOnly(long chatId) {
		return TelegramOutgoingMessage.stacked(chatId,
				"Личные партии доступны только в личном чате с ботом. Открой бота напрямую.", List.of());
	}

	private TelegramOutgoingMessage list(long userId, long chatId, Long beforeId) {
		var page = batches.list(userId, beforeId);
		var buttons = new ArrayList<TelegramButton>();
		for (var batch : page.batches()) {
			buttons.add(new TelegramButton(batch.dish() + " · " + DATE.format(batch.savedAt()), DETAILS_PREFIX + batch.id()));
		}
		if (page.nextBeforeId() != null) buttons.add(new TelegramButton("Более ранние партии", PAGE_PREFIX + page.nextBeforeId()));
		if (beforeId != null) buttons.add(new TelegramButton("К последним партиям", LIST_CALLBACK));
		buttons.add(new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK));
		return message(chatId, page.batches().isEmpty()
				? "Мои партии\n\nНа этой странице пока нет сохранённых партий."
				: "Мои партии\n\nВыбери сохранённое блюдо. На странице: " + page.batches().size() + ". Даты записи указаны по Москве.", buttons);
	}

	private long positiveId(String callback, String prefix) {
		var value = callback.substring(prefix.length());
		if (!value.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException("Некорректный ID партии");
		return Long.parseLong(value);
	}

	private List<TelegramButton> navigation() {
		return List.of(new TelegramButton("Мои партии", LIST_CALLBACK),
				new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK));
	}

	private TelegramOutgoingMessage message(long chatId, String text, List<TelegramButton> buttons) {
		return TelegramOutgoingMessage.stacked(chatId, text, buttons);
	}
}
