import { afterEach, expect, it, vi } from 'vitest'

import { loadProduct, loadProducts } from './product-catalog'
import { pageFixture, productFixture } from '../test/fixtures'

afterEach(() => vi.unstubAllGlobals())

it('кодирует поисковую строку и передаёт ограниченную страницу API', async () => {
  const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(Response.json(pageFixture([], { page: 1 })))
  vi.stubGlobal('fetch', fetchMock)
  await loadProducts('рис & масло', 1)
  const url = new URL(String(fetchMock.mock.calls[0][0]), 'https://example.org')
  expect(url.pathname).toBe('/api/products')
  expect(url.searchParams.get('query')).toBe('рис & масло')
  expect(url.searchParams.get('page')).toBe('1')
  expect(url.searchParams.get('size')).toBe('25')
})

it('сохраняет явный ноль и неизвестные значения без преобразования в числа', async () => {
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockResolvedValue(Response.json(productFixture())))
  const result = await loadProduct(501)
  expect(result.per100g.fatGrams).toBe(0)
  expect(result.per100g.carbohydrateGrams).toBeNull()
})

it('отклоняет чужую карточку, строковое число и неполный ответ вместо показа выдуманных данных', async () => {
  const product = productFixture()
  for (const payload of [
    { ...product, id: 999 },
    { ...product, per100g: { ...product.per100g, energyKcal: '321' } },
    { ...product, state: ['RAW'] },
    { ...product, per100g: {} },
    {}, null,
  ]) {
    vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async () => Response.json(payload)))
    await expect(loadProduct(501)).rejects.toThrow('некорректные данные продуктов')
  }
})

it('заменяет сетевую ошибку и не-JSON ответ понятными русскими сообщениями', async () => {
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockRejectedValue(new TypeError('Failed to fetch')))
  await expect(loadProduct(501)).rejects.toThrow('Не удалось связаться с сервером')
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async () => new Response('<html>proxy error</html>')))
  await expect(loadProduct(501)).rejects.toThrow('некорректные данные продуктов')
})

it('не отправляет некорректные номера и отклоняет сломанную страницу ответа', async () => {
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json({ items: {}, total: 1 }))
  vi.stubGlobal('fetch', fetchMock)
  await expect(loadProducts('', -1)).rejects.toThrow('Некорректный номер страницы')
  await expect(loadProduct(Number.NaN)).rejects.toThrow('Некорректный номер продукта')
  expect(fetchMock).not.toHaveBeenCalled()
  await expect(loadProducts('', 0)).rejects.toThrow('некорректные данные продуктов')
})

it('передаёт выбор русского набора в API', async () => {
  const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(Response.json(pageFixture()))
  vi.stubGlobal('fetch', fetchMock)
  await loadProducts('рис', 0, undefined, 'russian')
  const url = new URL(String(fetchMock.mock.calls[0][0]), 'https://example.org')
  expect(url.searchParams.get('collection')).toBe('russian')
  expect(url.searchParams.get('query')).toBe('рис')
})

it('принимает подготовленный набор без выдуманной модели и отклоняет смешанное происхождение', async () => {
  const valid = { ...productFixture(), translation: { method: 'CURATED', model: null, reviewed: false, catalogVersion: 'ru-basic-v1' } }
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockResolvedValue(Response.json(valid)))
  expect((await loadProduct(501)).translation).toEqual(valid.translation)
  for (const translation of [
    { ...valid.translation, model: 'fake-model' }, { ...valid.translation, catalogVersion: '' },
    { ...valid.translation, reviewed: 'true' }, { ...valid.translation, method: 'UNKNOWN' },
  ]) {
    vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async () => Response.json({ ...valid, translation })))
    await expect(loadProduct(501)).rejects.toThrow('некорректные данные продуктов')
  }
})
