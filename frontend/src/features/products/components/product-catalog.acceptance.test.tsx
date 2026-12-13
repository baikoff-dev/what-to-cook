import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import App from '../../../App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

it('открывает продукты с главной, ищет по страницам, показывает КБЖУ и источник и сохраняет поиск при возврате', async () => {
  // Условные продукты и значения: не настоящая пищевая ценность из справочника.
  const selectedProduct = product(501, 'Тестовая крупа с неизвестными углеводами')
  const firstSearchPage = Array.from({ length: 25 }, (_, index) =>
    product(201 + index, `Тестовая крупа ${index + 1}`),
  )
  const productRequests: Array<{ query: string; page: number; size: number }> = []
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(String(input), window.location.origin)

    if (url.pathname === '/api/recipes/filter-options') {
      return Response.json({
        difficulties: [], equipment: [], cookingMethods: [], cuisines: [], origins: [],
      })
    }
    if (url.pathname === '/api/recipes') {
      return Response.json({ items: [], total: 0 })
    }
    if (url.pathname === '/api/products') {
      const query = url.searchParams.get('query') ?? ''
      const page = Number(url.searchParams.get('page') ?? '0')
      const size = Number(url.searchParams.get('size') ?? '25')
      productRequests.push({ query, page, size })

      if (query === '') {
        return Response.json({
          items: [product(101, 'Первый тестовый продукт')],
          total: 1, page: 0, size, hasNext: false,
        })
      }
      if (query === 'крупа' && page === 0) {
        return Response.json({
          items: firstSearchPage, total: 26, page, size, hasNext: true,
        })
      }
      if (query === 'крупа' && page === 1) {
        return Response.json({
          items: [selectedProduct], total: 26, page, size, hasNext: false,
        })
      }
      throw new Error('Неожиданные параметры поиска продуктов: ' + url.search)
    }
    if (url.pathname === '/api/products/501') {
      return Response.json(selectedProduct)
    }
    throw new Error('Неожиданный запрос: ' + String(input))
  })
  vi.stubGlobal('fetch', fetchMock)
  window.history.replaceState(null, '', '/')

  render(<App />)

  const productsLink = await screen.findByRole('link', { name: 'Продукты' })
  expect(productsLink).toHaveAttribute('href', '/products')
  fireEvent.click(productsLink)
  expect(await screen.findByRole('heading', { name: 'Продукты', level: 1 })).toBeInTheDocument()
  expect(await screen.findByRole('link', { name: 'Первый тестовый продукт' })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/products')

  fireEvent.change(screen.getByRole('searchbox', { name: 'Название продукта' }), {
    target: { value: 'крупа' },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Найти' }))

  expect(await screen.findByRole('link', { name: 'Тестовая крупа 1' })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: selectedProduct.name })).not.toBeInTheDocument()
  expect(new URLSearchParams(window.location.search).get('query')).toBe('крупа')
  const next = screen.getByRole('button', { name: 'Следующая страница' })
  expect(next).toBeEnabled()
  fireEvent.click(next)

  const selectedLink = await screen.findByRole('link', { name: selectedProduct.name })
  expect(screen.queryByRole('link', { name: 'Тестовая крупа 1' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Предыдущая страница' })).toBeEnabled()
  expect(new URLSearchParams(window.location.search).get('page')).toBe('1')
  fireEvent.click(selectedLink)

  expect(await screen.findByRole('heading', { name: selectedProduct.name, level: 1 })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/products/501')
  const nutrition = within(screen.getByRole('region', { name: 'Пищевая ценность на 100 г' }))
  const nutritionRegion = screen.getByRole('region', { name: 'Пищевая ценность на 100 г' })
  expect(nutritionRegion).toHaveTextContent(/(?:Энергия|Калорийность)\s*321\s*ккал/)
  expect(nutritionRegion).toHaveTextContent(/Белки\s*12,5\s*г/)
  expect(nutritionRegion).toHaveTextContent(/Жиры\s*0\s*г/)
  expect(nutritionRegion).toHaveTextContent(/Углеводы\s*Нет данных/)
  expect(nutritionRegion).not.toHaveTextContent(/Углеводы\s*0(?:[,.]0+)?\s*г/)
  expect(nutrition.getByText('Нет данных')).toBeInTheDocument()
  expect(screen.getByText('Состояние не подтверждено')).toBeInTheDocument()
  expect(screen.getByText(selectedProduct.originalName)).toBeInTheDocument()
  expect(screen.getByText(selectedProduct.source.version)).toBeInTheDocument()
  const sourceLink = screen.getByRole('link', { name: selectedProduct.source.name })
  expect(sourceLink).toHaveAttribute('href', selectedProduct.source.url)
  expect(sourceLink).toHaveAttribute('target', '_blank')
  expect(sourceLink.getAttribute('rel')).toContain('noopener')

  fireEvent.click(screen.getByRole('link', { name: 'Вернуться к продуктам' }))
  expect(await screen.findByRole('link', { name: selectedProduct.name })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/products')
  expect(new URLSearchParams(window.location.search).get('query')).toBe('крупа')
  expect(new URLSearchParams(window.location.search).get('page')).toBe('1')
  expect(screen.getByRole('searchbox', { name: 'Название продукта' })).toHaveValue('крупа')
  await waitFor(() => {
    expect(productRequests).toEqual(expect.arrayContaining([
      { query: '', page: 0, size: 25 },
      { query: 'крупа', page: 0, size: 25 },
      { query: 'крупа', page: 1, size: 25 },
    ]))
  })
  expect(fetchMock.mock.calls.every(([, options]) => !options?.method || options.method === 'GET')).toBe(true)
})

function product(id: number, name: string) {
  return {
    id, name, nameRu: name,
    originalName: `Fixture cereal raw ${id}`,
    category: 'Тестовая категория',
    state: null, stateConfirmed: false,
    per100g: { energyKcal: 321, proteinGrams: 12.5, fatGrams: 0, carbohydrateGrams: null },
    source: {
      code: 'TEST', name: 'Тестовый источник пищевой ценности', dataset: 'TEST_FIXTURE',
      externalId: String(id), version: 'test-release-1',
      url: `https://example.org/products/${id}`, publicationDate: '2019-04-01',
    },
  }
}
