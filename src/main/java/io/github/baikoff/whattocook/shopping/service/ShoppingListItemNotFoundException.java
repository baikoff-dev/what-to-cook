package io.github.baikoff.whattocook.shopping.service;

public class ShoppingListItemNotFoundException extends RuntimeException {

	public ShoppingListItemNotFoundException(long itemId) {
		super("Позиция списка покупок с идентификатором " + itemId + " не найдена");
	}
}
