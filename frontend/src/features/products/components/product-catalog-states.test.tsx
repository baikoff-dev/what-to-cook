import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import App from '../../../App'
import { pageFixture, productFixture } from '../test/fixtures'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

it('объясняет пустую базу, не подменяя её ошибкой соединения', async () => {
  window.history.replaceState(null, '', '/products')
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockResolvedValue(Response.json(pageFixture())))
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'Справочник пока пуст' })).toBeInTheDocument()
  expect(screen.getByText(/после импорта справочника в базу/)).toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Вернуться в каталог' })).toHaveAttribute('href', '/')
})

it('повторяет неудачную загрузку, сохраняя поисковую строку и страницу', async () => {
  window.history.replaceState(null, '', '/products?query=rice&page=1')
  const fetchMock = vi.fn<typeof fetch>()
    .mockResolvedValueOnce(Response.json({ message: 'Справочник временно недоступен' }, { status: 503 }))
    .mockImplementation(async () => Response.json(pageFixture([productFixture()], { total: 26, page: 1 })))
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  expect(await screen.findByRole('alert')).toHaveTextContent('Справочник временно недоступен')
  fireEvent.click(screen.getByRole('button', { name: 'Повторить' }))
  expect(await screen.findByRole('link', { name: 'Условный продукт' })).toBeInTheDocument()
  expect(screen.getByRole('searchbox', { name: 'Название продукта' })).toHaveValue('rice')
  expect(new URLSearchParams(window.location.search).get('page')).toBe('1')
  expect(fetchMock).toHaveBeenCalledTimes(2)
  for (const [input] of fetchMock.mock.calls) {
    expect(new URL(String(input), window.location.origin).searchParams.get('page')).toBe('1')
  }
})

it('при отсутствии совпадений позволяет сбросить поиск и вернуться к продуктам', async () => {
  window.history.replaceState(null, '', '/products?query=absent')
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(String(input), window.location.origin)
    return Response.json(url.searchParams.get('query') ? pageFixture() : pageFixture([productFixture()]))
  }))
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'Продукты не найдены' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Показать все продукты' }))
  expect(await screen.findByRole('link', { name: 'Условный продукт' })).toBeInTheDocument()
  expect(window.location.search).toBe('')
  expect(screen.getByRole('searchbox', { name: 'Название продукта' })).toHaveValue('')
})

it('предлагает первую страницу, если сохранённый номер вышел за пределы выдачи', async () => {
  window.history.replaceState(null, '', '/products?query=rice&page=100')
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(String(input), window.location.origin)
    return Response.json(url.searchParams.get('page') === '100'
      ? pageFixture([], { total: 1, page: 100 }) : pageFixture([productFixture()]))
  }))
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'На этой странице нет продуктов' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('link', { name: 'К первой странице' }))
  expect(await screen.findByRole('link', { name: 'Условный продукт' })).toBeInTheDocument()
  expect(screen.getByRole('searchbox', { name: 'Название продукта' })).toHaveValue('rice')
})

it('отбрасывает запоздавший ответ предыдущего поиска, даже если сервер не обработал отмену', async () => {
  window.history.replaceState(null, '', '/products?query=slow')
  let resolveSlow!: (response: Response) => void
  let slowSignal: AbortSignal | undefined
  const slow = new Promise<Response>((resolve) => { resolveSlow = resolve })
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockImplementation(async (input, options) => {
    const url = new URL(String(input), window.location.origin)
    if (url.searchParams.get('query') === 'slow') { slowSignal = options?.signal ?? undefined; return slow }
    return Response.json(pageFixture([productFixture({ name: 'Актуальный продукт' })]))
  }))
  render(<App />)
  expect(screen.getByRole('status')).toHaveTextContent('Загружаем продукты')
  fireEvent.change(screen.getByRole('searchbox', { name: 'Название продукта' }), { target: { value: 'fast' } })
  fireEvent.click(screen.getByRole('button', { name: 'Найти' }))
  expect(await screen.findByRole('link', { name: 'Актуальный продукт' })).toBeInTheDocument()
  expect(slowSignal?.aborted).toBe(true)
  await act(async () => { resolveSlow(Response.json(pageFixture([productFixture({ name: 'Устаревший продукт' })]))) })
  expect(screen.getByRole('link', { name: 'Актуальный продукт' })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Устаревший продукт' })).not.toBeInTheDocument()
})

