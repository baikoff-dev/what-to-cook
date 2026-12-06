package io.github.baikoff.whattocook.food.service;

import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Подсказки по неполным данным, а не новые факты о приготовленном блюде. */
public final class FoodDraftClarificationQuestions {
	private static final int MAX_QUESTIONS = 3;

	public List<String> questions(FoodDraft draft) {
		var questions = new ArrayList<String>();
		var frying = draft.processFacts().stream().filter(this::oilIsUnclear).findFirst();
		int ingredientLimit = frying.isPresent() ? MAX_QUESTIONS - 1 : MAX_QUESTIONS;
		draft.ingredients().stream().filter(item -> item.reportedQuantity() == null).limit(ingredientLimit)
				.forEach(item -> questions.add(item.name() + ": что именно использовал и сколько добавил? Можно указать вес или привычную меру."));
		frying.ifPresent(fact -> questions.add("Приготовление: «" + fact + "». Было ли масло? Если да — какое и сколько?"));
		for (var item : draft.ingredients()) {
			if (questions.size() >= MAX_QUESTIONS) break;
			if (item.reportedQuantity() != null && !item.uncertainties().isEmpty()) {
				questions.add(item.name() + ": уточни сомнения из черновика — " + String.join("; ", item.uncertainties()) + ".");
			}
		}
		if (questions.size() < MAX_QUESTIONS && draft.finishedYieldLiters() == null) {
			questions.add("Известен ли объём готового блюда? Ёмкость кастрюли — не выход блюда.");
		}
		return List.copyOf(questions);
	}

	private boolean oilIsUnclear(String fact) {
		var text = fact.toLowerCase(Locale.ROOT).replace('ё', 'е');
		boolean frying = text.contains("жар") || text.contains("пассер");
		return frying && (!text.contains("масл") || text.contains("не уточн")
				|| text.contains("неизвест") || text.contains("не указан"));
	}
}
