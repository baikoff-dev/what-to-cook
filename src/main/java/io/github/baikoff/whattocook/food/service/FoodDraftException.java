package io.github.baikoff.whattocook.food.service;

public class FoodDraftException extends RuntimeException {
	public enum Reason { UNAVAILABLE, INVALID_RESPONSE }

	private final Reason reason;

	public FoodDraftException(Reason reason) {
		super(reason == Reason.UNAVAILABLE ? "Локальная модель недоступна" : "Некорректный ответ локальной модели");
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
