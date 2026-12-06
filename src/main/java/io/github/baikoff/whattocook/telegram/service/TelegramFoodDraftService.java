package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.food.service.FoodDraftClarificationQuestions;
import io.github.baikoff.whattocook.food.service.FoodDraftException;
import io.github.baikoff.whattocook.food.service.FoodDraftParser;
import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TelegramFoodDraftService implements AutoCloseable {
	public static final String BEGIN_CALLBACK = "FOOD_DRAFT_BEGIN";
	public static final String CANCEL_CALLBACK = "FOOD_DRAFT_CANCEL";
	public static final String RETRY_CALLBACK = "FOOD_DRAFT_RETRY";
	public static final String CLARIFY_CALLBACK = "FOOD_DRAFT_CLARIFY";
	public static final String REVIEW_CALLBACK = "FOOD_BATCH_REVIEW";
	public static final String CONFIRM_PREFIX = "FOOD_BATCH_CONFIRM:";
	public static final String BACK_CALLBACK = "FOOD_DRAFT_BACK";
	private static final Logger LOGGER = LoggerFactory.getLogger(TelegramFoodDraftService.class);
	private static final List<TelegramButton> CANCEL = List.of(new TelegramButton("Отмена", CANCEL_CALLBACK));
	private final FoodDraftParser parser;
	private final FoodBatchService batches;
	private final Consumer<TelegramOutgoingMessage> sender;
	private final TelegramFoodDraftFormatter formatter = new TelegramFoodDraftFormatter();
	private final FoodDraftClarificationQuestions questions = new FoodDraftClarificationQuestions();
	private final ThreadPoolExecutor executor;
	private final Map<Long, Session> sessions = new ConcurrentHashMap<>();
	private volatile boolean closed;

	public TelegramFoodDraftService(FoodDraftParser parser, Consumer<TelegramOutgoingMessage> sender) {
		this(parser, sender, null, defaultExecutor());
	}

	public TelegramFoodDraftService(FoodDraftParser parser, Consumer<TelegramOutgoingMessage> sender, FoodBatchService batches) {
		this(parser, sender, batches, defaultExecutor());
	}

	TelegramFoodDraftService(FoodDraftParser parser, Consumer<TelegramOutgoingMessage> sender, ThreadPoolExecutor executor) {
		this(parser, sender, null, executor);
	}

	TelegramFoodDraftService(FoodDraftParser parser, Consumer<TelegramOutgoingMessage> sender,
			FoodBatchService batches, ThreadPoolExecutor executor) {
		this.parser = parser;
		this.batches = batches;
		this.sender = sender;
		this.executor = executor;
	}

	private static ThreadPoolExecutor defaultExecutor() {
		return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1),
				Thread.ofPlatform().daemon(true).name("telegram-food-draft").factory());
	}

	public TelegramOutgoingMessage begin(long chatId) {
		cancel(chatId);
		if (closed) return message(chatId, "Помощник выключен. Попробуй позже.", List.of());
		sessions.put(chatId, new Session(chatId));
		return message(chatId, "Опиши, что ты приготовил: ингредиенты, примерные количества и способ приготовления.\n"
				+ "Неизвестные количества можно так и обозначить. Сначала получишь черновик без КБЖУ. "
				+ (batches == null ? "Ничего не сохраняется в базу." : "Сохранение — только после отдельной проверки и подтверждения."), CANCEL);
	}

	public boolean isActive(long chatId) {
		return sessions.containsKey(chatId);
	}

	public void cancel(long chatId) {
		var session = sessions.get(chatId);
		if (session == null) return;
		synchronized (session) {
			if (!sessions.remove(chatId, session)) return;
			if (session.job != null) {
				session.job.task.cancel(true);
				executor.remove(session.job.task);
			}
		}
	}

	public TelegramOutgoingMessage beginClarification(long chatId) {
		var session = sessions.get(chatId);
		if (session == null) return missingDraft(chatId);
		synchronized (session) {
			if (closed || sessions.get(chatId) != session) return missingDraft(chatId);
			if (session.job != null) return busy(chatId);
			if (session.draft == null) return missingDraft(chatId);
			session.awaitsClarification = true;
			session.pendingInput = null;
			session.review = null;
			var text = new StringBuilder("Уточним текущий состав. Подсказки по неполным данным:\n");
			var items = questions.questions(session.draft);
			for (int i = 0; i < items.size(); i++) text.append("\n").append(i + 1).append(") ").append(items.get(i));
			if (items.isEmpty()) text.append("\nЯвных пробелов не найдено. Что нужно исправить или дополнить?");
			text.append("\n\nОтветь одним сообщением. Если не помнишь — напиши «не знаю», не нужно угадывать. "
					+ "Можно исправить и другие данные. Остальное описание остаётся в контексте. "
					+ "Ничего не сохраняется в базу.");
			return message(chatId, text.toString(), List.of(new TelegramButton("Вернуться к черновику", BACK_CALLBACK),
					new TelegramButton("Отмена", CANCEL_CALLBACK)));
		}
	}

	public TelegramOutgoingMessage backToDraft(long chatId) {
		var session = sessions.get(chatId);
		if (session == null) return missingDraft(chatId);
		synchronized (session) {
			if (closed || sessions.get(chatId) != session || session.draft == null) return missingDraft(chatId);
			if (session.job != null) return busy(chatId);
			session.awaitsClarification = false;
			session.pendingInput = null;
			session.review = null;
			return message(chatId, formatter.format(session.draft), draftButtons());
		}
	}

	public TelegramOutgoingMessage review(long userId, long chatId) {
		if (userId != chatId || userId <= 0) return TelegramFoodBatchService.personalOnly(chatId);
		var session = sessions.get(chatId);
		if (batches == null || session == null) return missingDraft(chatId);
		synchronized (session) {
			if (closed || sessions.get(chatId) != session || session.draft == null) return missingDraft(chatId);
			if (session.job != null) return busy(chatId);
			if (session.awaitsClarification || session.pendingInput != null) {
				return message(chatId, "Сначала закончи уточнение или явно вернись к последнему успешному черновику.", List.of(
						new TelegramButton("Вернуться к черновику", BACK_CALLBACK), new TelegramButton("Отмена", CANCEL_CALLBACK)));
			}
			session.review = new Review(UUID.randomUUID(), session.draft, session.input);
			return message(chatId, formatter.review(session.review.draft()), List.of(
					new TelegramButton("Подтвердить сохранение", CONFIRM_PREFIX + session.review.id()),
					new TelegramButton("Уточнить состав", CLARIFY_CALLBACK), new TelegramButton("Отмена", CANCEL_CALLBACK)));
		}
	}

	public TelegramOutgoingMessage confirm(long userId, long chatId, String callback) {
		if (userId != chatId || userId <= 0) return TelegramFoodBatchService.personalOnly(chatId);
		if (batches == null || callback == null || !callback.startsWith(CONFIRM_PREFIX)) return expiredReview(chatId);
		UUID confirmationId;
		try {
			var token = callback.substring(CONFIRM_PREFIX.length());
			confirmationId = UUID.fromString(token);
			if (!confirmationId.toString().equals(token)) return expiredReview(chatId);
		} catch (IllegalArgumentException exception) { return expiredReview(chatId); }
		try {
			var session = sessions.get(chatId);
			if (session == null) return batches.findByConfirmation(userId, confirmationId)
					.map(batch -> saved(chatId, batch)).orElseGet(() -> expiredReview(chatId));
			synchronized (session) {
				var existing = batches.findByConfirmation(userId, confirmationId);
				if (existing.isPresent()) return saved(chatId, existing.orElseThrow());
				if (closed || sessions.get(chatId) != session || session.job != null || session.awaitsClarification
						|| session.pendingInput != null || session.review == null || !session.review.id().equals(confirmationId)) {
					return expiredReview(chatId);
				}
				var review = session.review;
				var batch = batches.save(userId, chatId, review.id(), review.draft(), review.source());
				sessions.remove(chatId, session);
				return saved(chatId, batch);
			}
		} catch (RuntimeException exception) {
			LOGGER.warn("Не удалось подтвердить или сохранить партию ({})", exception.getClass().getSimpleName());
			return message(chatId, "Не удалось подтвердить сохранение в базе. Черновик не удалён, если диалог ещё активен. "
					+ "Можно безопасно повторить подтверждение: дубликат не создастся.", List.of(
							new TelegramButton("Повторить сохранение", callback), new TelegramButton("Уточнить состав", CLARIFY_CALLBACK),
							new TelegramButton("Отмена", CANCEL_CALLBACK)));
		}
	}

	private TelegramOutgoingMessage saved(long chatId, FoodBatchDetails batch) {
		return message(chatId, "Партия №" + batch.id() + " сохранена: " + batch.draft().dish()
				+ ".\nСохранён проверенный снимок без нового ИИ-разбора. КБЖУ пока не рассчитывается.", List.of(
						new TelegramButton("Мои партии", TelegramFoodBatchService.LIST_CALLBACK),
						new TelegramButton("Описать приготовленное", BEGIN_CALLBACK),
						new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK)));
	}

	private TelegramOutgoingMessage expiredReview(long chatId) {
		return message(chatId, "Подтверждение устарело или недоступно. Ничего нового не сохранено. "
				+ "Открой проверку актуального черновика заново.", List.of(
						new TelegramButton("Проверить и сохранить", REVIEW_CALLBACK),
						new TelegramButton("Мои партии", TelegramFoodBatchService.LIST_CALLBACK),
						new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK)));
	}

	public Optional<TelegramOutgoingMessage> describe(long chatId, String description) {
		var session = sessions.get(chatId);
		if (session == null) return Optional.empty();
		synchronized (session) {
			if (closed || sessions.get(chatId) != session) return Optional.empty();
			if (session.job != null) return Optional.of(busy(chatId));
			if (description == null || description.isBlank() || description.length() > FoodDraftInput.MAX_LENGTH) {
				return Optional.of(message(chatId, "Напиши описание или уточнение длиной от 1 до 8000 символов.", CANCEL));
			}
			if (session.draft != null && !session.awaitsClarification) return Optional.of(readyHint(chatId));
			FoodDraftInput input;
			try {
				input = session.awaitsClarification ? session.input.clarify(description) : FoodDraftInput.initial(description);
			} catch (IllegalArgumentException exception) {
				return Optional.of(message(chatId, "Описание и уточнения вместе не должны превышать 8000 символов. "
						+ "Сократи уточнение или начни заново с более коротким описанием.", draftButtons()));
			}
			return submit(session, input);
		}
	}

	public Optional<TelegramOutgoingMessage> retry(long chatId) {
		var session = sessions.get(chatId);
		if (session == null) return Optional.of(begin(chatId));
		synchronized (session) {
			if (closed || sessions.get(chatId) != session) return Optional.empty();
			if (session.job != null) return Optional.of(busy(chatId));
			if (session.pendingInput != null) return submit(session, session.pendingInput);
			if (session.draft != null) return Optional.of(readyHint(chatId));
		}
		return Optional.of(begin(chatId));
	}

	/** Вызывается под блокировкой сессии, в том числе при повторе неудачного уточнения. */
	private Optional<TelegramOutgoingMessage> submit(Session session, FoodDraftInput input) {
		session.review = null;
		session.pendingInput = input;
		var job = new Job();
		job.task = new FutureTask<>(() -> {
			job.acknowledged.await();
			if (!Thread.currentThread().isInterrupted()) process(session, job, input);
			return null;
		});
		session.job = job;
		try {
			executor.execute(job.task);
		} catch (RejectedExecutionException exception) {
			session.job = null;
			return Optional.of(message(session.chatId, "Локальная модель занята, очередь заполнена. Попробуй чуть позже.", retryButtons()));
		}
		try {
			sender.accept(message(session.chatId, "Разбираю описание и уточнения… Если передумаешь, нажми «Отмена».", CANCEL));
		} catch (RuntimeException exception) {
			job.task.cancel(true);
			executor.remove(job.task);
			session.job = null;
			throw exception;
		} finally {
			job.acknowledged.countDown();
		}
		return Optional.empty();
	}

	private void process(Session session, Job job, FoodDraftInput input) {
		TelegramOutgoingMessage response;
		FoodDraft draft = null;
		try {
			var parsed = parser.parse(input.sourceText());
			response = message(session.chatId, formatter.format(parsed), draftButtons());
			draft = parsed;
		} catch (FoodDraftException exception) {
			var text = exception.reason() == FoodDraftException.Reason.UNAVAILABLE
					? "Не удалось получить ответ от Ollama. Проверь, что она запущена и выбранная модель скачана."
					: "Не удалось надёжно разобрать ответ модели. Непроверенные данные не показываю.";
			response = message(session.chatId, text + "\nОписание и уточнения остались в памяти, можно повторить разбор. "
					+ "Ничего не сохранено в базу.", retryButtons());
		} catch (RuntimeException exception) {
			LOGGER.warn("Ошибка разбора еды ({})", exception.getClass().getSimpleName());
			response = message(session.chatId, "Не удалось разобрать описание. Попробуй ещё раз. Ничего не сохранено в базу.", retryButtons());
		}
		synchronized (session) {
			if (closed || sessions.get(session.chatId) != session || session.job != job || Thread.currentThread().isInterrupted()) return;
			try {
				sender.accept(response);
				if (draft != null) {
					session.draft = draft;
					session.input = input;
					session.pendingInput = null;
					session.awaitsClarification = false;
				}
			} catch (RuntimeException exception) {
				LOGGER.warn("Не удалось доставить черновик еды ({})", exception.getClass().getSimpleName());
			} finally {
				session.job = null;
			}
		}
	}

	private TelegramOutgoingMessage readyHint(long chatId) {
		return message(chatId, "Черновик уже показан. Уточнения можно внести через «Уточнить состав», "
				+ "новое блюдо — через «Описать заново».", draftButtons());
	}

	private TelegramOutgoingMessage missingDraft(long chatId) {
		return message(chatId, "Черновик недоступен. Сначала опиши приготовленное заново.", List.of(
				new TelegramButton("Описать заново", BEGIN_CALLBACK),
				new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK)));
	}

	private TelegramOutgoingMessage busy(long chatId) {
		return message(chatId, "Разбор уже идёт. Дождись ответа или нажми «Отмена».", CANCEL);
	}

	private List<TelegramButton> draftButtons() {
		var buttons = new java.util.ArrayList<>(List.of(new TelegramButton("Уточнить состав", CLARIFY_CALLBACK),
				new TelegramButton("Описать заново", BEGIN_CALLBACK),
				new TelegramButton("Вернуться в меню", TelegramRecommendationService.MENU_CALLBACK)));
		if (batches != null) buttons.addFirst(new TelegramButton("Проверить и сохранить", REVIEW_CALLBACK));
		return List.copyOf(buttons);
	}

	private List<TelegramButton> retryButtons() {
		return List.of(new TelegramButton("Повторить разбор", RETRY_CALLBACK), new TelegramButton("Отмена", CANCEL_CALLBACK));
	}

	private TelegramOutgoingMessage message(long chatId, String text, List<TelegramButton> buttons) {
		return TelegramOutgoingMessage.stacked(chatId, text, buttons);
	}

	@Override
	public void close() {
		closed = true;
		List.copyOf(sessions.keySet()).forEach(this::cancel);
		executor.shutdownNow();
	}

	private static final class Session {
		private final long chatId;
		private FoodDraftInput input;
		private FoodDraftInput pendingInput;
		private FoodDraft draft;
		private Job job;
		private boolean awaitsClarification;
		private Review review;
		private Session(long chatId) { this.chatId = chatId; }
	}

	private record Review(UUID id, FoodDraft draft, FoodDraftInput source) {}

	private static final class Job {
		private final CountDownLatch acknowledged = new CountDownLatch(1);
		private FutureTask<Void> task;
	}
}
