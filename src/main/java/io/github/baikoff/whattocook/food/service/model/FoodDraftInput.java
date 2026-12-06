package io.github.baikoff.whattocook.food.service.model;

import java.util.ArrayList;
import java.util.List;

/** Исходные слова пользователя, без подстановки предыдущих ответов модели. */
public record FoodDraftInput(String description, List<String> clarifications) {
	public static final int MAX_LENGTH = 8000;

	public FoodDraftInput {
		if (description == null || description.isBlank()) throw new IllegalArgumentException("Описание не должно быть пустым");
		if (clarifications == null || clarifications.stream().anyMatch(text -> text == null || text.isBlank())) {
			throw new IllegalArgumentException("Уточнение не должно быть пустым");
		}
		clarifications = List.copyOf(clarifications);
		if (sourceText(description, clarifications).length() > MAX_LENGTH) {
			throw new IllegalArgumentException("Описание и уточнения вместе не должны превышать 8000 символов");
		}
	}

	public static FoodDraftInput initial(String description) {
		return new FoodDraftInput(description, List.of());
	}

	public FoodDraftInput clarify(String text) {
		var updated = new ArrayList<>(clarifications);
		updated.add(text);
		return new FoodDraftInput(description, updated);
	}

	public String sourceText() {
		return sourceText(description, clarifications);
	}

	private static String sourceText(String description, List<String> clarifications) {
		if (clarifications.isEmpty()) return description;
		var text = new StringBuilder("Исходное описание пользователя:\n").append(description);
		for (int i = 0; i < clarifications.size(); i++) {
			text.append("\n\nУточнение пользователя ").append(i + 1).append(":\n").append(clarifications.get(i));
		}
		return text.toString();
	}
}