it.each(['?page=-1', '?page=1.5', '?page=1000001', '?page=1&page=2', '?query=a&query=b', '?query=' + 'a'.repeat(201)])(
  'не отправляет некорректные параметры %s и позволяет их сбросить', async (search) => {
    window.history.replaceState(null, '', '/products' + search)
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json(pageFixture()))
    vi.stubGlobal('fetch', fetchMock)
    render(<App />)
    expect(screen.getByRole('alert')).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('link', { name: 'Сбросить параметры' }))
    expect(await screen.findByRole('heading', { name: 'Справочник пока пуст' })).toBeInTheDocument()
    expect(window.location.search).toBe('')
  },
)

it('показывает ошибку 404 в карточке и безопасный возврат к сохранённому поиску', async () => {
  window.history.replaceState(null, '', '/products/501?query=rice&page=1')
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockResolvedValue(Response.json({ message: 'Продукт не найден' }, { status: 404 })))
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'Продукт не найден' })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Вернуться к продуктам' })).toHaveAttribute('href', '/products?query=rice&page=1')
  expect(screen.queryByRole('button', { name: 'Повторить' })).not.toBeInTheDocument()
})

it.each(['abc', '0', '-1', '1.5', '9007199254740992'])(
  'не запрашивает карточку с некорректным ID %s', (id) => {
    window.history.replaceState(null, '', '/products/' + id)
    const fetchMock = vi.fn<typeof fetch>()
    vi.stubGlobal('fetch', fetchMock)
    render(<App />)
    expect(screen.getByRole('heading', { name: 'Некорректный номер продукта' })).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  },
)

it('не создаёт опасную ссылку и не выдумывает русский перевод продукта', async () => {
  window.history.replaceState(null, '', '/products/501')
  const product = productFixture({ nameRu: null, name: 'Fixture product raw' })
  product.source.url = 'javascript:alert(1)'
  vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockResolvedValue(Response.json(product)))
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'Fixture product raw' })).toBeInTheDocument()
  const source = within(screen.getByRole('region', { name: 'Источник данных продукта' }))
  expect(source.getByText('Тестовый источник')).toBeInTheDocument()
  expect(source.queryByRole('link')).not.toBeInTheDocument()
  expect(source.getByText(/Русское название пока не добавлено/)).toBeInTheDocument()
})

it('проверяет длинный запрос до отправки и повторно ищет по неизменённому корректному запросу', async () => {
  window.history.replaceState(null, '', '/products?query=rice')
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json(pageFixture([productFixture()])))
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  expect(await screen.findByRole('link', { name: 'Условный продукт' })).toBeInTheDocument()
  fireEvent.change(screen.getByRole('searchbox', { name: 'Название продукта' }), { target: { value: 'word '.repeat(21) } })
  fireEvent.click(screen.getByRole('button', { name: 'Найти' }))
  expect(screen.getByRole('alert')).toHaveTextContent('не больше 20 слов')
  expect(fetchMock).toHaveBeenCalledTimes(1)
  fireEvent.change(screen.getByRole('searchbox', { name: 'Название продукта' }), { target: { value: 'rice' } })
  fireEvent.click(screen.getByRole('button', { name: 'Найти' }))
  expect(await screen.findByRole('link', { name: 'Условный продукт' })).toBeInTheDocument()
  expect(fetchMock).toHaveBeenCalledTimes(2)
})

it('повторяет загрузку карточки после ошибки, показывая подтверждённое состояние из API', async () => {
  window.history.replaceState(null, '', '/products/501')
  const fetchMock = vi.fn<typeof fetch>()
    .mockResolvedValueOnce(Response.json({ message: 'Повтори запрос' }, { status: 503 }))
    .mockImplementation(async () => Response.json(productFixture({ state: 'DRY', stateConfirmed: true })))
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  expect(await screen.findByRole('alert')).toHaveTextContent('Повтори запрос')
  fireEvent.click(screen.getByRole('button', { name: 'Повторить' }))
  expect(await screen.findByRole('heading', { name: 'Условный продукт' })).toBeInTheDocument()
  expect(screen.getByText('Сухой')).toBeInTheDocument()
  expect(screen.queryByText('Состояние не подтверждено')).not.toBeInTheDocument()
})
