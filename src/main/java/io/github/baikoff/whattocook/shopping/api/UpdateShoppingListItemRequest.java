package io.github.baikoff.whattocook.shopping.api;

import jakarta.validation.constraints.NotNull;

public record UpdateShoppingListItemRequest(
		@NotNull(message = "Укажи, куплен ли продукт") Boolean purchased) {
}
