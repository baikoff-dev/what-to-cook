package io.github.baikoff.whattocook.product.service;

import io.github.baikoff.whattocook.product.repository.ProductCatalogRepository;
import io.github.baikoff.whattocook.product.service.model.ProductCatalogItem;
import io.github.baikoff.whattocook.product.service.model.ProductCatalogPage;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductCatalogService {
	private final ProductCatalogRepository repository;
	public ProductCatalogService(ProductCatalogRepository repository) { this.repository = repository; }

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public ProductCatalogPage search(String query, int page, int size) {
		return search(query, page, size, "all");
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public ProductCatalogPage search(String query, int page, int size, String collection) {
		if (!"all".equals(collection) && !"russian".equals(collection)) {
			throw new IllegalArgumentException("Выбери весь справочник или русский набор продуктов");
		}
		if (page < 0 || page > 1_000_000 || size < 1 || size > 100 || (query != null && query.length() > 200)) {
			throw new IllegalArgumentException("Запрос — до 200 символов, страница — от 0 до 1000000, размер — от 1 до 100");
		}
		var normalized = query == null ? "" : Normalizer.normalize(query, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
		var words = normalized.isBlank() ? List.<String>of() : List.of(normalized.split("\\s+"));
		if (words.size() > 20) throw new IllegalArgumentException("Укажи не больше 20 слов для поиска продукта");
		long offset = (long) page * size;
		var result = repository.search(words, offset, size, "russian".equals(collection));
		return new ProductCatalogPage(result.items(), result.total(), page, size, offset + result.items().size() < result.total());
	}

	@Transactional(readOnly = true)
	public ProductCatalogItem findById(long id) {
		if (id <= 0) throw new IllegalArgumentException("Номер продукта должен быть положительным");
		return repository.findById(id).orElseThrow(ProductNotFoundException::new);
	}
}
