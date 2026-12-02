package io.github.baikoff.whattocook.shopping.api;

import io.github.baikoff.whattocook.shopping.service.model.ShoppingListEntry;

import java.util.List;

public record ShoppingListResponse(List<Item> items) {

	public static ShoppingListResponse from(List<ShoppingListEntry> entries) {
		return new ShoppingListResponse(entries.stream()
				.map(entry -> new Item(
						entry.id(),
						entry.ingredientName(),
						formatAmount(entry.amount()),
						entry.unit().getDisplayName(),
						entry.purchased()))
				.toList());
	}

	private static String formatAmount(java.math.BigDecimal amount) {
		return amount.stripTrailingZeros().toPlainString();
	}

	public record Item(Long id, String ingredientName, String amount, String unit, boolean purchased) {
	}
}
