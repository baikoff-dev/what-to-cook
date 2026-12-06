package io.github.baikoff.whattocook.food.service.model;

import java.math.BigDecimal;
import java.util.List;

public record FoodDraft(
		String dish,
		List<Ingredient> ingredients,
		BigDecimal cookwareCapacityLiters,
		BigDecimal finishedYieldLiters,
		List<String> processFacts) {
	public FoodDraft {
		ingredients = List.copyOf(ingredients);
		processFacts = List.copyOf(processFacts);
	}

	public record Ingredient(String name, String reportedQuantity, List<String> uncertainties) {
		public Ingredient {
			uncertainties = List.copyOf(uncertainties);
		}
	}
}
