package io.github.baikoff.whattocook.nutrition.model;

import java.math.BigDecimal;

public record ConfirmedMass(BigDecimal grams, boolean approximate) {
	public ConfirmedMass {
		if (grams != null && (grams.signum() < 0 || grams.compareTo(new BigDecimal("1000000")) > 0
				|| grams.scale() > 3)) throw new IllegalArgumentException("Масса должна быть от 0 до 1000000 г, до трёх знаков после запятой");
		if (grams == null && approximate) throw new IllegalArgumentException("У неизвестной массы нет оценки точности");
	}
	public static ConfirmedMass unknown() { return new ConfirmedMass(null, false); }
}
