package io.github.baikoff.whattocook.shopping.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record AddRecipeToShoppingListRequest(
		@NotNull(message = "Укажи количество порций")
		@Min(value = 1, message = "Количество порций должно быть от 1 до 100")
		@Max(value = 100, message = "Количество порций должно быть от 1 до 100")
		Integer servings) {
}
