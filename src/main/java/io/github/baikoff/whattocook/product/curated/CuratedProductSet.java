package io.github.baikoff.whattocook.product.curated;

import java.util.List;

/** Подготовленные описания для конкретного выпуска источника, без чисел пищевой ценности. */
public record CuratedProductSet(String version, String fileHash, Source source, List<Entry> products) {
	public CuratedProductSet { products = List.copyOf(products); }
	public record Source(String code, String dataset, String version) {}
	public record Entry(String externalId, String originalName, String originalCategory,
			String nameRu, String categoryRu, List<String> aliases) {
		public Entry { aliases = List.copyOf(aliases); }
	}
}
