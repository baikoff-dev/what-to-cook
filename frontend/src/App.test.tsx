import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import App from './App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

describe('технический экран frontend', () => {
  it('показывает готовую основу и направление следующего шага', () => {
    render(<App />)

    expect(
      screen.getByRole('heading', { name: /выбирай блюдо/i }),
    ).toBeInTheDocument()
    expect(screen.getByText('React + TypeScript')).toBeInTheDocument()
    expect(screen.getByText(/React получает реальные данные Spring Boot/i)).toBeInTheDocument()
  })
})

describe('каталог рецептов', () => {
  it('загружает рецепты из backend и показывает их пользователю', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      if (String(input) === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }

      return response({
        items: [
          {
            id: 1,
            name: 'Гречка с тушёной курицей',
            englishName: 'Buckwheat with stewed chicken',
            description: 'Сытное блюдо из гречки, куриного филе и овощей.',
            coverUrl: '/images/recipes/buckwheat-with-chicken.jpg',
            totalMinutes: 50,
            servings: 2,
            difficulty: 'Легко',
            status: 'Не проверен',
            cuisine: 'Восточнославянская',
            origin: 'Личный',
            favorite: false,
            restrictionWarnings: [],
          },
        ],
        total: 1,
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', {
        name: 'Гречка с тушёной курицей',
      }),
    ).toBeInTheDocument()
    expect(screen.getByText('50 мин')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes')
  })

  it('применяет выбранные фильтры и показывает найденные рецепты', async () => {
    const initialCatalog = {
      items: [
        recipe({ id: 1, name: 'Гречка с тушёной курицей' }),
        recipe({ id: 2, name: 'Белорусские драники' }),
      ],
      total: 2,
    }
    const filteredCatalog = {
      items: [recipe({ id: 1, name: 'Гречка с тушёной курицей' })],
      total: 1,
    }
    const filterOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 1, name: 'Тушение' }],
      cuisines: [{ id: 1, name: 'Восточнославянская' }],
      origins: [{ value: 'CLASSIC', name: 'Классический' }],
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response(filterOptions)
      }
      if (url.startsWith('/api/recipes?')) {
        return response(filteredCatalog)
      }
      return response(initialCatalog)
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Белорусские драники' }),
    ).toBeInTheDocument()

    fireEvent.change(
      screen.getByRole('searchbox', { name: 'Название или ингредиент' }),
      { target: { value: 'гречка' } },
    )
    fireEvent.change(screen.getByRole('spinbutton', { name: 'Не дольше, минут' }), {
      target: { value: '50' },
    })
    fireEvent.change(screen.getByRole('combobox', { name: 'Сложность' }), {
      target: { value: 'EASY' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Найти' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes?query=%D0%B3%D1%80%D0%B5%D1%87%D0%BA%D0%B0&maxMinutes=50&difficulty=EASY',
      )
    })
    expect(
      await screen.findByRole('heading', { name: 'Гречка с тушёной курицей' }),
    ).toBeInTheDocument()
    expect(
      screen.queryByRole('heading', { name: 'Белорусские драники' }),
    ).not.toBeInTheDocument()
    expect(screen.getByText('Всего: 1')).toBeInTheDocument()
  })
})

