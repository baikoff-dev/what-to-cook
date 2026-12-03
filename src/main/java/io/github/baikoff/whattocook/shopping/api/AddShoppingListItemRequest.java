package io.github.baikoff.whattocook.shopping.api;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record AddShoppingListItemRequest(
		@NotBlank(message = "Укажи название продукта")
		@Size(max = 150, message = "Название продукта должно содержать не более 150 символов")
		String ingredientName,
		@NotNull(message = "Укажи количество")
		@Positive(message = "Количество должно быть больше нуля")
		@Digits(integer = 7, fraction = 3, message = "Допустимо до 7 цифр до запятой и до 3 после")
		BigDecimal amount,
		@NotNull(message = "Выбери единицу измерения")
		MeasurementUnit unit) {
}
