package io.github.baikoff.whattocook.product.translation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProductTranslationService {
	private static final Logger LOGGER = LoggerFactory.getLogger(ProductTranslationService.class);
	private final ProductTranslationRepository repository;
	private final OllamaProductTranslator translator;
	private final ProductTranslationProperties properties;
	public ProductTranslationService(ProductTranslationRepository repository, OllamaProductTranslator translator,
			ProductTranslationProperties properties) {
		this.repository = repository;
		this.translator = translator;
		this.properties = properties;
	}
	public int translatePending() {
		return repository.withJobLock(() -> {
			int processed = 0;
			int saved = 0;
			while (processed < properties.maxProducts()) {
				if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Перевод продуктов прерван");
				var batch = repository.pending(Math.min(properties.batchSize(), properties.maxProducts() - processed));
				if (batch.isEmpty()) break;
				var translations = translator.translate(batch);
				saved += repository.save(batch, translations, properties.model());
				processed += batch.size();
				LOGGER.info("Русификация продуктов: обработано {}, сохранено {}, предел запуска {}", processed, saved, properties.maxProducts());
			}
			LOGGER.info("Запуск русификации завершён: сохранено {}. Повторный запуск продолжит непереведённые записи", saved);
			return saved;
		});
	}
}
