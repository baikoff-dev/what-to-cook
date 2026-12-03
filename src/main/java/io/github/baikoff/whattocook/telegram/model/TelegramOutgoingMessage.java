package io.github.baikoff.whattocook.telegram.model;

import java.util.List;

public record TelegramOutgoingMessage(
		long chatId,
		String text,
		List<TelegramButton> buttons,
		TelegramPhoto photo,
		Long editMessageId,
		boolean stackedButtons) {

	public TelegramOutgoingMessage(
			long chatId,
			String text,
			List<TelegramButton> buttons,
			TelegramPhoto photo) {
		this(chatId, text, buttons, photo, null, false);
	}

	public TelegramOutgoingMessage(
			long chatId,
			String text,
			List<TelegramButton> buttons) {
		this(chatId, text, buttons, null, null, false);
	}

	public TelegramOutgoingMessage {
		buttons = List.copyOf(buttons);
	}

	public boolean hasPhoto() {
		return photo != null;
	}

	public boolean editsExistingMessage() {
		return editMessageId != null;
	}

	public static TelegramOutgoingMessage stacked(
			long chatId,
			String text,
			List<TelegramButton> buttons) {
		return new TelegramOutgoingMessage(chatId, text, buttons, null, null, true);
	}

	public static TelegramOutgoingMessage editStacked(
			long chatId,
			long messageId,
			String text,
			List<TelegramButton> buttons) {
		return new TelegramOutgoingMessage(chatId, text, buttons, null, messageId, true);
	}
}
