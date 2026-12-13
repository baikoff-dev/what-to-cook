package io.github.baikoff.whattocook.nutrition.service;

import io.github.baikoff.whattocook.nutrition.model.ConfirmedMass;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class GramMassParser {
	private static final Pattern MASS = Pattern.compile("(?:(примерно|около|приблизительно|~|≈)\\s*)?(\\d{1,7}(?:[.,]\\d{1,3})?)\\s*(г|гр|грамм|грамма|граммов|кг|килограмм|килограмма|килограммов)\\.?");
	private static final Set<String> UNKNOWN = Set.of("не знаю", "неизвестно", "неизвестна", "пропустить");
	private GramMassParser() {}

	public static ConfirmedMass parse(String text) {
		if (text == null || text.length() > 100) throw invalid();
		var normalized = text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
		if (UNKNOWN.contains(normalized)) return ConfirmedMass.unknown();
		var matcher = MASS.matcher(normalized);
		if (!matcher.matches()) throw invalid();
		var grams = new BigDecimal(matcher.group(2).replace(',', '.'));
		if (matcher.group(3).startsWith("к")) grams = grams.multiply(BigDecimal.valueOf(1000));
		return new ConfirmedMass(grams, matcher.group(1) != null);
	}

	private static IllegalArgumentException invalid() {
		return new IllegalArgumentException("Укажи массу явно в граммах или килограммах: 100 г, примерно 0,2 кг. Если не знаешь — напиши «не знаю». Штуки, ложки и миллилитры автоматически в граммы не переводятся.");
	}
}
