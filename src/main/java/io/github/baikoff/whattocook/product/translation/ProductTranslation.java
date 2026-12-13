package io.github.baikoff.whattocook.product.translation;

import java.util.List;

public record ProductTranslation(long id, String nameRu, String categoryRu, List<String> aliases) {
	public record Input(long id, long revisionId, String originalName, String originalCategory) {}
}
