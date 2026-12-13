import type { Product, ProductPage } from '@/features/products/api/product-catalog'

export function productFixture(overrides: Partial<Product> = {}): Product {
  return {
    id: 501, name: 'Условный продукт', nameRu: 'Условный продукт', originalName: 'Fixture product raw',
    category: 'Тестовая категория', state: null, stateConfirmed: false,
    per100g: { energyKcal: 321, proteinGrams: 12.5, fatGrams: 0, carbohydrateGrams: null },
    source: {
      code: 'TEST', name: 'Тестовый источник', dataset: 'TEST_FIXTURE', externalId: '501',
      version: 'test-v1', url: 'https://example.org/products/501', publicationDate: '2019-04-01',
    },
    ...overrides,
  }
}

export function pageFixture(items: Product[] = [], overrides: Partial<ProductPage> = {}): ProductPage {
  return { items, total: items.length, page: 0, size: 25, hasNext: false, ...overrides }
}
