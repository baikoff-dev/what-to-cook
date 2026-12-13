package io.github.baikoff.whattocook.product.service.model;

import java.util.List;

public record ProductCatalogPage(List<ProductCatalogItem> items, long total, int page, int size, boolean hasNext) {
	public ProductCatalogPage { items = List.copyOf(items); }
}
