package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.nutrition.catalog.NutritionCatalog;
import io.github.baikoff.whattocook.nutrition.model.ConfirmedMass;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import io.github.baikoff.whattocook.nutrition.service.BatchNutritionService;
import io.github.baikoff.whattocook.nutrition.service.GramMassParser;
import io.github.baikoff.whattocook.nutrition.service.NutritionCalculator;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Только Telegram-диалог; данные и арифметика находятся в отдельном модуле nutrition. */
public class TelegramBatchNutritionService {
	public static final String BEGIN_PREFIX = "NUT_BEGIN:";
	public static final String VIEW_PREFIX = "NUT_VIEW:";
	private static final String PICK = "NUT_PICK";
	private static final String SKIP = "NUT_SKIP";
	private static final String MASS = "NUT_MASS";
	private static final String PRODUCT = "NUT_PRODUCT";
	private static final String SAVE = "NUT_SAVE";
	private static final String UNKNOWN = "NUT_UNKNOWN";
	private static final Duration TTL = Duration.ofMinutes(30);
	private static final Logger LOGGER = LoggerFactory.getLogger(TelegramBatchNutritionService.class);
	private final FoodBatchService batches;
	private final BatchNutritionService calculations;
	private final NutritionCatalog catalog;
	private final NutritionCalculator calculator;
	private final TelegramNutritionFormatter formatter = new TelegramNutritionFormatter();
	private final Map<Long, Session> sessions = new HashMap<>();

	public TelegramBatchNutritionService(FoodBatchService batches, BatchNutritionService calculations,
			NutritionCatalog catalog, NutritionCalculator calculator) {
		this.batches = batches;
		this.calculations = calculations;
		this.catalog = catalog;
		this.calculator = calculator;
	}

	public boolean supports(String callback) { return callback != null && callback.startsWith("NUT_"); }
	public synchronized void cancel(long chatId) { sessions.remove(chatId); }
	public synchronized boolean isActive(long chatId) { expire(); return sessions.containsKey(chatId); }

	public synchronized TelegramOutgoingMessage handle(long userId, long chatId, String callback) {
		if (userId != chatId || userId <= 0) return TelegramFoodBatchService.personalOnly(chatId);
		expire();
		try {
			if (callback.startsWith(BEGIN_PREFIX)) return begin(userId, chatId, positiveId(callback.substring(BEGIN_PREFIX.length())));
			if (callback.startsWith(VIEW_PREFIX)) return view(userId, chatId, positiveId(callback.substring(VIEW_PREFIX.length())));
			var parts = callback.split(":", -1);
			var session = sessions.get(chatId);
			if (session == null || parts.length < 2 || !session.token.equals(parts[1])) return expired(chatId);
			session.touched = Instant.now();
			if (PICK.equals(parts[0]) && parts.length == 3 && session.phase == Phase.PRODUCT) {
				int index = index(parts[2], session.candidates.size());
				var old = session.rows.get(session.cursor);
				session.rows.set(session.cursor, new NutritionIngredient(old.index(), old.name(), session.candidates.get(index), old.mass()));
				return massPrompt(chatId, session);
			}
			if (SKIP.equals(parts[0]) && parts.length == 2 && session.phase == Phase.PRODUCT) {
				var old = session.rows.get(session.cursor);
				session.rows.set(session.cursor, new NutritionIngredient(old.index(), old.name(), null, ConfirmedMass.unknown()));
				return advance(chatId, session);
			}
			if (UNKNOWN.equals(parts[0]) && parts.length == 2 && session.phase == Phase.MASS) return acceptMass(chatId, session, "не знаю");
			if ((MASS.equals(parts[0]) || PRODUCT.equals(parts[0])) && parts.length == 3 && session.phase == Phase.PREVIEW) {
				session.cursor = index(parts[2], session.rows.size());
				session.editing = true;
				return MASS.equals(parts[0]) && session.rows.get(session.cursor).product() != null
						? massPrompt(chatId, session) : productPrompt(chatId, session);
			}
			if (SAVE.equals(parts[0]) && parts.length == 2 && session.phase == Phase.PREVIEW) {
				calculations.save(userId, session.batch.id(), session.confirmation, List.copyOf(session.rows));
				return message(chatId, "Расчёт сохранён отдельно от состава партии. Повторное нажатие не создаёт дубликат.",
						List.of(new TelegramButton("Посмотреть расчёт", VIEW_PREFIX + session.batch.id()), back(session.batch.id())));
			}
			return expired(chatId);
		} catch (IllegalArgumentException exception) {
			return message(chatId, "Кнопка недействительна или партия недоступна. Открой партию заново.", navigation());
		} catch (RuntimeException exception) {
			LOGGER.warn("Не удалось обработать расчёт КБЖУ ({})", exception.getClass().getSimpleName());
			var session = sessions.get(chatId);
			return message(chatId, "Не удалось прочитать или сохранить расчёт. Попробуй ещё раз; текущие данные диалога не удалены.",
					session != null && session.phase == Phase.PREVIEW ? previewButtons(session, false) : navigation());
		}
	}