describe('страница рецепта', () => {
  it('открывает рецепт из каталога и пересчитывает ингредиенты на выбранное число порций', async () => {
    const catalogRecipe = recipe({
      id: 1,
      name: 'Гречка с тушёной курицей',
    })
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipes/1') {
        return response(recipeDetails(2, '300'))
      }
      if (url === '/api/recipes/1?servings=4') {
        return response(recipeDetails(4, '600'))
      }
      return response({ items: [catalogRecipe], total: 1 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(
      await screen.findByRole('link', { name: 'Гречка с тушёной курицей' }),
    )

    expect(
      await screen.findByRole('heading', { name: 'Ингредиенты' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1')
    expect(screen.getByText('300 г')).toBeInTheDocument()

    fireEvent.change(screen.getByRole('spinbutton', { name: 'Порций' }), {
      target: { value: '4' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Пересчитать' }))

    expect(await screen.findByText('600 г')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1?servings=4')
  })

  it('добавляет продукты на выбранное число порций и открывает список покупок', async () => {
    window.history.replaceState(null, '', '/recipes/1')
    const shoppingList = {
      items: [
        {
          id: 1,
          ingredientName: 'Куриное филе',
          amount: '300',
          unit: 'г',
          purchased: false,
        },
        {
          id: 2,
          ingredientName: 'Гречка',
          amount: '160',
          unit: 'г',
          purchased: false,
        },
      ],
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/1') return response(recipeDetails(2, '300'))
      if (url === '/api/shopping-list/recipes/1' && init?.method === 'POST') {
        return response(shoppingList)
      }
      if (url === '/api/shopping-list') return response(shoppingList)
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(
      await screen.findByRole('button', { name: 'Добавить в список покупок' }),
    )

    expect(fetchMock).toHaveBeenCalledWith('/api/shopping-list/recipes/1', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ servings: 2 }),
    })
    const shoppingListLink = await screen.findByRole('link', {
      name: 'Открыть список покупок',
    })
    fireEvent.click(shoppingListLink)

    expect(
      await screen.findByRole('heading', { name: 'Список покупок' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Куриное филе')).toBeInTheDocument()
    expect(screen.getByText('300 г')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/shopping-list')
    expect(window.location.pathname).toBe('/shopping-list')
  })

  it('управляет покупками без перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/shopping-list')
    let items = [
      {
        id: 1,
        ingredientName: 'Молоко',
        amount: '1',
        unit: 'л',
        purchased: false,
      },
      {
        id: 2,
        ingredientName: 'Хлеб',
        amount: '1',
        unit: 'шт.',
        purchased: false,
      },
    ]
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/shopping-list/items/1' && init?.method === 'PUT') {
        const request = JSON.parse(String(init.body)) as { purchased: boolean }
        items = items
          .map((item) =>
            item.id === 1 ? { ...item, purchased: request.purchased } : item,
          )
          .sort((left, right) => Number(left.purchased) - Number(right.purchased))
        return response({ items })
      }
      if (url === '/api/shopping-list/items/2' && init?.method === 'DELETE') {
        items = items.filter((item) => item.id !== 2)
        return response({})
      }
      if (url === '/api/shopping-list' && init?.method === 'DELETE') {
        items = []
        return response({})
      }
      if (url === '/api/shopping-list') return response({ items })
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(await screen.findByText('Осталось 2 из 2')).toBeInTheDocument()

    fireEvent.click(
      screen.getByRole('checkbox', { name: 'Отметить купленным: Молоко' }),
    )

    await waitFor(() => {
      expect(
        screen.getByRole('checkbox', { name: 'Отметить купленным: Молоко' }),
      ).toBeChecked()
    })
    expect(screen.getByText('Осталось 1 из 2')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/shopping-list/items/1', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ purchased: true }),
    })

    fireEvent.click(
      screen.getByRole('button', { name: 'Удалить из списка: Хлеб' }),
    )

    await waitFor(() => expect(screen.queryByText('Хлеб')).not.toBeInTheDocument())
    expect(screen.getByText('Осталось 0 из 1')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Очистить список' }))
    expect(screen.getByText('Очистить весь список покупок?')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Да, очистить' }))

    expect(await screen.findByText('Список пока пуст')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/shopping-list', {
      method: 'DELETE',
    })
  })

  it('добавляет рецепт в избранное и удаляет его без перезагрузки страницы', async () => {
    let favorite = false
    const catalogRecipe = recipe({
      id: 1,
      name: 'Гречка с тушёной курицей',
    })
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipes/1/favorite' && init?.method === 'PUT') {
        favorite = true
        return response({ favorite })
      }
      if (url === '/api/recipes/1/favorite' && init?.method === 'DELETE') {
        favorite = false
        return response({ favorite })
      }
      if (url === '/api/recipes/1') {
        return response(recipeDetails(2, '300', favorite))
      }
      return response({ items: [catalogRecipe], total: 1 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)
    fireEvent.click(
      await screen.findByRole('link', { name: 'Гречка с тушёной курицей' }),
    )

    const addButton = await screen.findByRole('button', {
      name: 'Добавить в избранное',
    })
    fireEvent.click(addButton)

    expect(
      await screen.findByRole('button', { name: 'В избранном' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/favorite', {
      method: 'PUT',
    })

    fireEvent.click(screen.getByRole('button', { name: 'В избранном' }))

    expect(
      await screen.findByRole('button', { name: 'Добавить в избранное' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/favorite', {
      method: 'DELETE',
    })
  })
})

describe('страница избранного', () => {
  it('открывает избранные рецепты и удаляет карточку без перехода в старый интерфейс', async () => {
    let favorite = true
    const favoriteRecipe = {
      ...recipe({ id: 1, name: 'Гречка с тушёной курицей' }),
      favorite: true,
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipes/favorites') {
        return response({
          items: favorite ? [favoriteRecipe] : [],
          total: favorite ? 1 : 0,
        })
      }
      if (url === '/api/recipes/1/favorite' && init?.method === 'DELETE') {
        favorite = false
        return response({ favorite })
      }
      return response({ items: [favoriteRecipe], total: 1 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)
    fireEvent.click(await screen.findByRole('link', { name: 'Избранное' }))

    expect(
      await screen.findByRole('heading', { name: 'Избранные рецепты' }),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Гречка с тушёной курицей' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/favorites')

    fireEvent.click(
      screen.getByRole('button', { name: 'Удалить из избранного' }),
    )

    expect(
      await screen.findByText('В избранном пока нет рецептов'),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/favorite', {
      method: 'DELETE',
    })
  })
})

describe('история приготовления', () => {
  it('записывает приготовление, показывает его в истории и удаляет без старого интерфейса', async () => {
    const catalogRecipe = recipe({
      id: 1,
      name: 'Гречка с тушёной курицей',
    })
    let historyItems: Array<{
      id: number
      recipeId: number
      recipeName: string
      cookedOn: string
      rating: number | null
      note: string | null
      archived: boolean
    }> = []
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipes/1') {
        return response(recipeDetails(2, '300'))
      }
      if (url === '/api/recipes/1/cookings' && init?.method === 'POST') {
        historyItems = [
          {
            id: 41,
            recipeId: 1,
            recipeName: 'Гречка с тушёной курицей',
            cookedOn: '2026-11-18',
            rating: 4,
            note: 'Добавить меньше соли',
            archived: false,
          },
        ]
        return response({ id: 41 })
      }
      if (url === '/api/cooking-history' && init === undefined) {
        return response({ items: historyItems, total: historyItems.length })
      }
      if (url === '/api/cooking-history/41' && init?.method === 'DELETE') {
        historyItems = []
        return response(null)
      }
      return response({ items: [catalogRecipe], total: 1 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)
    fireEvent.click(
      await screen.findByRole('link', { name: 'Гречка с тушёной курицей' }),
    )
    fireEvent.click(
      await screen.findByRole('link', { name: 'Отметить приготовленным' }),
    )

    expect(
      await screen.findByRole('heading', { name: 'Отметить приготовление' }),
    ).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Дата приготовления'), {
      target: { value: '2026-11-18' },
    })
    fireEvent.change(screen.getByRole('combobox', { name: 'Оценка' }), {
      target: { value: '4' },
    })
    fireEvent.change(screen.getByLabelText('Заметка'), {
      target: { value: 'Добавить меньше соли' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Добавить в историю' }))

    expect(
      await screen.findByRole('heading', { name: 'История приготовления' }),
    ).toBeInTheDocument()
    expect(await screen.findByText('Гречка с тушёной курицей')).toBeInTheDocument()
    expect(screen.getByText('18.11.2026')).toBeInTheDocument()
    expect(screen.getByText('Оценка: 4 из 5')).toBeInTheDocument()
    expect(screen.getByText('Добавить меньше соли')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/cookings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        cookedOn: '2026-11-18',
        rating: 4,
        note: 'Добавить меньше соли',
      }),
    })

    fireEvent.click(
      screen.getByRole('button', {
        name: 'Удалить запись о приготовлении: Гречка с тушёной курицей',
      }),
    )

    expect(
      await screen.findByText('История пока пуста'),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/cooking-history/41', {
      method: 'DELETE',
    })
  })
})

describe('архив рецептов', () => {
  it('архивирует рецепт, показывает его в архиве и восстанавливает без старого интерфейса', async () => {
    const catalogRecipe = recipe({
      id: 1,
      name: 'Гречка с тушёной курицей',
    })
    let archived = false
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipes/1') {
        return response(recipeDetails(2, '300'))
      }
      if (url === '/api/recipes/1/archive' && init?.method === 'PUT') {
        archived = true
        return response({ archived })
      }
      if (url === '/api/recipes/archive') {
        return response({
          items: archived
            ? [{ ...catalogRecipe, status: 'В архиве' }]
            : [],
          total: archived ? 1 : 0,
        })
      }
      if (url === '/api/recipes/1/archive' && init?.method === 'DELETE') {
        archived = false
        return response({ archived })
      }
      return response({ items: [catalogRecipe], total: 1 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)
    const archiveShortcut = await screen.findByRole('link', { name: 'Архив' })
    expect(archiveShortcut).toHaveAttribute('href', '/recipes/archive')

    fireEvent.click(
      await screen.findByRole('link', { name: 'Гречка с тушёной курицей' }),
    )
    fireEvent.click(
      await screen.findByRole('button', { name: 'Перенести в архив' }),
    )

    expect(
      await screen.findByRole('heading', { name: 'Архив рецептов' }),
    ).toBeInTheDocument()
    expect(await screen.findByText('Гречка с тушёной курицей')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/archive', {
      method: 'PUT',
    })

    fireEvent.click(
      screen.getByRole('button', {
        name: 'Восстановить рецепт: Гречка с тушёной курицей',
      }),
    )

    expect(await screen.findByText('В архиве пока нет рецептов')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/1/archive', {
      method: 'DELETE',
    })
  })
})

describe('управление рецептами', () => {
  it('создаёт полный рецепт в React и открывает его карточку', async () => {
    window.history.replaceState(null, '', '/recipes/new')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [
        { value: 'CLOSE', name: 'Близкая к классическому рецепту' },
      ],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') {
        return response(formOptions)
      }
      if (url === '/api/recipes' && init?.method === 'POST') {
        return response({ id: 42 })
      }
      if (url === '/api/recipes/42') {
        return response({ ...recipeDetails(2, '150'), id: 42, name: 'Рис с овощами' })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Новый рецепт' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipes/form-options')

    fireEvent.change(screen.getByLabelText('Название на русском'), {
      target: { value: 'Рис с овощами' },
    })
    fireEvent.change(screen.getByLabelText('Описание'), {
      target: { value: 'Простой рис с сезонными овощами.' },
    })
    fireEvent.change(screen.getByLabelText('Кухня'), {
      target: { value: '3' },
    })
    fireEvent.click(screen.getByLabelText('Электрическая плита'))
    fireEvent.click(screen.getByLabelText('Варка'))
    fireEvent.change(screen.getByLabelText('Ингредиент 1'), {
      target: { value: 'Рис' },
    })
    fireEvent.change(screen.getByLabelText('Количество ингредиента 1'), {
      target: { value: '150' },
    })
    fireEvent.change(screen.getByLabelText('Шаг 1'), {
      target: { value: 'Промыть рис и сварить до готовности.' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить рецепт' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes',
        expect.objectContaining({
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
        }),
      )
    })
    const createCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes' && init?.method === 'POST',
    )
    const payload = JSON.parse(String(createCall?.[1]?.body))
    expect(payload).toMatchObject({
      nameRu: 'Рис с овощами',
      description: 'Простой рис с сезонными овощами.',
      cuisineId: 3,
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [{ name: 'Рис', amount: 150, unit: 'GRAM' }],
      steps: [{ instruction: 'Промыть рис и сварить до готовности.' }],
    })
    await waitFor(() => {
      expect(window.location.pathname).toBe('/recipes/42')
    })
  })

  it('загружает существующий рецепт и сохраняет изменения без потери вложенных данных', async () => {
    window.history.replaceState(null, '', '/recipes/42/edit')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [
        { value: 'CLOSE', name: 'Близкая к классическому рецепту' },
      ],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const editRecipe = {
      id: 42,
      version: 7,
      nameRu: 'Рис с овощами',
      nameEn: 'Rice with vegetables',
      description: 'Простой рис с сезонными овощами.',
      servings: 2,
      preparationMinutes: 10,
      cookingMinutes: 30,
      difficulty: 'EASY',
      status: 'UNTESTED',
      cuisineId: 3,
      origin: 'PERSONAL',
      sourceName: 'Домашний рецепт',
      sourceUrl: '',
      videoUrl: '',
      personalNotes: 'Не переварить рис',
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [
        { name: 'Рис', amount: 150, unit: 'GRAM', optional: false },
      ],
      substitutions: [
        {
          originalIngredientName: 'Рис',
          substituteIngredientName: 'Булгур',
          amount: 150,
          unit: 'GRAM',
          type: 'CLOSE',
          impactNote: 'Текстура станет более рассыпчатой',
        },
      ],
      steps: [
        {
          id: 9,
          instruction: 'Промыть рис.',
          imageUrl: '/images/recipes/rice-step.jpg',
        },
      ],
      mainImageUrl: '/images/recipes/rice.jpg',
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') {
        return response(formOptions)
      }
      if (url === '/api/recipes/42/edit') {
        return response(editRecipe)
      }
      if (url === '/api/recipes/42' && init?.method === 'PUT') {
        return response({ id: 42 })
      }
      if (url === '/api/recipes/42') {
        return response({ ...recipeDetails(2, '150'), id: 42, name: 'Рис с овощами и зеленью' })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Редактирование рецепта' }),
    ).toBeInTheDocument()
    expect(screen.getByLabelText('Название на русском')).toHaveValue('Рис с овощами')
    expect(screen.getByLabelText('Ингредиент 1')).toHaveValue('Рис')
    expect(screen.getByLabelText('Ингредиент для замены 1')).toHaveValue('Булгур')
    expect(screen.getByLabelText('Шаг 1')).toHaveValue('Промыть рис.')
    expect(screen.getByText('Текущая обложка сохранится')).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Название на русском'), {
      target: { value: 'Рис с овощами и зеленью' },
    })
    fireEvent.change(screen.getByLabelText('Шаг 1'), {
      target: { value: 'Промыть рис и сварить до готовности.' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes/42',
        expect.objectContaining({
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
        }),
      )
    })
    const updateCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes/42' && init?.method === 'PUT',
    )
    const payload = JSON.parse(String(updateCall?.[1]?.body))
    expect(payload).toMatchObject({
      version: 7,
      nameRu: 'Рис с овощами и зеленью',
      ingredients: [{ name: 'Рис', amount: 150, unit: 'GRAM' }],
      substitutions: [{ substituteIngredientName: 'Булгур' }],
      steps: [{ id: 9, instruction: 'Промыть рис и сварить до готовности.' }],
    })
    await waitFor(() => {
      expect(window.location.pathname).toBe('/recipes/42')
    })
  })

  it('показывает предпросмотр и отправляет новую обложку вместе с изменениями рецепта', async () => {
    window.history.replaceState(null, '', '/recipes/42/edit')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [{ value: 'CLOSE', name: 'Близкая замена' }],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const editRecipe = {
      id: 42,
      version: 7,
      nameRu: 'Рис с овощами',
      nameEn: 'Rice with vegetables',
      description: 'Простой рис с сезонными овощами.',
      servings: 2,
      preparationMinutes: 10,
      cookingMinutes: 30,
      difficulty: 'EASY',
      status: 'UNTESTED',
      cuisineId: 3,
      origin: 'PERSONAL',
      sourceName: '',
      sourceUrl: '',
      videoUrl: '',
      personalNotes: '',
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [
        { name: 'Рис', amount: 150, unit: 'GRAM', optional: false },
      ],
      substitutions: [],
      steps: [{ id: 9, instruction: 'Промыть рис.', imageUrl: null }],
      mainImageUrl: '/images/recipes/old-rice.jpg',
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') return response(formOptions)
      if (url === '/api/recipes/42/edit') return response(editRecipe)
      if (url === '/api/recipes/42' && init?.method === 'PUT') return response({ id: 42 })
      if (url === '/api/recipes/42') return response(recipeDetails(2, '150'))
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Редактирование рецепта' }),
    ).toBeInTheDocument()

    const newCover = new File(['new cover'], 'new-cover.png', { type: 'image/png' })
    fireEvent.change(screen.getByLabelText('Новая обложка'), {
      target: { files: [newCover] },
    })

    expect(
      await screen.findByRole('img', { name: 'Предпросмотр новой обложки' }),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes/42',
        expect.objectContaining({ method: 'PUT', body: expect.any(FormData) }),
      )
    })
    const updateCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes/42' && init?.method === 'PUT',
    )
    const body = updateCall?.[1]?.body as FormData
    expect(body.get('mainImage')).toBe(newCover)
    expect(body.get('recipe')).toBeInstanceOf(Blob)
  })

  it('помечает текущую обложку на удаление и удаляет её только при сохранении', async () => {
    window.history.replaceState(null, '', '/recipes/42/edit')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [{ value: 'CLOSE', name: 'Близкая замена' }],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const editRecipe = {
      id: 42,
      version: 7,
      nameRu: 'Рис с овощами',
      nameEn: 'Rice with vegetables',
      description: 'Простой рис с сезонными овощами.',
      servings: 2,
      preparationMinutes: 10,
      cookingMinutes: 30,
      difficulty: 'EASY',
      status: 'UNTESTED',
      cuisineId: 3,
      origin: 'PERSONAL',
      sourceName: '',
      sourceUrl: '',
      videoUrl: '',
      personalNotes: '',
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [
        { name: 'Рис', amount: 150, unit: 'GRAM', optional: false },
      ],
      substitutions: [],
      steps: [{ id: 9, instruction: 'Промыть рис.', imageUrl: null }],
      mainImageUrl: '/images/recipes/old-rice.jpg',
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') return response(formOptions)
      if (url === '/api/recipes/42/edit') return response(editRecipe)
      if (url === '/api/recipes/42' && init?.method === 'PUT') return response({ id: 42 })
      if (url === '/api/recipes/42') return response(recipeDetails(2, '150'))
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('img', { name: 'Текущая обложка рецепта Рис с овощами' }),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Удалить обложку' }))

    expect(screen.getByText('Обложка будет удалена после сохранения')).toBeInTheDocument()
    expect(
      screen.queryByRole('img', { name: 'Текущая обложка рецепта Рис с овощами' }),
    ).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes/42',
        expect.objectContaining({ method: 'PUT' }),
      )
    })
    const updateCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes/42' && init?.method === 'PUT',
    )
    const payload = JSON.parse(String(updateCall?.[1]?.body))
    expect(payload.removeMainImage).toBe(true)
  })

  it('показывает предпросмотр и отправляет изображение выбранного шага при сохранении', async () => {
    window.history.replaceState(null, '', '/recipes/42/edit')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [{ value: 'CLOSE', name: 'Близкая замена' }],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const editRecipe = {
      id: 42,
      version: 7,
      nameRu: 'Рис с овощами',
      nameEn: 'Rice with vegetables',
      description: 'Простой рис с сезонными овощами.',
      servings: 2,
      preparationMinutes: 10,
      cookingMinutes: 30,
      difficulty: 'EASY',
      status: 'UNTESTED',
      cuisineId: 3,
      origin: 'PERSONAL',
      sourceName: '',
      sourceUrl: '',
      videoUrl: '',
      personalNotes: '',
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [
        { name: 'Рис', amount: 150, unit: 'GRAM', optional: false },
      ],
      substitutions: [],
      steps: [{ id: 9, instruction: 'Промыть рис.', imageUrl: null }],
      mainImageUrl: null,
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') return response(formOptions)
      if (url === '/api/recipes/42/edit') return response(editRecipe)
      if (url === '/api/recipes/42' && init?.method === 'PUT') return response({ id: 42 })
      if (url === '/api/recipes/42') return response(recipeDetails(2, '150'))
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Редактирование рецепта' }),
    ).toBeInTheDocument()

    const stepImage = new File(['step image'], 'step-1.png', { type: 'image/png' })
    fireEvent.change(screen.getByLabelText('Новое изображение шага 1'), {
      target: { files: [stepImage] },
    })

    expect(
      await screen.findByRole('img', { name: 'Предпросмотр изображения шага 1' }),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes/42',
        expect.objectContaining({ method: 'PUT', body: expect.any(FormData) }),
      )
    })
    const updateCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes/42' && init?.method === 'PUT',
    )
    const body = updateCall?.[1]?.body as FormData
    expect(body.getAll('stepImages')).toEqual([stepImage])
    expect(body.get('stepImageIndexes')).toBeInstanceOf(Blob)
    expect(body.get('recipe')).toBeInstanceOf(Blob)
  })

  it('помечает изображение шага на удаление и удаляет его только при сохранении', async () => {
    window.history.replaceState(null, '', '/recipes/42/edit')
    const formOptions = {
      difficulties: [{ value: 'EASY', name: 'Легко' }],
      statuses: [{ value: 'UNTESTED', name: 'Не проверен' }],
      origins: [{ value: 'PERSONAL', name: 'Личный' }],
      measurementUnits: [{ value: 'GRAM', name: 'г' }],
      substitutionTypes: [{ value: 'CLOSE', name: 'Близкая замена' }],
      equipment: [{ id: 1, name: 'Электрическая плита' }],
      cookingMethods: [{ id: 2, name: 'Варка' }],
      cuisines: [{ id: 3, name: 'Восточнославянская' }],
    }
    const editRecipe = {
      id: 42,
      version: 7,
      nameRu: 'Рис с овощами',
      nameEn: 'Rice with vegetables',
      description: 'Простой рис с сезонными овощами.',
      servings: 2,
      preparationMinutes: 10,
      cookingMinutes: 30,
      difficulty: 'EASY',
      status: 'UNTESTED',
      cuisineId: 3,
      origin: 'PERSONAL',
      sourceName: '',
      sourceUrl: '',
      videoUrl: '',
      personalNotes: '',
      equipmentIds: [1],
      cookingMethodIds: [2],
      ingredients: [
        { name: 'Рис', amount: 150, unit: 'GRAM', optional: false },
      ],
      substitutions: [],
      steps: [
        {
          id: 9,
          instruction: 'Промыть рис.',
          imageUrl: '/user-images/recipes/42/step-1.png',
        },
      ],
      mainImageUrl: null,
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/recipes/form-options') return response(formOptions)
      if (url === '/api/recipes/42/edit') return response(editRecipe)
      if (url === '/api/recipes/42' && init?.method === 'PUT') return response({ id: 42 })
      if (url === '/api/recipes/42') return response(recipeDetails(2, '150'))
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('img', { name: 'Текущее изображение шага 1' }),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Удалить изображение шага 1' }))

    expect(
      screen.getByText('Изображение шага 1 будет удалено после сохранения'),
    ).toBeInTheDocument()
    expect(
      screen.queryByRole('img', { name: 'Текущее изображение шага 1' }),
    ).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/recipes/42',
        expect.objectContaining({ method: 'PUT' }),
      )
    })
    const updateCall = fetchMock.mock.calls.find(
      ([input, init]) => String(input) === '/api/recipes/42' && init?.method === 'PUT',
    )
    const payload = JSON.parse(String(updateCall?.[1]?.body))
    expect(payload.steps[0].removeImage).toBe(true)
  })
})

