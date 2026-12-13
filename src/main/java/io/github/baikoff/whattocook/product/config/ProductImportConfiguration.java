package io.github.baikoff.whattocook.product.config;

import io.github.baikoff.whattocook.product.importer.ProductImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Configuration(proxyBeanMethods = false)
public class ProductImportConfiguration {
	private static final Logger LOGGER = LoggerFactory.getLogger(ProductImportConfiguration.class);
	@Bean
	@Order(10)
	@ConditionalOnProperty(prefix = "app.nutrition.import", name = "enabled", havingValue = "true")
	ApplicationRunner importProductCatalog(ProductImportService service,
			@Value("${app.nutrition.import.location:}") String location,
			@Value("${app.nutrition.import.format:USDA_SR_LEGACY_JSON}") String format,
			@Value("${app.nutrition.import.version:}") String version) {
		return arguments -> {
			var result = service.importFile(location, format, version);
			LOGGER.info("Импорт продуктов завершён: записей {}, версия {}, повтор {}", result.recordCount(), version, result.repeated());
		};
	}
}
