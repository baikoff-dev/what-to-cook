package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.food.service.FoodDraftException;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TelegramFoodClarificationServiceTest {
	private static final FoodDraft DRAFT = new FoodDraft("Суп", List.of(
			new FoodDraft.Ingredient("Капуста", null, List.of())), null, null, List.of());

	@Test
	@DisplayName("Каждый раз передаются исходный текст и все успешные уточнения в порядке добавления")
	void repeatedClarificationsPreserveSourceHistory() throws Exception {
		var inputs = new CopyOnWriteArrayList<String>();
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		try (var service = new TelegramFoodDraftService(text -> { inputs.add(text); return DRAFT; }, messages::add)) {
			start(service, messages, 42, "  Примерно 1.5 кг мяса\n ");
			assertThat(service.beginClarification(42).text()).contains("Капуста", "не знаю");
			service.describe(42, "Капусты не знаю");
			nextDraft(messages);
			service.beginClarification(42);
			service.describe(42, "Соуса две ложки");
			nextDraft(messages);
			assertThat(inputs).hasSize(3);
			assertThat(inputs.get(0)).isEqualTo("  Примерно 1.5 кг мяса\n ");
			assertThat(inputs.get(2)).contains("  Примерно 1.5 кг мяса\n ", "Уточнение пользователя 1:\nКапусты не знаю",
					"Уточнение пользователя 2:\nСоуса две ложки").doesNotContain("Предварительный разбор ИИ");
		}
	}

	@Test
	@DisplayName("Повтор после ошибки не теряет уточнение и не добавляет его дважды")
	void retryUsesExactFailedClarification() throws Exception {
		var inputs = new CopyOnWriteArrayList<String>();
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		try (var service = new TelegramFoodDraftService(text -> {
			inputs.add(text);
			if (inputs.size() == 2) throw new FoodDraftException(FoodDraftException.Reason.UNAVAILABLE);
			return DRAFT;
		}, messages::add)) {
			start(service, messages, 42, "Борщ");
			service.beginClarification(42);
			service.describe(42, "Свёкла без масла");
			nextMatching(messages, "Ollama");
			service.retry(42);
			nextDraft(messages);
			assertThat(inputs).hasSize(3);
			assertThat(inputs.get(2)).isEqualTo(inputs.get(1)).contains("Свёкла без масла");
			// Старая кнопка повтора после успеха не запускает ещё один разбор.
			assertThat(service.retry(42)).hasValueSatisfying(message -> assertThat(message.text()).contains("уже показан"));
			assertThat(inputs).hasSize(3);
		}
	}

	@Test
	@DisplayName("После ошибки новый текст заменяет неудачную попытку, но не стирает успешную историю")
	void replacementAfterFailureDoesNotCommitFailedAnswer() throws Exception {
		var inputs = new CopyOnWriteArrayList<String>();
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		try (var service = new TelegramFoodDraftService(text -> {
			inputs.add(text);
			if (inputs.size() == 3) throw new FoodDraftException(FoodDraftException.Reason.INVALID_RESPONSE);
			return DRAFT;
		}, messages::add)) {
			start(service, messages, 42, "Суп");
			service.beginClarification(42);
			service.describe(42, "Капусты не знаю");
			nextDraft(messages);
			service.beginClarification(42);
			service.describe(42, "Ошибочная попытка");
			nextMatching(messages, "Непроверенные");
			service.describe(42, "Свёкла без масла");
			nextDraft(messages);
			assertThat(inputs.getLast()).contains("Суп", "Капусты не знаю", "Свёкла без масла")
					.doesNotContain("Ошибочная попытка");
		}
	}

	@Test
	@DisplayName("Старая кнопка уточнения после отмены не восстанавливает диалог")
	void staleClarificationDoesNotRecreateSession() {
		var calls = new AtomicInteger();
		try (var service = new TelegramFoodDraftService(text -> { calls.incrementAndGet(); return DRAFT; }, message -> {})) {
			service.begin(42);
			service.cancel(42);
			assertThat(service.beginClarification(42).text()).contains("Черновик недоступен");
			assertThat(service.isActive(42)).isFalse();
			assertThat(calls).hasValue(0);
		}
	}

	@Test
	@DisplayName("Контекст двух чатов не смешивается")
	void chatContextsAreIsolated() throws Exception {
		var inputs = new CopyOnWriteArrayList<String>();
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		try (var service = new TelegramFoodDraftService(text -> { inputs.add(text); return DRAFT; }, messages::add)) {
			start(service, messages, 42, "Первый борщ");
			start(service, messages, 43, "Второй суп");
			service.beginClarification(42);
			service.describe(42, "Капусты не знаю");
			assertThat(nextDraft(messages).chatId()).isEqualTo(42);
			assertThat(inputs.getLast()).contains("Первый борщ", "Капусты не знаю").doesNotContain("Второй суп");
			service.beginClarification(43);
			service.describe(43, "Три ложки соуса");
			assertThat(nextDraft(messages).chatId()).isEqualTo(43);
			assertThat(inputs.getLast()).contains("Второй суп", "Три ложки соуса").doesNotContain("Первый борщ", "Капусты не знаю");
		}
	}

	@Test
	@DisplayName("Слишком длинное уточнение не портит контекст, короткое после него принимается")
	void contextBudgetRejectionKeepsPreviousInput() throws Exception {
		var inputs = new CopyOnWriteArrayList<String>();
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		try (var service = new TelegramFoodDraftService(text -> { inputs.add(text); return DRAFT; }, messages::add)) {
			start(service, messages, 42, "я".repeat(7900));
			service.beginClarification(42);
			assertThat(service.describe(42, "я".repeat(200))).hasValueSatisfying(message -> assertThat(message.text()).contains("вместе", "8000"));
			assertThat(service.describe(42, " ")).isPresent();
			assertThat(inputs).hasSize(1);
			service.describe(42, "Без масла");
			nextDraft(messages);
			assertThat(inputs).hasSize(2);
			assertThat(inputs.getLast()).contains("Без масла").doesNotContain("я".repeat(8000));
		}
	}

	@Test
	@DisplayName("Отмена уточнения отбрасывает поздний ответ и не подмешивает его в новую сессию")
	void cancellationDuringClarificationDiscardsLateAnswer() throws Exception {
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var inputs = new CopyOnWriteArrayList<String>();
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1),
				Thread.ofPlatform().daemon(true).factory());
		try (var service = new TelegramFoodDraftService(text -> {
			inputs.add(text);
			if (inputs.size() == 2) {
				entered.countDown();
				while (release.getCount() != 0) {
					try { release.await(); } catch (InterruptedException ignored) { /* Модель игнорирует отмену. */ }
				}
			}
			return DRAFT;
		}, messages::add, executor)) {
			start(service, messages, 42, "Борщ");
			service.beginClarification(42);
			service.describe(42, "Свёкла без масла");
			nextMatching(messages, "Разбираю");
			assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
			assertThat(service.beginClarification(42).text()).contains("уже идёт");
			service.cancel(42);
			service.begin(42);
			release.countDown();
			executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
			assertThat(messages).isEmpty();
			service.describe(42, "Новый рис");
			nextDraft(messages);
			assertThat(inputs.getLast()).isEqualTo("Новый рис");
		} finally { release.countDown(); }
	}

	private void start(TelegramFoodDraftService service, BlockingQueue<TelegramOutgoingMessage> messages,
			long chatId, String text) throws InterruptedException {
		service.begin(chatId);
		service.describe(chatId, text);
		nextDraft(messages);
	}

	private TelegramOutgoingMessage nextDraft(BlockingQueue<TelegramOutgoingMessage> messages) throws InterruptedException {
		return nextMatching(messages, "Черновик состава");
	}

	private TelegramOutgoingMessage nextMatching(BlockingQueue<TelegramOutgoingMessage> messages, String fragment) throws InterruptedException {
		for (int i = 0; i < 10; i++) {
			var message = messages.poll(2, TimeUnit.SECONDS);
			assertThat(message).as("Ожидалось сообщение с текстом %s", fragment).isNotNull();
			if (message.text().contains(fragment)) return message;
		}
		throw new AssertionError("Ожидаемое сообщение не пришло: " + fragment);
	}
}
