package io.github.baikoff.whattocook.test.product;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.product.importer.ProductImportService;
import io.github.baikoff.whattocook.product.service.ProductCatalogService;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** Явный smoke-запуск с локальной официальной выгрузкой; не входит в обычный mvn test. */
@TestPropertySource(properties = "app.images.directory=target/test-real-product-catalog-images")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProductCatalogRealDataSmoke extends AbstractIntegrationTest {
	@Autowired private ProductImportService importer;
	@Autowired private ProductCatalogService catalog;
	@Test
	@DisplayName("Полная официальная выгрузка SR Legacy импортируется без сети в изолированную PostgreSQL")
	void importsOfficialDataset() {
		var location = System.getProperty("productCatalog.smoke.location");
		assertThat(location).as("Задай -DproductCatalog.smoke.location=file:///путь/к/выгрузке.json").isNotBlank();
		var imported = importer.importFile(location, "USDA_SR_LEGACY_JSON", "smoke-official-2018-04");
		assertThat(imported.recordCount()).isGreaterThan(7000);
		assertThat(catalog.search(null, 0, 1).total()).isEqualTo(imported.recordCount());
		var rice = catalog.search("rice white long-grain raw enriched", 0, 100).items().stream()
				.filter(item -> item.source().externalId().equals("168877")).findFirst().orElseThrow();
		assertThat(rice.per100g().energyKcal()).isEqualByComparingTo("365");
		assertThat(rice.per100g().proteinGrams()).isEqualByComparingTo("7.13");
		assertThat(rice.stateConfirmed()).isFalse();
		System.out.println("Проверен полный импорт USDA: " + imported.recordCount() + " продуктов; SHA-256 " + imported.fileHash());
	}
}