	public synchronized TelegramOutgoingMessage acceptText(long userId, long chatId, String text) {
		if (userId != chatId || userId <= 0) return TelegramFoodBatchService.personalOnly(chatId);
		expire();
		var session = sessions.get(chatId);
		if (session == null) return expired(chatId);
		session.touched = Instant.now();
		if (session.phase == Phase.MASS) {
			try { return acceptMass(chatId, session, text); }
			catch (IllegalArgumentException exception) { return message(chatId, exception.getMessage(), massButtons(session)); }
		}
		if (session.phase == Phase.PRODUCT) {
			session.candidates = catalog.search(text);
			session.renew();
			var buttons = new ArrayList<TelegramButton>();
			for (int i = 0; i < session.candidates.size(); i++) {
				var product = session.candidates.get(i);
				buttons.add(new TelegramButton(product.nameRu() + " · " + product.state().label(), action(PICK, session, i)));
			}
			buttons.add(new TelegramButton("Нет подходящего продукта — пропустить", action(SKIP, session)));
			buttons.add(back(session.batch.id()));
			return message(chatId, session.candidates.isEmpty()
					? "Подходящий продукт не найден. Попробуй короткое название или пропусти ингредиент: он останется неучтённым."
					: "Выбери продукт из справочника для «" + session.rows.get(session.cursor).name()
							+ "». Проверь состояние, часть продукта и способ обработки; похожее название не гарантирует совпадения.", buttons);
		}
		return message(chatId, "Чтобы изменить расчёт, выбери ингредиент кнопкой. Сохранение выполняется отдельно.", previewButtons(session, false));
	}

	private TelegramOutgoingMessage begin(long userId, long chatId, long batchId) {
		var batch = batches.findById(userId, batchId).orElseThrow(() -> new IllegalArgumentException("Партия недоступна"));
		var rows = new ArrayList<NutritionIngredient>();
		for (int i = 0; i < batch.draft().ingredients().size(); i++) {
			rows.add(new NutritionIngredient(i, batch.draft().ingredients().get(i).name(), null, ConfirmedMass.unknown()));
		}
		var session = new Session(batch, rows);
		put(chatId, session);
		return productPrompt(chatId, session);
	}

	private TelegramOutgoingMessage view(long userId, long chatId, long batchId) {
		var batch = batches.findById(userId, batchId).orElseThrow(() -> new IllegalArgumentException("Партия недоступна"));
		var saved = calculations.latest(userId, batchId);
		if (saved.isEmpty()) return message(chatId, "У этой партии пока нет сохранённого расчёта.",
				List.of(new TelegramButton("Рассчитать КБЖУ", BEGIN_PREFIX + batchId), back(batchId)));
		var session = new Session(batch, saved.orElseThrow().snapshot().ingredients());
		session.phase = Phase.PREVIEW;
		put(chatId, session);
		return message(chatId, formatter.calculation(saved.orElseThrow().snapshot(), true), previewButtons(session, true));
	}

	private TelegramOutgoingMessage productPrompt(long chatId, Session session) {
		session.phase = Phase.PRODUCT;
		session.candidates = List.of();
		session.renew();
		var original = session.batch.draft().ingredients().get(session.cursor);
		return message(chatId, "Ингредиент " + (session.cursor + 1) + " из " + session.rows.size() + ": " + original.name()
				+ "\nВ описании: " + (original.reportedQuantity() == null ? "количество неизвестно" : original.reportedQuantity())
				+ "\nНапиши короткое название продукта для поиска в локальном справочнике. "
				+ "Подтверди подходящий профиль сам; готовый и сырой продукт не взаимозаменяемы. "
				+ "Исходное количество автоматически не переносится. Справочник: " + catalog.version(),
				List.of(new TelegramButton("Нет подходящего продукта — пропустить", action(SKIP, session)), back(session.batch.id())));
	}

