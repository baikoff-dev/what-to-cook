import { describe, expect, it } from 'vitest'

import { nutrientText, productListPath, publicationDateText, readProductLocation, safeSourceUrl } from './product-location'

describe('адрес списка продуктов', () => {
  it('сохраняет только поиск и страницу, без произвольного внешнего адреса возврата', () => {
    expect(productListPath()).toBe('/products')
    const path = new URL(productListPath('рис & масло', 2), 'https://example.org')
    expect(path.pathname).toBe('/products')
    expect(path.searchParams.get('query')).toBe('рис & масло')
    expect(path.searchParams.get('page')).toBe('2')
    expect(readProductLocation(path.searchParams)).toEqual({ query: 'рис & масло', page: 2, collection: 'all', error: null })
  })
  it('восстанавливает выбранный набор и отклоняет неизвестные или повторяющиеся значения', () => {
    const url = new URL(productListPath('гречка', 2, 'russian'), 'https://example.org')
    expect(readProductLocation(url.searchParams)).toEqual({ query: 'гречка', page: 2, collection: 'russian', error: null })
    for (const query of ['collection=unknown', 'collection=russian&collection=all']) {
      expect(readProductLocation(new URLSearchParams(query)).error).not.toBeNull()
    }
  })
})

describe('отображение пищевой ценности', () => {
  it.each([[null, 'Нет данных'], [0, '0 г'], [12.5, '12,5 г'], [0.001, '<0,01 г'], [0.005, '0,01 г']] as const)(
    'не смешивает неизвестное, ноль и малое значение %s', (value, text) => expect(nutrientText(value, 'г')).toBe(text),
  )
})

describe('ссылки на источник', () => {
  it('принимает HTTPS и отклоняет выполнение кода, относительные URL и встроенные пароли', () => {
    expect(safeSourceUrl('https://example.org/food')).toBe('https://example.org/food')
    for (const url of ['javascript:alert(1)', 'data:text/html,test', '//example.org', '/products', 'https://user:pass@example.org', 'http://example.org']) {
      expect(safeSourceUrl(url)).toBeNull()
    }
  })
})

it('показывает дату публикации без зависимости от часового пояса', () => {
  expect(publicationDateText('2019-04-01')).toBe('01.04.2019')
  expect(publicationDateText('2019-02-31')).toBe('Не указана')
  expect(publicationDateText(null)).toBe('Не указана')
})
