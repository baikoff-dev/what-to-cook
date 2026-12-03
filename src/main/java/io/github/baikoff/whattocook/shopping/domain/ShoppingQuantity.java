package io.github.baikoff.whattocook.shopping.domain;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

import java.math.BigDecimal;
import java.util.Objects;

public record ShoppingQuantity(BigDecimal amount, MeasurementUnit unit) {

	private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

	public ShoppingQuantity {
		Objects.requireNonNull(amount, "Количество обязательно");
		Objects.requireNonNull(unit, "Единица измерения обязательна");
		if (amount.signum() <= 0) {
			throw new IllegalArgumentException("Количество должно быть больше нуля");
		}
	}

	public static ShoppingQuantity normalize(BigDecimal amount, MeasurementUnit unit) {
		return switch (unit) {
			case KILOGRAM -> new ShoppingQuantity(amount.multiply(THOUSAND), MeasurementUnit.GRAM);
			case LITER -> new ShoppingQuantity(amount.multiply(THOUSAND), MeasurementUnit.MILLILITER);
			default -> new ShoppingQuantity(amount, unit);
		};
	}

	public static ShoppingQuantity normalized(BigDecimal amount, MeasurementUnit unit) {
		if (unit == MeasurementUnit.KILOGRAM || unit == MeasurementUnit.LITER) {
			throw new IllegalArgumentException("Для сохранённого количества нужна базовая единица");
		}
		return new ShoppingQuantity(amount, unit);
	}

	public ShoppingQuantity forDisplay() {
		if (unit == MeasurementUnit.GRAM && amount.compareTo(THOUSAND) >= 0) {
			return new ShoppingQuantity(amount.divide(THOUSAND), MeasurementUnit.KILOGRAM);
		}
		if (unit == MeasurementUnit.MILLILITER && amount.compareTo(THOUSAND) >= 0) {
			return new ShoppingQuantity(amount.divide(THOUSAND), MeasurementUnit.LITER);
		}
		return this;
	}
}
