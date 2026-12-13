import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from '../../../App'
import { pageFixture, productFixture } from '../test/fixtures'

afterEach(() => { cleanup(); vi.unstubAllGlobals(); window.history.replaceState(null, '', '/') })

it('показывает русский перевод, его машинное происхождение и исходные описания без изменения КБЖУ', async () => {
  const product = productFixture({
    name: 'Рис белый сухой', nameRu: 'Рис белый сухой', originalName: 'Rice, white, dry',
    category: 'Крупы', originalCategory: 'Cereal Grains and Pasta',
    translation: { method: 'MACHINE', model: 'local-test-model', reviewed: false },
  })
  window.history.replaceState(null, '', '/products?query=рис')
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(String(input), window.location.origin)
    return Response.json(url.pathname === '/api/products/501' ? product : pageFixture([product]))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  fireEvent.click(await screen.findByRole('link', { name: 'Рис белый сухой' }))
  expect(await screen.findByRole('heading', { name: 'Рис белый сухой' })).toBeInTheDocument()
  expect(screen.getByText('Машинный перевод')).toBeInTheDocument()
  expect(screen.getByText(/Перевод пока не проверен человеком/)).toBeInTheDocument()
  expect(screen.getByText('Rice, white, dry')).toBeInTheDocument()
  expect(screen.getByText('Cereal Grains and Pasta')).toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'Пищевая ценность на 100 г' })).toHaveTextContent('321')
  expect(screen.getByText('Состояние не подтверждено')).toBeInTheDocument()
  expect(fetchMock.mock.calls.every(([input]) => String(input).startsWith('/api/products'))).toBe(true)
})
