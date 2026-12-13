package io.github.baikoff.whattocook.nutrition.model;

import java.net.URI;
import java.util.Objects;

public record NutritionProduct(String code, String nameRu, FoodState state,
		NutritionValues per100g, Source source) {
	public NutritionProduct {
		if (code == null || !code.matches("[A-Z0-9_]{1,60}") || nameRu == null
				|| nameRu.isBlank() || nameRu.length() > 200) throw new IllegalArgumentException("Некорректный продукт справочника");
		Objects.requireNonNull(state);
		Objects.requireNonNull(per100g);
		Objects.requireNonNull(source);
	}

	public enum FoodState {
		RAW("сырой"), COOKED("готовый"), DRY("сухой"), AS_SOLD("как продаётся");
		private final String label;
		FoodState(String label) { this.label = label; }
		public String label() { return label; }
	}

	public record Source(String name, String reference, String url, String version) {
		public Source {
			for (var value : new String[] {name, reference, url, version}) {
				if (value == null || value.isBlank() || value.length() > 500) throw new IllegalArgumentException("Не указан источник продукта");
			}
			var uri = URI.create(url);
			if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
				throw new IllegalArgumentException("Некорректная ссылка на источник");
			}
		}
	}
}
