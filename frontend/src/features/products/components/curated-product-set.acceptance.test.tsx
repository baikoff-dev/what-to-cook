import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from '../../../App'
import { productFixture } from '../test/fixtures'

afterEach(() => { cleanup(); vi.unstubAllGlobals(); window.history.replaceState(null, '', '/') })

it('выбирает русский набор, сохраняет его при поиске и возврате и отличает его от машинного перевода', async () => {
  // Условные продукты и КБЖУ; настоящий справочник и модель не используются.
  const dryNutrition = { energyKcal: 300, proteinGrams: 7, fatGrams: 0.5, carbohydrateGrams: 75 }
  const englishRice = productFixture({ id: 501, name: 'Fixture rice, dry', nameRu: null, originalName: 'Fixture rice, dry', per100g: dryNutrition })
  const unrelated = productFixture({ id: 502, name: 'Fixture oat bran', nameRu: null, originalName: 'Fixture oat bran' })
  const dryRice = {
    ...productFixture({ id: 501, name: 'Рис белый, сухой', nameRu: 'Рис белый, сухой', originalName: 'Fixture rice, dry',
      category: 'Крупы и макаронные изделия', originalCategory: 'Cereal Grains and Pasta',
      per100g: dryNutrition }),
    translation: { method: 'CURATED', model: null, catalogVersion: 'ru-basic-fixture-v1', reviewed: false },
  }
  const cookedRice = { ...dryRice, id: 503, name: 'Рис белый, приготовленный', nameRu: 'Рис белый, приготовленный',
    originalName: 'Fixture rice, cooked', per100g: { energyKcal: 100, proteinGrams: 3, fatGrams: 0.2, carbohydrateGrams: 23 },
    source: { ...dryRice.source, externalId: '503', url: 'https://example.org/products/503' } }
  const preceding = Array.from({ length: 25 }, (_, i) => productFixture({ id: i + 1, name: `Условный общий продукт ${i + 1}` }))
  const allProducts = [...preceding, englishRice, unrelated]
  const listRequests: Array<{ collection: string; query: string; page: number }> = []
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(String(input), window.location.origin)
    if (url.pathname === '/api/products/501') return Response.json(dryRice)
    if (url.pathname !== '/api/products') throw new Error('Неожиданный запрос: ' + String(input))
    const collection = url.searchParams.get('collection') ?? 'all'
    const query = url.searchParams.get('query') ?? ''
    const page = Number(url.searchParams.get('page') ?? '0')
    const size = Number(url.searchParams.get('size') ?? '25')
    listRequests.push({ collection, query, page })
    const items = collection === 'russian' ? [dryRice, cookedRice] : allProducts
    return Response.json({ items: items.slice(page * size, (page + 1) * size), total: items.length,
      page, size, hasNext: (page + 1) * size < items.length })
  }))
  window.history.replaceState(null, '', '/products?page=1')
  render(<App />)
  expect(await screen.findByRole('link', { name: englishRice.name })).toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: 'Русский набор' }))
  expect(await screen.findByRole('link', { name: dryRice.name })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: cookedRice.name })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: unrelated.name })).not.toBeInTheDocument()
  expect(new URLSearchParams(window.location.search).get('collection')).toBe('russian')
  expect(Number(new URLSearchParams(window.location.search).get('page') ?? '0')).toBe(0)
  expect(screen.getByRole('button', { name: 'Предыдущая страница' })).toBeDisabled()

  fireEvent.change(screen.getByRole('searchbox', { name: 'Название продукта' }), { target: { value: 'рис' } })
  fireEvent.click(screen.getByRole('button', { name: 'Найти' }))
  await waitFor(() => expect(listRequests.at(-1)).toEqual({ collection: 'russian', query: 'рис', page: 0 }))
  fireEvent.click(await screen.findByRole('link', { name: dryRice.name }))
  expect(await screen.findByRole('heading', { name: dryRice.name })).toBeInTheDocument()
  expect(screen.getByText('Русский набор проекта')).toBeInTheDocument()
  expect(screen.getByText(dryRice.originalName)).toBeInTheDocument()
  expect(screen.getByText('Cereal Grains and Pasta')).toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'Пищевая ценность на 100 г' })).toHaveTextContent('300')
  expect(screen.queryByText('Машинный перевод')).not.toBeInTheDocument()
  expect(screen.queryByText('Перевод проверен.')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('link', { name: 'Вернуться к продуктам' }))
  expect(await screen.findByRole('link', { name: dryRice.name })).toBeInTheDocument()
  expect(new URLSearchParams(window.location.search).get('collection')).toBe('russian')
  expect(screen.getByRole('searchbox', { name: 'Название продукта' })).toHaveValue('рис')
  fireEvent.click(screen.getByRole('button', { name: 'Сбросить поиск' }))
  await waitFor(() => expect(listRequests.at(-1)).toEqual({ collection: 'russian', query: '', page: 0 }))
  fireEvent.click(screen.getByRole('button', { name: 'Весь справочник' }))
  expect(await screen.findByRole('link', { name: 'Условный общий продукт 1' })).toBeInTheDocument()
  expect(listRequests.at(-1)).toEqual({ collection: 'all', query: '', page: 0 })
})
