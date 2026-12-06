package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.github.baikoff.whattocook.food.service.FoodDraftException;
import io.github.baikoff.whattocook.food.service.FoodDraftParser;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TelegramFoodDraftServiceTest {
	private static final FoodDraft DRAFT = new FoodDraft("Суп", List.of(
			new FoodDraft.Ingredient("Капуста", null, List.of("Вес неизвестен"))), null, null, List.of());

	@Test
	@DisplayName("Отмена отбрасывает поздний ответ даже от модели, не реагирующей на прерывание")
	void cancellationDiscardsLateAnswer() throws Exception {
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var interrupted = new CountDownLatch(1);
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var executor = executor();
		try (var service = new TelegramFoodDraftService(description -> {
			entered.countDown();
			while (release.getCount() != 0) {
				try { release.await(); } catch (InterruptedException exception) { interrupted.countDown(); }
			}
			return DRAFT;
		}, messages::add, executor)) {
			service.begin(42);
			service.describe(42, "Суп");
			assertThat(next(messages).text()).contains("Разбираю");
			assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
			service.cancel(42);
			assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
			release.countDown();
			executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
			assertThat(messages).isEmpty();
			assertThat(service.isActive(42)).isFalse();
		} finally { release.countDown(); }
	}

	@Test
	@DisplayName("Один запрос выполняется, один ожидает, третьему предлагается повторить позже")
	void queueIsBoundedAndCancellationReleasesWaitingSlot() throws Exception {
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var calls = new AtomicInteger();
		var executor = executor();
		try (var service = new TelegramFoodDraftService(description -> {
			calls.incrementAndGet();
			entered.countDown();
			try { release.await(); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
			return DRAFT;
		}, messages::add, executor)) {
			service.begin(1);
			service.describe(1, "Первое");
			assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
			service.begin(2);
			assertThat(service.describe(2, "Второе")).isEmpty();
			service.begin(3);
			assertThat(service.describe(3, "Третье")).hasValueSatisfying(message -> assertThat(message.text()).contains("очередь заполнена"));
			assertThat(service.describe(1, "Повторное")).hasValueSatisfying(message -> assertThat(message.text()).contains("уже идёт"));
			service.cancel(2);
			assertThat(service.retry(3)).isEmpty();
			release.countDown();
			nextDraft(messages);
			nextDraft(messages);
			assertThat(calls).hasValue(2);
		} finally { release.countDown(); }
	}

	@Test
	@DisplayName("При недоступной модели можно повторить разбор с исходным текстом")
	void retriesOriginalDescriptionAfterFailure() throws Exception {
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var calls = new AtomicInteger();
		var source = new AtomicReference<String>();
		try (var service = new TelegramFoodDraftService(description -> {
			source.set(description);
			if (calls.incrementAndGet() == 1) throw new FoodDraftException(FoodDraftException.Reason.UNAVAILABLE);
			return DRAFT;
		}, messages::add)) {
			service.begin(42);
			service.describe(42, "  Суп\nс капустой ");
			assertThat(next(messages).text()).contains("Разбираю");
			assertThat(next(messages).text()).contains("Ollama", "Ничего не сохранено");
			assertThat(service.retry(42)).isEmpty();
			assertThat(nextDraft(messages).text()).contains("Капуста", "количество неизвестно");
			assertThat(source).hasValue("  Суп\nс капустой ");
			assertThat(calls).hasValue(2);
		}
	}

	@Test
	@DisplayName("Уточнение не выдаётся за новое полное описание после показа черновика")
	void doesNotTreatFollowupAsWholeDish() throws Exception {
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var calls = new AtomicInteger();
		try (var service = new TelegramFoodDraftService(description -> { calls.incrementAndGet(); return DRAFT; }, messages::add)) {
			service.begin(42);
			service.describe(42, "Суп");
			nextDraft(messages);
			assertThat(service.describe(42, "Капусты было два стакана"))
					.hasValueSatisfying(message -> assertThat(message.text()).contains("Описать заново", "Уточнения"));
			assertThat(calls).hasValue(1);
		}
	}

	@Test
	@DisplayName("Пустой и слишком длинный текст не отправляются модели")
	void invalidInputDoesNotCallModel() {
		var parser = mock(FoodDraftParser.class);
		try (var service = new TelegramFoodDraftService(parser, message -> {})) {
			service.begin(42);
			assertThat(service.describe(42, " ")).hasValueSatisfying(message -> assertThat(message.text()).contains("8000"));
			assertThat(service.describe(42, "я".repeat(8001))).isPresent();
			verifyNoInteractions(parser);
		}
	}

	@Test
	@DisplayName("Подтверждение ожидания отправляется до обращения к модели")
	void acknowledgementPrecedesModelCall() throws Exception {
		var messages = new LinkedBlockingQueue<TelegramOutgoingMessage>();
		var acknowledgementSent = new AtomicBoolean();
		var observedAcknowledgement = new AtomicReference<Boolean>();
		try (var service = new TelegramFoodDraftService(description -> {
			observedAcknowledgement.set(acknowledgementSent.get());
			return DRAFT;
		}, message -> {
			if (message.text().contains("Разбираю")) acknowledgementSent.set(true);
			messages.add(message);
		})) {
			service.begin(42);
			service.describe(42, "Суп");
			// Барьер завершения задания: наблюдение устанавливается до отправки черновика.
			while (true) {
				var message = next(messages);
				if (message.text().contains("Черновик")) break;
			}
			assertThat(observedAcknowledgement).hasValue(true);
		}
	}

	private static ThreadPoolExecutor executor() {
		return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1),
				Thread.ofPlatform().daemon(true).factory());
	}

	private static TelegramOutgoingMessage next(BlockingQueue<TelegramOutgoingMessage> messages) throws InterruptedException {
		var message = messages.poll(2, TimeUnit.SECONDS);
		assertThat(message).as("Ожидалось сообщение бота").isNotNull();
		return message;
	}

	private static TelegramOutgoingMessage nextDraft(BlockingQueue<TelegramOutgoingMessage> messages) throws InterruptedException {
		for (int i = 0; i < 10; i++) {
			var message = next(messages);
			if (message.text().contains("Черновик")) return message;
		}
		throw new AssertionError("Черновик не получен");
	}
}
