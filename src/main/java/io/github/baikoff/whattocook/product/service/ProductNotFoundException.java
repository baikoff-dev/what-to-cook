package io.github.baikoff.whattocook.product.service;

public class ProductNotFoundException extends RuntimeException {
	public ProductNotFoundException() { super("Продукт не найден"); }
}
