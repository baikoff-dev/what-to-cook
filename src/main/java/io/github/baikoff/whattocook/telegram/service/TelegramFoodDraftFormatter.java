package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.food.service.model.FoodDraft;

final class TelegramFoodDraftFormatter {
	String format(FoodDraft draft) {
		return contents("Черновик состава", draft) + "\n\nНичего не сохранено в базу. КБЖУ пока не рассчитывается.\n"
				+ "Для исправлений нажми «Уточнить состав», для другого блюда — «Описать заново».";
	}

	String review(FoodDraft draft) {
		return contents("Проверка перед сохранением", draft)
				+ "\n\nПроверь весь состав, приблизительные количества и оставшиеся сомнения. "
				+ "Неизвестные значения можно оставить неизвестными. Ничего не сохранено в базу.\n"
				+ "Нажми «Подтвердить сохранение», только если хочешь сохранить именно этот состав. КБЖУ не рассчитывается.";
	}

	String contents(String heading, FoodDraft draft) {
		var text = new StringBuilder(heading).append(": ").append(draft.dish())
				.append("\n\nПредварительный разбор ИИ — проверь состав, количества и предположения.\n");
		for (var ingredient : draft.ingredients()) {
			text.append("\n• ").append(ingredient.name()).append(" — ")
					.append(ingredient.reportedQuantity() == null ? "количество неизвестно" : ingredient.reportedQuantity());
			if (!ingredient.uncertainties().isEmpty()) {
				text.append("\n  Требует проверки: ").append(String.join("; ", ingredient.uncertainties()));
			}
		}
		if (draft.cookwareCapacityLiters() != null) {
			text.append("\n\nПредполагаемый объём кастрюли: ")
					.append(draft.cookwareCapacityLiters().stripTrailingZeros().toPlainString()).append(" л (не выход блюда).");
		}
		text.append("\nВыход готового блюда: ").append(draft.finishedYieldLiters() == null ? "неизвестен"
				: draft.finishedYieldLiters().stripTrailingZeros().toPlainString() + " л (по описанию)").append('.');
		if (!draft.processFacts().isEmpty()) {
			text.append("\n\nКак модель поняла приготовление:\n• ").append(String.join("\n• ", draft.processFacts()));
		}
		return text.toString();
	}
}
