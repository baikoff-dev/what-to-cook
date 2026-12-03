package io.github.baikoff.whattocook.telegram.polling;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.telegram.client.TelegramBotApiClient;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import io.github.baikoff.whattocook.telegram.model.TelegramUpdate;
import io.github.baikoff.whattocook.telegram.service.TelegramUpdateHandler;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TelegramLongPollingRunnerTest {

	private final TelegramBotApiClient client = mock(TelegramBotApiClient.class);
	private final TelegramUpdateHandler handler = mock(TelegramUpdateHandler.class);
	private final TelegramLongPollingRunner runner = new TelegramLongPollingRunner(client, handler);
	private final TelegramUpdate first = TelegramUpdate.callback(1, 42, 42, "callback-1", "TEST", 38L);
	private final TelegramUpdate next = new TelegramUpdate(2, 42, 42, "/start");
	private final TelegramOutgoingMessage firstReply = new TelegramOutgoingMessage(42, "Список", List.of());
	private final TelegramOutgoingMessage nextReply = new TelegramOutgoingMessage(42, "Меню", List.of());

	@Test
	@DisplayName("Ошибка одного события не мешает обработать следующее")
	void handlerFailureDoesNotBlockNextUpdate() {
		when(handler.handle(first)).thenThrow(new IllegalArgumentException("Некорректная кнопка"));

		processUpdates();

		verify(handler, times(1)).handle(first);
	}

	@Test
	@DisplayName("Сбой отправки ответа не повторяет выполненное действие")
	void deliveryFailureDoesNotRepeatAction() {
		when(handler.handle(first)).thenReturn(Optional.of(firstReply));
		doThrow(new IllegalStateException("Отправка не удалась")).when(client).sendMessage(firstReply);

		processUpdates();

		verify(handler, times(1)).handle(first);
		verify(client, times(1)).sendMessage(firstReply);
	}

	@Test
	@DisplayName("Сбой подтверждения кнопки не отменяет её действие")
	void callbackAnswerFailureDoesNotCancelAction() {
		when(handler.handle(first)).thenReturn(Optional.of(firstReply));
		doThrow(new IllegalStateException("Кнопка устарела")).when(client).answerCallbackQuery("callback-1");

		processUpdates();

		verify(handler, times(1)).handle(first);
		verify(client, times(1)).sendMessage(firstReply);
	}

	private void processUpdates() {
		when(client.getUpdates(anyLong())).thenReturn(List.of(first, next), List.of());
		when(handler.handle(next)).thenReturn(Optional.of(nextReply));
		runner.start();
		try {
			verify(client, timeout(2000)).sendMessage(nextReply);
			verify(client, timeout(2000)).getUpdates(3L);
		} finally {
			runner.stop();
		}
	}
}
