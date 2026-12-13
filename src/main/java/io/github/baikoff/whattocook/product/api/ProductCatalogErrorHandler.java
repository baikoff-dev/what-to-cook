package io.github.baikoff.whattocook.product.api;

import io.github.baikoff.whattocook.product.service.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackageClasses = ProductCatalogRestController.class)
public class ProductCatalogErrorHandler {
	private static final Logger LOGGER = LoggerFactory.getLogger(ProductCatalogErrorHandler.class);
	@ExceptionHandler(ProductNotFoundException.class)
	public ResponseEntity<ApiError> notFound(ProductNotFoundException exception) {
		return ResponseEntity.status(404).body(new ApiError(exception.getMessage()));
	}
	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ApiError> invalid(IllegalArgumentException exception) {
		return ResponseEntity.badRequest().body(new ApiError(exception.getMessage()));
	}
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ApiError> invalidType() {
		return ResponseEntity.badRequest().body(new ApiError("Проверь числовые параметры страницы и продукта"));
	}
	@ExceptionHandler(DataAccessException.class)
	public ResponseEntity<ApiError> databaseError(DataAccessException exception) {
		LOGGER.warn("Справочник продуктов временно недоступен ({})", exception.getClass().getSimpleName());
		return ResponseEntity.status(503).body(new ApiError("Не удалось загрузить продукты. Попробуй ещё раз позже"));
	}
	public record ApiError(String message) {}
}
