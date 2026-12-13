package io.github.baikoff.whattocook.product.domain;

/** Конфликт неизменяемой версии источника, не ошибка SQL или настройки JDBC. */
public class ProductImportConflictException extends RuntimeException {
	public ProductImportConflictException(String message) { super(message); }
}
