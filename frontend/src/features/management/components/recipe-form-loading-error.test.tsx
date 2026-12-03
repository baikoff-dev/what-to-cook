import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import App from '../../../App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

it.each(['/recipes/new', '/recipes/42/edit'])(
  'показывает ошибку на маршруте %s и открывает форму после восстановления соединения',
  async (path) => {
    window.history.replaceState(null, '', path)
    vi.stubGlobal(
      'fetch',
      vi.fn<typeof fetch>().mockRejectedValue(new Error('Нет соединения с сервером')),
    )

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Форма не загрузилась' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Нет соединения с сервером')
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeEnabled()
    expect(screen.queryByText('Загружаем форму рецепта...')).not.toBeInTheDocument()

    vi.stubGlobal(
      'fetch',
      vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/api/recipes/form-options') {
          return new Response(JSON.stringify(formOptions))
        }
        if (String(input) === '/api/recipes/42/edit') {
          return new Response(JSON.stringify(editRecipe))
        }
        throw new Error('Неожиданный запрос ' + String(input))
      }),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }))

    expect(
      await screen.findByRole('heading', {
        name: path === '/recipes/new' ? 'Новый рецепт' : 'Редактирование рецепта',
      }),
    ).toBeInTheDocument()
    expect(screen.getByLabelText('Название на русском')).toHaveValue(
      path === '/recipes/new' ? '' : 'Рис с овощами',
    )
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  },
)

const formOptions = {
  difficulties: [{ value: 'EASY', name: 'Легко' }],
  statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
  origins: [{ value: 'PERSONAL', name: 'Личный' }],
  measurementUnits: [{ value: 'GRAM', name: 'г' }],
  substitutionTypes: [{ value: 'CLOSE', name: 'Близкая замена' }],
  equipment: [{ id: 1, name: 'Плита' }],
  cookingMethods: [{ id: 2, name: 'Варка' }],
  cuisines: [{ id: 3, name: 'Домашняя' }],
}

const editRecipe = {
  id: 42,
  version: 1,
  nameRu: 'Рис с овощами',
  nameEn: null,
  description: 'Простой рис с овощами.',
  servings: 2,
  preparationMinutes: 10,
  cookingMinutes: 20,
  difficulty: 'EASY',
  status: 'UNTESTED',
  cuisineId: 3,
  origin: 'PERSONAL',
  sourceName: null,
  sourceUrl: null,
  videoUrl: null,
  personalNotes: null,
  equipmentIds: [1],
  cookingMethodIds: [2],
  ingredients: [{ name: 'Рис', amount: 150, unit: 'GRAM', optional: false }],
  substitutions: [],
  steps: [{ id: 9, instruction: 'Промыть рис.', imageUrl: null }],
  mainImageUrl: null,
}