	private TelegramOutgoingMessage massPrompt(long chatId, Session session) {
		session.phase = Phase.MASS;
		session.renew();
		var row = session.rows.get(session.cursor);
		return message(chatId, formatter.product(row.product()) + "\n\nПодтверди массу съедобной части для «" + row.name()
				+ "» в состоянии выбранного продукта: например, 100 г или примерно 200 г. "
				+ "Не включай кости и упаковку. Если количество неизвестно — напиши «не знаю». "
				+ "Явные 0 г означают, что продукт не добавлялся; неизвестное количество нулём не заменяй.", massButtons(session));
	}

	private TelegramOutgoingMessage acceptMass(long chatId, Session session, String text) {
		var mass = GramMassParser.parse(text);
		var row = session.rows.get(session.cursor);
		session.rows.set(session.cursor, new NutritionIngredient(row.index(), row.name(), row.product(), mass));
		return advance(chatId, session);
	}

	private TelegramOutgoingMessage advance(long chatId, Session session) {
		if (!session.editing && ++session.cursor < session.rows.size()) return productPrompt(chatId, session);
		session.phase = Phase.PREVIEW;
		session.editing = false;
		session.renew();
		session.confirmation = UUID.randomUUID();
		return message(chatId, formatter.calculation(calculator.calculate(session.batch.id(), session.batch.draft().dish(), session.rows), false),
				previewButtons(session, false));
	}

	private List<TelegramButton> previewButtons(Session session, boolean saved) {
		var buttons = new ArrayList<TelegramButton>();
		if (!saved) buttons.add(new TelegramButton("Сохранить расчёт", action(SAVE, session)));
		for (var row : session.rows) {
			buttons.add(new TelegramButton("Масса: " + shortName(row.name()), action(MASS, session, row.index())));
			buttons.add(new TelegramButton("Продукт: " + shortName(row.name()), action(PRODUCT, session, row.index())));
		}
		buttons.add(back(session.batch.id()));
		return buttons;
	}

	private List<TelegramButton> massButtons(Session session) {
		return List.of(new TelegramButton("Масса неизвестна", action(UNKNOWN, session)), back(session.batch.id()));
	}
	private void expire() { sessions.values().removeIf(session -> session.touched.plus(TTL).isBefore(Instant.now())); }
	private void put(long chatId, Session session) {
		if (sessions.size() >= 1000 && !sessions.containsKey(chatId)) throw new IllegalStateException("Слишком много диалогов расчёта");
		sessions.put(chatId, session);
	}
	private String shortName(String name) { return name.length() <= 60 ? name : name.substring(0, 57) + "…"; }
	private String action(String action, Session session) { return action + ":" + session.token; }
	private String action(String action, Session session, int index) { return action(action, session) + ":" + index; }
	private TelegramButton back(long batchId) { return new TelegramButton("К партии", TelegramFoodBatchService.DETAILS_PREFIX + batchId); }
	private List<TelegramButton> navigation() { return List.of(new TelegramButton("Мои партии", TelegramFoodBatchService.LIST_CALLBACK)); }
	private TelegramOutgoingMessage expired(long chatId) { return message(chatId, "Кнопка расчёта устарела. Используй последний экран или открой партию заново.", navigation()); }
	private TelegramOutgoingMessage message(long chatId, String text, List<TelegramButton> buttons) { return TelegramOutgoingMessage.stacked(chatId, text, buttons); }
	private long positiveId(String text) {
		if (!text.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException("Некорректный ID");
		return Long.parseLong(text);
	}
	private int index(String text, int limit) {
		if (!text.matches("[0-9]{1,2}")) throw new IllegalArgumentException("Некорректный ингредиент");
		int index = Integer.parseInt(text);
		if (index >= limit) throw new IllegalArgumentException("Некорректный ингредиент");
		return index;
	}
	private enum Phase { PRODUCT, MASS, PREVIEW }
	private static final class Session {
		final FoodBatchDetails batch;
		final List<NutritionIngredient> rows;
		int cursor;
		boolean editing;
		Phase phase = Phase.PRODUCT;
		List<NutritionProduct> candidates = List.of();
		String token;
		UUID confirmation = UUID.randomUUID();
		Instant touched = Instant.now();
		Session(FoodBatchDetails batch, List<NutritionIngredient> rows) {
			this.batch = batch; this.rows = new ArrayList<>(rows); renew();
		}
		void renew() { token = UUID.randomUUID().toString().replace("-", ""); }
	}
}
