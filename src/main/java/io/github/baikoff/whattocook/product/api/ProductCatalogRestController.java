package io.github.baikoff.whattocook.product.api;

import io.github.baikoff.whattocook.product.service.ProductCatalogService;
import io.github.baikoff.whattocook.product.service.model.ProductCatalogItem;
import io.github.baikoff.whattocook.product.service.model.ProductCatalogPage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductCatalogRestController {
	private final ProductCatalogService catalog;
	public ProductCatalogRestController(ProductCatalogService catalog) { this.catalog = catalog; }
	@GetMapping
	public ProductCatalogPage search(@RequestParam(required = false) String query,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
			@RequestParam(defaultValue = "all") String collection) {
		return catalog.search(query, page, size, collection);
	}
	@GetMapping("/{id}")
	public ProductCatalogItem details(@PathVariable long id) { return catalog.findById(id); }
}
