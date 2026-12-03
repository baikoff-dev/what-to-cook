export interface ShoppingListItem {
  id: number
  ingredientName: string
  amount: string
  unit: string
  purchased: boolean
}

export interface ShoppingList {
  items: ShoppingListItem[]
}

export interface ManualShoppingItem {
  ingredientName: string
  amount: number
  unit: string
}

export class ShoppingListApiError extends Error {
  fieldErrors: Record<string, string>

  constructor(
    message: string,
    fieldErrors: Record<string, string> = {},
  ) {
    super(message)
    this.fieldErrors = fieldErrors
  }
}

export async function addManualShoppingItem(input: ManualShoppingItem): Promise<ShoppingList> {
  const response = await fetch('/api/shopping-list/items', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  if (!response.ok) {
    const error = await response.json().catch(() => null) as {
      message?: string
      fieldErrors?: Record<string, string>
    } | null
    throw new ShoppingListApiError(
      error?.message ?? 'Не удалось добавить продукт. Проверь поля и попробуй ещё раз.',
      error?.fieldErrors ?? {},
    )
  }
  return response.json() as Promise<ShoppingList>
}

export async function loadShoppingList(): Promise<ShoppingList> {
  const response = await fetch('/api/shopping-list')

  if (!response.ok) {
    throw new Error('Не удалось загрузить список покупок')
  }

  return response.json() as Promise<ShoppingList>
}

export async function addRecipeToShoppingList(
  recipeId: number,
  servings: number,
): Promise<ShoppingList> {
  const response = await fetch(`/api/shopping-list/recipes/${recipeId}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ servings }),
  })

  if (!response.ok) {
    throw new Error('Не удалось добавить продукты в список покупок')
  }

  return response.json() as Promise<ShoppingList>
}

export async function setShoppingListItemPurchased(
  itemId: number,
  purchased: boolean,
): Promise<ShoppingList> {
  const response = await fetch(`/api/shopping-list/items/${itemId}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ purchased }),
  })

  if (!response.ok) {
    throw new Error('Не удалось изменить отметку о покупке')
  }

  return response.json() as Promise<ShoppingList>
}

export async function deleteShoppingListItem(itemId: number): Promise<void> {
  const response = await fetch(`/api/shopping-list/items/${itemId}`, {
    method: 'DELETE',
  })

  if (!response.ok) {
    throw new Error('Не удалось удалить продукт из списка')
  }
}

export async function clearShoppingList(): Promise<void> {
  const response = await fetch('/api/shopping-list', { method: 'DELETE' })

  if (!response.ok) {
    throw new Error('Не удалось очистить список покупок')
  }
}
