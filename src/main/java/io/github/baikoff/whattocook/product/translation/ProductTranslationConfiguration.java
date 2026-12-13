package io.github.baikoff.whattocook.product.translation;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.nutrition.translation", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(ProductTranslationProperties.class)
public class ProductTranslationConfiguration {
	@Bean(destroyMethod = "close")
	OllamaProductTranslator productTranslator(ProductTranslationProperties properties, ObjectMapper mapper) {
		return new OllamaProductTranslator(properties, mapper);
	}
	@Bean
	ProductTranslationService productTranslationService(ProductTranslationRepository repository,
			OllamaProductTranslator translator, ProductTranslationProperties properties) {
		return new ProductTranslationService(repository, translator, properties);
	}
	@Bean
	@Order(20)
	ApplicationRunner translateProducts(ProductTranslationService service) {
		return arguments -> service.translatePending();
	}
}
