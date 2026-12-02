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
