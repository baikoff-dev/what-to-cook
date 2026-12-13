package io.github.baikoff.whattocook.telegram.service;

import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import io.github.baikoff.whattocook.nutrition.model.NutritionSnapshot;
import java.math.BigDecimal;
import java.math.RoundingMode;

final class TelegramNutritionFormatter {
	String product(NutritionProduct product) {
		var values = product.per100g();
		return product.nameRu() + "\nСостояние: " + product.state().label() + ". Значения на 100 г съедобной части:\n"
				+ "Энергия: " + number(values.energyKcal()) + " ккал\nБелки: " + number(values.proteinGrams())
				+ " г\nЖиры: " + number(values.fatGrams()) + " г\nУглеводы: " + number(values.carbohydrateGrams()) + " г\n"
				+ source(product);
	}

	String calculation(NutritionSnapshot snapshot, boolean saved) {
		var totals = snapshot.totals();
		var text = new StringBuilder(saved ? "Сохранённый расчёт КБЖУ" : "Предварительный расчёт КБЖУ");
		text.append("\n").append(snapshot.dish()).append("\n\n")
				.append(totals.complete() ? "Полный по введённым данным." : "Частичный: неизвестные данные не учтены, это не полный итог блюда.")
				.append(totals.approximate() ? " Есть приблизительные массы: результат приблизительный." : " Массы введены без отметки приблизительности.")
				.append("\nЭто оценка по справочнику, не лабораторный анализ готовой еды. Показатели при показе округлены до 0,01.\n\nПо учтённым ингредиентам всей партии:\n")
				.append(line("Энергия", totals.energyKcal(), "ккал", totals.energyCovered(), totals.ingredientCount()))
				.append(line("Белки", totals.proteinGrams(), "г", totals.proteinCovered(), totals.ingredientCount()))
				.append(line("Жиры", totals.fatGrams(), "г", totals.fatCovered(), totals.ingredientCount()))
				.append(line("Углеводы", totals.carbohydrateGrams(), "г", totals.carbohydrateCovered(), totals.ingredientCount()));
		for (var row : snapshot.ingredients()) {
			text.append("\n• ").append(row.name()).append(": ");
			if (row.product() == null) {
				text.append("не учтён — продукт не выбран в справочнике.\n");
				continue;
			}
			text.append(row.product().nameRu()).append(" (").append(row.product().state().label()).append(")");
			if (row.mass().grams() == null) text.append("; масса неизвестна — не учтён.\n");
			else text.append("; ").append(row.mass().approximate() ? "приблизительно " : "")
					.append(row.mass().grams().stripTrailingZeros().toPlainString()).append(" г.\n");
			var values = row.product().per100g();
			if (values.energyKcal() == null || values.proteinGrams() == null || values.fatGrams() == null || values.carbohydrateGrams() == null) {
				text.append("В профиле отсутствуют некоторые показатели; они не учтены.\n");
			}
			text.append(source(row.product())).append("\n");
		}
		return text.append("\nРасчёт на 100 г готового блюда и на порцию пока недоступен: нужен отдельный учёт выхода и порций. "
				+ "Литры посуды и массы исходных продуктов не считаются массой готовой еды. "
				+ "Потери при готовке и оставшийся на сковороде жир автоматически не определяются. "
				+ "Состав сохранённой партии не изменяется.").toString();
	}

	private String source(NutritionProduct product) {
		var source = product.source();
		return "Источник: " + source.name() + "; " + source.reference() + "; " + source.version() + "\n" + source.url();
	}
	private String line(String label, BigDecimal value, String unit, int covered, int count) {
		return label + ": " + (value == null ? "неизвестно" : number(value) + " " + unit)
				+ " (учтено " + covered + " из " + count + ")\n";
	}
	static String number(BigDecimal value) {
		if (value == null) return "неизвестно";
		var rounded = value.setScale(2, RoundingMode.HALF_UP);
		return value.signum() > 0 && rounded.signum() == 0 ? "<0.01" : rounded.stripTrailingZeros().toPlainString();
	}
}
