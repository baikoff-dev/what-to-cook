package io.github.baikoff.whattocook.product.curated;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

@Configuration(proxyBeanMethods = false)
public class CuratedProductSetConfiguration {
	@Bean
	@Order(15)
	@ConditionalOnProperty(prefix = "app.nutrition.curated-translation", name = "enabled", havingValue = "true")
	ApplicationRunner applyCuratedProductSet(CuratedProductSetService service,
			@Value("${app.nutrition.curated-translation.location:classpath:nutrition/products-ru-basic-v1.json}") String location) {
		return arguments -> {
			var result = service.apply(location);
			LoggerFactory.getLogger(CuratedProductSetConfiguration.class).info(
					"Русский набор применён: записей {}, добавлено/заменено {}, сохранено существующих {}, повтор {}",
					result.entries(), result.applied(), result.preserved(), result.repeated());
		};
	}
}