describe('ограничения по ингредиентам', () => {
  it('открывает из каталога React-страницу с действующими правилами', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/ingredient-restrictions') {
        return response({
          ingredients: [
            { id: 1, name: 'Картофель' },
            { id: 2, name: 'Паприка' },
          ],
          modes: [
            { value: 'WARN', name: 'Предупреждать' },
            { value: 'EXCLUDE', name: 'Исключать' },
          ],
          rules: [
            {
              ingredientId: 1,
              ingredientName: 'Картофель',
              mode: 'EXCLUDE',
              modeName: 'Исключать',
              note: 'Не предлагать блюда с картофелем',
            },
            {
              ingredientId: 2,
              ingredientName: 'Паприка',
              mode: 'WARN',
              modeName: 'Предупреждать',
              note: 'Можно редко',
            },
          ],
          total: 2,
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    const restrictionsLink = await screen.findByRole('link', {
      name: 'Ограничения',
    })
    expect(restrictionsLink).toHaveAttribute('href', '/preferences/restrictions')
    fireEvent.click(restrictionsLink)

    expect(
      await screen.findByRole('heading', {
        name: 'Ограничения по ингредиентам',
      }),
    ).toBeInTheDocument()
    expect(screen.getByText('Всего: 2')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Картофель' })).toBeInTheDocument()
    expect(screen.getByText('Не предлагать блюда с картофелем')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Паприка' })).toBeInTheDocument()
    expect(screen.getByText('Можно редко')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/ingredient-restrictions')
  })

  it('переходит из предупреждения в карточке рецепта к настройке ограничений', async () => {
    window.history.replaceState(null, '', '/recipes/1')
    const restrictedRecipe = {
      ...recipeDetails(2, '300'),
      excludedByRestriction: true,
      restrictionWarnings: [
        {
          ingredientName: 'Куриное филе',
          modeName: 'Исключать',
          note: 'Временно не использовать',
          optional: false,
        },
      ],
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/1') return response(restrictedRecipe)
      if (url === '/api/ingredient-restrictions') {
        return response({
          ingredients: [{ id: 1, name: 'Куриное филе' }],
          modes: [
            { value: 'WARN', name: 'Предупреждать' },
            { value: 'EXCLUDE', name: 'Исключать' },
          ],
          rules: [
            {
              ingredientId: 1,
              ingredientName: 'Куриное филе',
              mode: 'EXCLUDE',
              modeName: 'Исключать',
              note: 'Временно не использовать',
            },
          ],
          total: 1,
        })
      }
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Рецепт исключён личным правилом' }),
    ).toBeInTheDocument()
    const restrictionsLink = screen.getByRole('link', {
      name: 'Настроить ограничения',
    })
    expect(restrictionsLink).toHaveAttribute('href', '/preferences/restrictions')
    fireEvent.click(restrictionsLink)

    expect(
      await screen.findByRole('heading', { name: 'Ограничения по ингредиентам' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/ingredient-restrictions')
  })

  it('добавляет новое правило и обновляет список без перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/preferences/restrictions')
    let saved = false
    const emptyPage = {
      ingredients: [{ id: 2, name: 'Паприка' }],
      modes: [
        { value: 'WARN', name: 'Предупреждать' },
        { value: 'EXCLUDE', name: 'Исключать' },
      ],
      rules: [],
      total: 0,
    }
    const pageWithRule = {
      ...emptyPage,
      rules: [
        {
          ingredientId: 2,
          ingredientName: 'Паприка',
          mode: 'WARN',
          modeName: 'Предупреждать',
          note: 'Можно редко',
        },
      ],
      total: 1,
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/ingredient-restrictions/2' && init?.method === 'PUT') {
        saved = true
        return response(null)
      }
      if (url === '/api/ingredient-restrictions') {
        return response(saved ? pageWithRule : emptyPage)
      }
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await screen.findByRole('heading', { name: 'Ограничения по ингредиентам' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Ингредиент' }), {
      target: { value: '2' },
    })
    fireEvent.change(screen.getByRole('combobox', { name: 'Режим' }), {
      target: { value: 'WARN' },
    })
    fireEvent.change(screen.getByRole('textbox', { name: 'Личная заметка' }), {
      target: { value: 'Можно редко' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Добавить правило' }))

    expect(await screen.findByText('Ограничение добавлено')).toBeInTheDocument()
    expect(screen.getByText('Всего: 1')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Паприка' })).toBeInTheDocument()
    expect(screen.getByText('Можно редко')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/ingredient-restrictions/2', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mode: 'WARN', note: 'Можно редко' }),
    })
  })

  it('редактирует действующее правило без смены ингредиента и перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/preferences/restrictions')
    let saved = false
    const initialPage = {
      ingredients: [{ id: 1, name: 'Картофель' }],
      modes: [
        { value: 'WARN', name: 'Предупреждать' },
        { value: 'EXCLUDE', name: 'Исключать' },
      ],
      rules: [
        {
          ingredientId: 1,
          ingredientName: 'Картофель',
          mode: 'WARN',
          modeName: 'Предупреждать',
          note: 'Можно редко',
        },
      ],
      total: 1,
    }
    const updatedPage = {
      ...initialPage,
      rules: [
        {
          ingredientId: 1,
          ingredientName: 'Картофель',
          mode: 'EXCLUDE',
          modeName: 'Исключать',
          note: 'Временно не использовать',
        },
      ],
    }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/ingredient-restrictions/1' && init?.method === 'PUT') {
        saved = true
        return response(null)
      }
      if (url === '/api/ingredient-restrictions') {
        return response(saved ? updatedPage : initialPage)
      }
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await screen.findByRole('heading', { name: 'Картофель' })
    fireEvent.click(
      screen.getByRole('button', { name: 'Редактировать ограничение: Картофель' }),
    )

    const ingredientSelect = screen.getByRole('combobox', { name: 'Ингредиент' })
    expect(ingredientSelect).toHaveValue('1')
    expect(ingredientSelect).toBeDisabled()
    expect(screen.getByRole('combobox', { name: 'Режим' })).toHaveValue('WARN')
    expect(screen.getByRole('textbox', { name: 'Личная заметка' })).toHaveValue(
      'Можно редко',
    )

    fireEvent.change(screen.getByRole('combobox', { name: 'Режим' }), {
      target: { value: 'EXCLUDE' },
    })
    fireEvent.change(screen.getByRole('textbox', { name: 'Личная заметка' }), {
      target: { value: 'Временно не использовать' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }))

    expect(await screen.findByText('Ограничение обновлено')).toBeInTheDocument()
    expect(screen.getByText('Временно не использовать')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/ingredient-restrictions/1', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mode: 'EXCLUDE', note: 'Временно не использовать' }),
    })
  })

  it('удаляет правило после явного подтверждения без перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/preferences/restrictions')
    let deleted = false
    const initialPage = {
      ingredients: [{ id: 1, name: 'Картофель' }],
      modes: [
        { value: 'WARN', name: 'Предупреждать' },
        { value: 'EXCLUDE', name: 'Исключать' },
      ],
      rules: [
        {
          ingredientId: 1,
          ingredientName: 'Картофель',
          mode: 'EXCLUDE',
          modeName: 'Исключать',
          note: 'Временно не использовать',
        },
      ],
      total: 1,
    }
    const emptyPage = { ...initialPage, rules: [], total: 0 }
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/ingredient-restrictions/1' && init?.method === 'DELETE') {
        deleted = true
        return response(null)
      }
      if (url === '/api/ingredient-restrictions') {
        return response(deleted ? emptyPage : initialPage)
      }
      return response({})
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await screen.findByRole('heading', { name: 'Картофель' })
    fireEvent.click(
      screen.getByRole('button', { name: 'Удалить ограничение: Картофель' }),
    )

    expect(
      screen.getByText('Удалить ограничение для «Картофель»?'),
    ).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalledWith('/api/ingredient-restrictions/1', {
      method: 'DELETE',
    })

    fireEvent.click(
      screen.getByRole('button', { name: 'Подтвердить удаление: Картофель' }),
    )

    expect(await screen.findByText('Ограничение удалено')).toBeInTheDocument()
    expect(screen.getByText('Всего: 0')).toBeInTheDocument()
    expect(screen.getByText('Ограничения пока не настроены')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/ingredient-restrictions/1', {
      method: 'DELETE',
    })
  })
})

