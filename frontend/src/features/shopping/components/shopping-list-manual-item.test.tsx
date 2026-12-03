import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import App from '../../../App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

it('добавляет продукт с количеством и единицей в пустой список покупок', async () => {
  window.history.replaceState(null, '', '/shopping-list')
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
    const url = String(input)
    if (url === '/api/shopping-list') {
      return Response.json({ items: [] })
    }
    if (url === '/api/recipes/form-options') {
      return Response.json({
        difficulties: [], statuses: [], origins: [], substitutionTypes: [],
        equipment: [], cookingMethods: [], cuisines: [],
        measurementUnits: [
          { value: 'PIECE', name: 'шт.' },
          { value: 'LITER', name: 'л' },
        ],
      })
    }
    if (url === '/api/shopping-list/items' && init?.method === 'POST') {
      return Response.json({
        items: [{ id: 7, ingredientName: 'Молоко', amount: '1.5', unit: 'л', purchased: false }],
      }, { status: 201 })
    }
    throw new Error('Неожиданный запрос ' + url)
  })
  vi.stubGlobal('fetch', fetchMock)

  render(<App />)

  expect(await screen.findByText('Список пока пуст')).toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('button', { name: 'Добавить продукт' })).toBeEnabled())
  fireEvent.change(screen.getByLabelText('Название продукта'), { target: { value: 'Молоко' } })
  fireEvent.change(screen.getByLabelText('Количество'), { target: { value: '1.5' } })
  fireEvent.change(screen.getByLabelText('Единица измерения'), { target: { value: 'LITER' } })
  fireEvent.click(screen.getByRole('button', { name: 'Добавить продукт' }))

  expect(await screen.findByText('Молоко')).toBeInTheDocument()
  expect(screen.getByText('1.5 л')).toBeInTheDocument()
  await waitFor(() => {
    const request = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/shopping-list/items' && init?.method === 'POST',
    )
    expect(request).toBeDefined()
    expect(JSON.parse(String(request?.[1]?.body))).toEqual({
      ingredientName: 'Молоко', amount: 1.5, unit: 'LITER',
    })
  })
})

it('показывает ошибки пустого названия и нулевого количества до отправки', async () => {
  const fetchMock = prepareApi()
  render(<App />)
  await waitFor(() => expect(screen.getByRole('button', { name: 'Добавить продукт' })).toBeEnabled())

  fireEvent.change(screen.getByLabelText('Количество'), { target: { value: '0' } })
  fireEvent.click(screen.getByRole('button', { name: 'Добавить продукт' }))

  expect(screen.getByLabelText('Название продукта')).toHaveAttribute('aria-invalid', 'true')
  expect(screen.getByLabelText('Количество')).toHaveAttribute('aria-invalid', 'true')
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})

it('сохраняет ввод при серверной ошибке и повторяет добавление с десятичной запятой', async () => {
  let attempts = 0
  prepareApi(() => {
    attempts++
    return attempts === 1
      ? Response.json({ fieldErrors: { amount: 'Проверь количество продукта' } }, { status: 400 })
      : Response.json({
          items: [{ id: 7, ingredientName: 'Молоко', amount: '1.5', unit: 'л', purchased: false }],
        }, { status: 201 })
  })
  render(<App />)
  await waitFor(() => expect(screen.getByRole('button', { name: 'Добавить продукт' })).toBeEnabled())
  fireEvent.change(screen.getByLabelText('Название продукта'), { target: { value: 'Молоко' } })
  fireEvent.change(screen.getByLabelText('Количество'), { target: { value: '1,5' } })
  fireEvent.change(screen.getByLabelText('Единица измерения'), { target: { value: 'LITER' } })
  fireEvent.click(screen.getByRole('button', { name: 'Добавить продукт' }))

  expect(await screen.findByText('Проверь количество продукта')).toBeInTheDocument()
  expect(screen.getByLabelText('Название продукта')).toHaveValue('Молоко')
  expect(screen.getByLabelText('Количество')).toHaveValue('1,5')
  fireEvent.click(screen.getByRole('button', { name: 'Добавить продукт' }))

  expect(await screen.findByText('Молоко')).toBeInTheDocument()
  expect(screen.getByLabelText('Название продукта')).toHaveValue('')
  expect(screen.getByLabelText('Количество')).toHaveValue('1')
  expect(attempts).toBe(2)
})

function prepareApi(postResponse = () => Response.json({ items: [] }, { status: 201 })) {
  window.history.replaceState(null, '', '/shopping-list')
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
    if (String(input) === '/api/shopping-list/items' && init?.method === 'POST') {
      return postResponse()
    }
    if (String(input) === '/api/recipes/form-options') {
      return Response.json({
        measurementUnits: [{ value: 'PIECE', name: 'шт.' }, { value: 'LITER', name: 'л' }],
      })
    }
    return Response.json({ items: [] })
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}