describe('помощник выбора блюда', () => {
  it('предлагает три случайных блюда и позволяет запросить новый набор без перезагрузки', async () => {
    window.history.replaceState(null, '', '/assistant')
    let recommendationRequest = 0
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (
        url === '/api/assistant/recommendations' &&
        init?.method === 'POST'
      ) {
        recommendationRequest += 1
        return response({
          items:
            recommendationRequest === 1
              ? [
                  assistantRecipe(1, 'Гречка с тушёной курицей'),
                  assistantRecipe(2, 'Белорусские драники'),
                  assistantRecipe(3, 'Шакшука'),
                ]
              : [assistantRecipe(4, 'Спагетти aglio e olio')],
        })
      }
      if (url === '/api/assistant/options') {
        return response(assistantOptions())
      }
      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(
      await screen.findByRole('button', { name: 'Не знаю, предложи сам' }),
    )

    expect(
      await screen.findByRole('heading', { name: 'Гречка с тушёной курицей' }),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Белорусские драники' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Шакшука' })).toBeInTheDocument()
    expect(
      screen.getByRole('link', { name: 'Гречка с тушёной курицей' }),
    ).toHaveAttribute('href', '/recipes/1')
    expect(fetchMock).toHaveBeenCalledWith('/api/assistant/recommendations', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mode: 'SURPRISE' }),
    })

    fireEvent.click(
      screen.getByRole('button', { name: 'Удиви ещё раз' }),
    )

    expect(
      await screen.findByRole('heading', { name: 'Спагетти aglio e olio' }),
    ).toBeInTheDocument()
    expect(
      screen.queryByRole('heading', { name: 'Гречка с тушёной курицей' }),
    ).not.toBeInTheDocument()
    expect(recommendationRequest).toBe(2)
    expect(window.location.pathname).toBe('/assistant')
  })

  it('подбирает блюда по выбранным продуктам и предпочтениям', async () => {
    window.history.replaceState(null, '', '/assistant')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/assistant/options') {
        return response(assistantOptions())
      }
      if (
        url === '/api/assistant/recommendations' &&
        init?.method === 'POST'
      ) {
        return response({
          items: [
            assistantRecipe(2, 'Картофель, запечённый в духовке', {
              equipment: ['Электродуховка'],
              cookingMethods: ['Запекание'],
              ingredientsSpecified: true,
              matchPercentage: 60,
              matchedIngredientCount: 3,
              requiredIngredientCount: 5,
              missingIngredients: ['Картофель', 'Чеснок'],
              substitutionUsages: [
                {
                  originalIngredientName: 'Шаосинское вино',
                  substituteIngredientName: 'Сухой херес',
                  substitutionType: 'Близкая к классическому рецепту',
                  impactNote: 'Вкус останется близким к оригиналу.',
                },
              ],
              pantryIngredientNames: ['Растительное масло', 'Соль'],
              lastCookedOn: '2026-11-20',
              favorite: true,
              averageRating: 4.5,
              reasons: [
                'Есть 3 из 5 обязательных продуктов',
                'Подходит для оборудования: Электродуховка',
              ],
              restrictionWarnings: [
                {
                  ingredientName: 'Картофель',
                  modeName: 'Предупреждать',
                  note: 'Можно редко',
                  optional: false,
                  excluding: false,
                },
              ],
            }),
          ],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Уточни пожелания' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/assistant/options')

    fireEvent.change(screen.getByRole('searchbox', { name: 'Поиск продуктов' }), {
      target: { value: 'паприка' },
    })
    fireEvent.click(screen.getByRole('checkbox', { name: 'Паприка' }))
    fireEvent.change(screen.getByRole('spinbutton', { name: 'Не дольше, минут' }), {
      target: { value: '50' },
    })
    fireEvent.change(screen.getByRole('combobox', { name: 'Оборудование' }), {
      target: { value: '10' },
    })
    fireEvent.change(
      screen.getByRole('combobox', { name: 'Способ приготовления' }),
      { target: { value: '20' } },
    )
    fireEvent.change(
      screen.getByRole('combobox', { name: 'Максимальная сложность' }),
      { target: { value: 'EASY' } },
    )
    fireEvent.change(screen.getByRole('combobox', { name: 'Цель' }), {
      target: { value: 'USE_PRODUCTS' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать блюдо' }))

    expect(
      await screen.findByRole('heading', {
        name: 'Картофель, запечённый в духовке',
      }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/assistant/recommendations', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        mode: 'PREFERENCES',
        ingredientIds: [7],
        maxMinutes: 50,
        equipmentId: 10,
        cookingMethodId: 20,
        maxDifficulty: 'EASY',
        goal: 'USE_PRODUCTS',
      }),
    })
    expect(screen.getByText('Совпадение: 60%')).toBeInTheDocument()
    expect(screen.getByText('3 из 5 обязательных продуктов')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Не хватает' })).toBeInTheDocument()
    expect(screen.getByText('Картофель')).toBeInTheDocument()
    expect(screen.getByText('Чеснок')).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Из базовой кладовой' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Растительное масло')).toBeInTheDocument()
    expect(screen.getByText('Соль')).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Допустимые замены' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Шаосинское вино → Сухой херес')).toBeInTheDocument()
    expect(screen.getByText('Вкус останется близким к оригиналу.')).toBeInTheDocument()
    expect(
      screen.getByText('Оборудование: Электродуховка'),
    ).toBeInTheDocument()
    expect(screen.getByText('Способ: Запекание')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Почему подходит' })).toBeInTheDocument()
    expect(
      screen.getByText('Есть 3 из 5 обязательных продуктов'),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Личные ограничения' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Картофель: Предупреждать')).toBeInTheDocument()
    expect(screen.getByText('Можно редко')).toBeInTheDocument()
    expect(screen.getByText('В избранном')).toBeInTheDocument()
    expect(screen.getByText('Средняя оценка: 4,5 из 5')).toBeInTheDocument()
    expect(screen.getByText('Последний раз: 20.11.2026')).toBeInTheDocument()
    expect(window.location.pathname).toBe('/assistant')
  })

  it('не отправляет некорректные предпочтения и объясняет, что исправить', async () => {
    window.history.replaceState(null, '', '/assistant')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      if (String(input) === '/api/assistant/options') {
        return response(assistantOptions())
      }
      return response({ items: [] })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await screen.findByRole('heading', { name: 'Уточни пожелания' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Цель' }), {
      target: { value: 'USE_PRODUCTS' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать блюдо' }))

    expect(
      screen.getByText(
        'Для цели «Использовать имеющиеся продукты» выбери хотя бы один продукт',
      ),
    ).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalledWith(
      '/api/assistant/recommendations',
      expect.anything(),
    )

    fireEvent.change(screen.getByRole('combobox', { name: 'Цель' }), {
      target: { value: 'BALANCED' },
    })
    fireEvent.change(screen.getByRole('spinbutton', { name: 'Не дольше, минут' }), {
      target: { value: '1441' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать блюдо' }))

    expect(
      screen.getByText('Время должно быть не больше 1440 минут'),
    ).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalledWith(
      '/api/assistant/recommendations',
      expect.anything(),
    )
  })

  it('очищает форму и результаты по действию «Начать заново»', async () => {
    window.history.replaceState(null, '', '/assistant')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      if (String(input) === '/api/assistant/options') {
        return response(assistantOptions())
      }
      return response({
        items: [assistantRecipe(2, 'Картофель, запечённый в духовке')],
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(await screen.findByRole('checkbox', { name: 'Паприка' }))
    fireEvent.change(screen.getByRole('spinbutton', { name: 'Не дольше, минут' }), {
      target: { value: '50' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать блюдо' }))

    expect(
      await screen.findByRole('heading', {
        name: 'Картофель, запечённый в духовке',
      }),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Начать заново' }))

    expect(
      screen.queryByRole('heading', {
        name: 'Картофель, запечённый в духовке',
      }),
    ).not.toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Паприка' })).not.toBeChecked()
    expect(screen.getByRole('spinbutton', { name: 'Не дольше, минут' })).toHaveValue(null)
    expect(screen.getByRole('searchbox', { name: 'Поиск продуктов' })).toHaveValue('')
  })
})

describe('подбор рецептов по продуктам', () => {
  it('подбирает рецепты по выбранному продукту без перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/recipes/match')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipe-matches') {
        return response({
          ingredients: [
            { id: 7, name: 'Паприка' },
            { id: 8, name: 'Картофель' },
          ],
          selectedIngredientIds: [],
          recipes: [],
        })
      }
      if (url === '/api/recipe-matches?ingredientIds=7') {
        return response({
          ingredients: [
            { id: 7, name: 'Паприка' },
            { id: 8, name: 'Картофель' },
          ],
          selectedIngredientIds: [7],
          recipes: [
            {
              id: 2,
              nameRu: 'Картофель, запечённый в духовке',
              description: 'Картофельные дольки с паприкой.',
              coverUrl: null,
              matchPercentage: 60,
              matchedIngredientCount: 3,
              requiredIngredientCount: 5,
              missingIngredients: ['Картофель', 'Чеснок'],
              substitutionUsages: [
                {
                  originalIngredientName: 'Копчёная паприка',
                  substituteIngredientName: 'Сладкая паприка',
                  substitutionType: 'Допустимая замена',
                  impactNote: 'Блюдо получится менее дымным.',
                },
              ],
              pantryIngredientNames: ['Растительное масло', 'Соль'],
              totalMinutes: 50,
              difficulty: 'Легко',
              restrictionWarnings: [
                {
                  ingredientName: 'Картофель',
                  modeName: 'Предупреждать',
                  note: 'Можно редко',
                  optional: false,
                  excluding: false,
                },
              ],
            },
          ],
        })
      }
      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Что можно приготовить?' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipe-matches')

    fireEvent.click(screen.getByRole('checkbox', { name: 'Паприка' }))
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать рецепты' }))

    expect(
      await screen.findByRole('heading', {
        name: 'Картофель, запечённый в духовке',
      }),
    ).toBeInTheDocument()
    expect(screen.getByText('Совпадение: 60%')).toBeInTheDocument()
    expect(screen.getByText('3 из 5 обязательных продуктов')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Не хватает' })).toBeInTheDocument()
    expect(screen.getAllByText('Картофель')).toHaveLength(2)
    expect(screen.getByText('Чеснок')).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Из базовой кладовой' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Растительное масло')).toBeInTheDocument()
    expect(screen.getByText('Соль')).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Допустимые замены' }),
    ).toBeInTheDocument()
    expect(
      screen.getByText('Копчёная паприка → Сладкая паприка'),
    ).toBeInTheDocument()
    expect(screen.getByText('Блюдо получится менее дымным.')).toBeInTheDocument()
    expect(
      screen.getByRole('heading', { name: 'Личные ограничения' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Картофель: Предупреждать')).toBeInTheDocument()
    expect(screen.getByText('Можно редко')).toBeInTheDocument()
    expect(
      screen.getByRole('link', { name: 'Картофель, запечённый в духовке' }),
    ).toHaveAttribute('href', '/recipes/2')
    expect(fetchMock).toHaveBeenCalledWith('/api/recipe-matches?ingredientIds=7')
    expect(window.location.pathname).toBe('/recipes/match')
  })

  it('открывает подбор из каталога внутри React-приложения', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/recipe-matches') {
        return response({
          ingredients: [{ id: 7, name: 'Паприка' }],
          selectedIngredientIds: [],
          recipes: [],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    const shortcut = await screen.findByRole('link', {
      name: 'Подбор по продуктам',
    })
    expect(shortcut).toHaveAttribute('href', '/recipes/match')
    fireEvent.click(shortcut)

    expect(
      await screen.findByRole('heading', { name: 'Что можно приготовить?' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/recipe-matches')
    expect(window.location.pathname).toBe('/recipes/match')
  })

  it('фильтрует продукты, объясняет пустой результат и очищает подбор', async () => {
    window.history.replaceState(null, '', '/recipes/match')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)
      const ingredients = [
        { id: 7, name: 'Паприка' },
        { id: 8, name: 'Картофель' },
        { id: 9, name: 'Чеснок' },
      ]

      if (url === '/api/recipe-matches?ingredientIds=7') {
        return response({
          ingredients,
          selectedIngredientIds: [7],
          recipes: [],
        })
      }
      return response({
        ingredients,
        selectedIngredientIds: [],
        recipes: [],
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    const search = await screen.findByRole('searchbox', {
      name: 'Найти продукт в списке',
    })
    fireEvent.change(search, { target: { value: 'пап' } })

    expect(screen.getByRole('checkbox', { name: 'Паприка' })).toBeInTheDocument()
    expect(
      screen.queryByRole('checkbox', { name: 'Картофель' }),
    ).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('checkbox', { name: 'Паприка' }))
    fireEvent.click(screen.getByRole('button', { name: 'Подобрать рецепты' }))

    expect(
      await screen.findByText(
        'По выбранным продуктам рецепты не найдены. Попробуй выбрать другие продукты.',
      ),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Очистить' }))

    expect(
      screen.getByRole('searchbox', { name: 'Найти продукт в списке' }),
    ).toHaveValue('')
    expect(screen.getByRole('checkbox', { name: 'Паприка' })).not.toBeChecked()
    expect(
      screen.queryByRole('heading', { name: 'Результаты подбора' }),
    ).not.toBeInTheDocument()
  })

  it('повторяет загрузку продуктов после ошибки', async () => {
    window.history.replaceState(null, '', '/recipes/match')
    let attempts = 0
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      if (String(input) === '/api/recipe-matches') {
        attempts += 1
        if (attempts === 1) {
          throw new Error('Backend временно недоступен')
        }
        return response({
          ingredients: [{ id: 7, name: 'Паприка' }],
          selectedIngredientIds: [],
          recipes: [],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByText('Не удалось загрузить подбор по продуктам'),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }))

    expect(
      await screen.findByRole('heading', { name: 'Продукты дома' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })
})

describe('базовая кладовая', () => {
  it('загружает текущий состав и сохраняет изменения без перезагрузки страницы', async () => {
    window.history.replaceState(null, '', '/preferences/pantry')
    const ingredients = [
      { id: 1, name: 'Вода', selected: true },
      { id: 2, name: 'Растительное масло', selected: true },
      { id: 3, name: 'Соль', selected: true },
      { id: 7, name: 'Паприка', selected: false },
    ]
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input)

      if (url === '/api/pantry' && init?.method === 'PUT') {
        return response({
          ingredients: ingredients.map((ingredient) => ({
            ...ingredient,
            selected: ingredient.id === 1 || ingredient.id === 3,
          })),
          selectedIngredientNames: ['Вода', 'Соль'],
        })
      }
      if (url === '/api/pantry') {
        return response({
          ingredients,
          selectedIngredientNames: ['Вода', 'Растительное масло', 'Соль'],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByRole('heading', { name: 'Базовая кладовая' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Вода' })).toBeChecked()
    expect(
      screen.getByRole('checkbox', { name: 'Растительное масло' }),
    ).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Соль' })).toBeChecked()

    fireEvent.click(
      screen.getByRole('checkbox', { name: 'Растительное масло' }),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить кладовую' }))

    expect(
      await screen.findByText('Сейчас всегда учитываются: Вода, Соль'),
    ).toBeInTheDocument()
    expect(screen.getByText('Базовая кладовая сохранена')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/pantry', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ingredientIds: [1, 3] }),
    })
    expect(window.location.pathname).toBe('/preferences/pantry')
  })

  it('открывает кладовую из каталога внутри React-приложения', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input)

      if (url === '/api/recipes/filter-options') {
        return response({
          difficulties: [],
          equipment: [],
          cookingMethods: [],
          cuisines: [],
          origins: [],
        })
      }
      if (url === '/api/pantry') {
        return response({
          ingredients: [{ id: 1, name: 'Вода', selected: true }],
          selectedIngredientNames: ['Вода'],
        })
      }
      return response({ items: [], total: 0 })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    const pantryLink = await screen.findByRole('link', { name: 'Кладовая' })
    expect(pantryLink).toHaveAttribute('href', '/preferences/pantry')
    fireEvent.click(pantryLink)

    expect(
      await screen.findByRole('heading', { name: 'Базовая кладовая' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/pantry')
    expect(window.location.pathname).toBe('/preferences/pantry')
  })

  it('фильтрует список продуктов по названию', async () => {
    window.history.replaceState(null, '', '/preferences/pantry')
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      response({
        ingredients: [
          { id: 1, name: 'Вода', selected: true },
          { id: 2, name: 'Растительное масло', selected: true },
          { id: 7, name: 'Паприка', selected: false },
        ],
        selectedIngredientNames: ['Вода', 'Растительное масло'],
      }),
    )
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    const search = await screen.findByRole('searchbox', {
      name: 'Найти продукт в списке',
    })
    fireEvent.change(search, { target: { value: 'пап' } })

    expect(screen.getByRole('checkbox', { name: 'Паприка' })).toBeInTheDocument()
    expect(
      screen.queryByRole('checkbox', { name: 'Вода' }),
    ).not.toBeInTheDocument()

    fireEvent.change(search, { target: { value: 'гречка' } })
    expect(screen.getByText('Продукты по запросу не найдены')).toBeInTheDocument()
  })

  it('повторяет начальную загрузку после ошибки', async () => {
    window.history.replaceState(null, '', '/preferences/pantry')
    let attempts = 0
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => {
      attempts += 1
      if (attempts === 1) {
        throw new Error('Backend временно недоступен')
      }
      return response({
        ingredients: [{ id: 1, name: 'Вода', selected: true }],
        selectedIngredientNames: ['Вода'],
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    expect(
      await screen.findByText('Не удалось загрузить базовую кладовую'),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }))

    expect(
      await screen.findByRole('heading', { name: 'Продукты кладовой' }),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('сохраняет выбранные значения в форме после ошибки сохранения', async () => {
    window.history.replaceState(null, '', '/preferences/pantry')
    const ingredients = [
      { id: 1, name: 'Вода', selected: true },
      { id: 2, name: 'Растительное масло', selected: true },
    ]
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      if (String(input) === '/api/pantry' && init?.method === 'PUT') {
        return { ok: false, json: async () => ({}) } as Response
      }
      return response({
        ingredients,
        selectedIngredientNames: ['Вода', 'Растительное масло'],
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(
      await screen.findByRole('checkbox', { name: 'Растительное масло' }),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить кладовую' }))

    expect(
      await screen.findByText('Не удалось сохранить базовую кладовую'),
    ).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Вода' })).toBeChecked()
    expect(
      screen.getByRole('checkbox', { name: 'Растительное масло' }),
    ).not.toBeChecked()
  })

  it('сохраняет пустую кладовую', async () => {
    window.history.replaceState(null, '', '/preferences/pantry')
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      if (String(input) === '/api/pantry' && init?.method === 'PUT') {
        return response({
          ingredients: [{ id: 1, name: 'Вода', selected: false }],
          selectedIngredientNames: [],
        })
      }
      return response({
        ingredients: [{ id: 1, name: 'Вода', selected: true }],
        selectedIngredientNames: ['Вода'],
      })
    })
    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    fireEvent.click(await screen.findByRole('checkbox', { name: 'Вода' }))
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить кладовую' }))

    expect(
      await screen.findByText('Сейчас базовая кладовая пуста.'),
    ).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/pantry', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ingredientIds: [] }),
    })
  })
})

function assistantOptions() {
  return {
    ingredients: [
      { id: 7, name: 'Паприка' },
      { id: 8, name: 'Картофель' },
    ],
    equipment: [{ id: 10, name: 'Электродуховка' }],
    cookingMethods: [{ id: 20, name: 'Запекание' }],
    difficulties: [
      { value: 'EASY', name: 'Легко' },
      { value: 'MEDIUM', name: 'Средне' },
    ],
    goals: [
      { value: 'BALANCED', name: 'Без разницы' },
      { value: 'USE_PRODUCTS', name: 'Использовать имеющиеся продукты' },
    ],
  }
}

function assistantRecipe(
  id: number,
  nameRu: string,
  overrides: Record<string, unknown> = {},
) {
  return {
    id,
    nameRu,
    description: 'Описание рекомендованного блюда.',
    coverUrl: null,
    totalMinutes: 30,
    difficulty: 'Легко',
    equipment: [],
    cookingMethods: [],
    ingredientsSpecified: false,
    matchPercentage: 0,
    matchedIngredientCount: 0,
    requiredIngredientCount: 0,
    missingIngredients: [],
    substitutionUsages: [],
    pantryIngredientNames: [],
    lastCookedOn: null,
    favorite: false,
    averageRating: null,
    reasons: [],
    restrictionWarnings: [],
    ...overrides,
  }
}

function recipe(overrides: { id: number; name: string }) {
  return {
    id: overrides.id,
    name: overrides.name,
    englishName: 'Recipe',
    description: 'Описание рецепта.',
    coverUrl: null,
    totalMinutes: 50,
    servings: 2,
    difficulty: 'Легко',
    status: 'Не проверен',
    cuisine: 'Восточнославянская',
    origin: 'Классический',
    favorite: false,
    restrictionWarnings: [],
  }
}

function recipeDetails(
  servings: number,
  chickenAmount: string,
  favorite = false,
) {
  return {
    id: 1,
    name: 'Гречка с тушёной курицей',
    englishName: 'Buckwheat with stewed chicken',
    description: 'Сытное блюдо из гречки, куриного филе и овощей.',
    coverUrl: null,
    baseServings: 2,
    servings,
    preparationMinutes: 15,
    cookingMinutes: 35,
    totalMinutes: 50,
    difficulty: 'Легко',
    status: 'Не проверен',
    cuisine: 'Восточнославянская',
    origin: 'Личный',
    sourceName: 'Демонстрационный рецепт проекта',
    sourceUrl: null,
    videoUrl: null,
    personalNotes: 'Проверить количество воды и соли.',
    ingredients: [
      {
        name: 'Куриное филе',
        amount: chickenAmount,
        unit: 'г',
        optional: false,
        substitutions: [],
      },
    ],
    steps: [{ number: 1, instruction: 'Промыть гречку.', imageUrl: null }],
    equipment: ['Электрическая плита'],
    cookingMethods: ['Тушение'],
    favorite,
    excludedByRestriction: false,
    restrictionWarnings: [],
  }
}

function response(body: unknown) {
  return {
    ok: true,
    json: async () => body,
  } as Response
}
