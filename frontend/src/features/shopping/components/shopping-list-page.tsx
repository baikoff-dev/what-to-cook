import { useEffect, useState } from 'react'
import {
  AlertTriangle,
  ArrowLeft,
  RefreshCw,
  ShoppingBasket,
  Trash2,
} from 'lucide-react'
import { Link } from 'react-router-dom'

import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import {
  addManualShoppingItem,
  clearShoppingList,
  deleteShoppingListItem,
  loadShoppingList,
  setShoppingListItemPurchased,
  type ShoppingList,
  type ShoppingListItem,
  type ManualShoppingItem,
} from '@/features/shopping/api/shopping-list'
import { ManualShoppingItemForm } from './manual-shopping-item-form'

type ShoppingListState =
  | { status: 'loading' }
  | { status: 'success'; list: ShoppingList }
  | { status: 'error'; message: string }

export function ShoppingListPage() {
  const [state, setState] = useState<ShoppingListState>({ status: 'loading' })
  const [requestNumber, setRequestNumber] = useState(0)
  const [pendingItemId, setPendingItemId] = useState<number | null>(null)
  const [clearing, setClearing] = useState(false)
  const [confirmingClear, setConfirmingClear] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [adding, setAdding] = useState(false)
  const busy = pendingItemId !== null || clearing || adding

  useEffect(() => {
    let active = true

    loadShoppingList()
      .then((list) => {
        if (active) setState({ status: 'success', list })
      })
      .catch((error: unknown) => {
        if (active) {
          setState({
            status: 'error',
            message:
              error instanceof Error
                ? error.message
                : 'Не удалось загрузить список покупок',
          })
        }
      })

    return () => {
      active = false
    }
  }, [requestNumber])

  const retry = () => {
    setState({ status: 'loading' })
    setRequestNumber((value) => value + 1)
  }

  const updatePurchased = async (item: ShoppingListItem) => {
    if (busy) return

    setPendingItemId(item.id)
    setActionError(null)
    try {
      const list = await setShoppingListItemPurchased(item.id, !item.purchased)
      setState({ status: 'success', list })
    } catch (error) {
      setActionError(
        error instanceof Error ? error.message : 'Не удалось изменить список покупок',
      )
    } finally {
      setPendingItemId(null)
    }
  }

  const deleteItem = async (item: ShoppingListItem) => {
    if (state.status !== 'success' || busy) return

    setPendingItemId(item.id)
    setActionError(null)
    try {
      await deleteShoppingListItem(item.id)
      setState({
        status: 'success',
        list: {
          items: state.list.items.filter((current) => current.id !== item.id),
        },
      })
    } catch (error) {
      setActionError(
        error instanceof Error ? error.message : 'Не удалось удалить продукт',
      )
    } finally {
      setPendingItemId(null)
    }
  }

  const clearList = async () => {
    if (busy) return

    setClearing(true)
    setActionError(null)
    try {
      await clearShoppingList()
      setState({ status: 'success', list: { items: [] } })
      setConfirmingClear(false)
    } catch (error) {
      setActionError(
        error instanceof Error ? error.message : 'Не удалось очистить список покупок',
      )
    } finally {
      setClearing(false)
    }
  }

  const addItem = async (input: ManualShoppingItem) => {
    setAdding(true)
    setActionError(null)
    try {
      const list = await addManualShoppingItem(input)
      setState({ status: 'success', list })
      setConfirmingClear(false)
    } finally {
      setAdding(false)
    }
  }

  const remaining =
    state.status === 'success'
      ? state.list.items.filter((item) => !item.purchased).length
      : 0

  return (
    <main className="mx-auto w-full max-w-4xl px-5 py-10 sm:px-8 sm:py-14">
      <Button asChild variant="ghost">
        <Link to="/#recipes">
          <ArrowLeft aria-hidden="true" data-icon="inline-start" />
          Вернуться в каталог
        </Link>
      </Button>

      <header className="mt-7 flex flex-col gap-5 sm:flex-row sm:items-end sm:justify-between">
        <div className="max-w-2xl">
          <p className="mb-3 flex items-center gap-2 text-sm font-semibold tracking-[0.16em] text-primary uppercase">
            <ShoppingBasket aria-hidden="true" className="size-4" />
            Подготовка к готовке
          </p>
          <h1 className="font-heading text-4xl font-semibold tracking-tight sm:text-5xl">
            Список покупок
          </h1>
          <p className="mt-4 text-lg leading-8 text-muted-foreground">
            Продукты из рецептов и дополнительные покупки.
          </p>
        </div>
        {state.status === 'success' && (
          <Badge variant="secondary">
            Осталось {remaining} из {state.list.items.length}
          </Badge>
        )}
      </header>

      <ManualShoppingItemForm
        disabled={state.status !== 'success' || busy}
        pending={adding}
        onAdd={addItem}
      />

      <section aria-live="polite" className="mt-8">
        {state.status === 'loading' && <ShoppingListLoading />}
        {state.status === 'error' && (
          <ShoppingListError message={state.message} onRetry={retry} />
        )}
        {state.status === 'success' && state.list.items.length === 0 && (
          <ShoppingListEmpty />
        )}
        {state.status === 'success' && state.list.items.length > 0 && (
          <>
            <Card>
              <CardContent>
                <ul className="divide-y">
                  {state.list.items.map((item) => (
                    <li
                      className="flex items-center justify-between gap-4 py-4 first:pt-0 last:pb-0"
                      key={item.id}
                    >
                      <label className="flex min-w-0 flex-1 cursor-pointer items-center gap-3">
                        <input
                          aria-label={`Отметить купленным: ${item.ingredientName}`}
                          checked={item.purchased}
                          className="size-5 shrink-0 accent-primary"
                          disabled={busy}
                          onChange={() => void updatePurchased(item)}
                          type="checkbox"
                        />
                        <span
                          className={
                            item.purchased
                              ? 'truncate text-muted-foreground line-through'
                              : 'truncate font-medium'
                          }
                        >
                          {item.ingredientName}
                        </span>
                      </label>
                      <strong
                        className={
                          item.purchased
                            ? 'whitespace-nowrap text-muted-foreground line-through'
                            : 'whitespace-nowrap'
                        }
                      >
                        {item.amount} {item.unit}
                      </strong>
                      <Button
                        aria-label={`Удалить из списка: ${item.ingredientName}`}
                        disabled={busy}
                        onClick={() => void deleteItem(item)}
                        size="icon-sm"
                        type="button"
                        variant="ghost"
                      >
                        <Trash2 aria-hidden="true" />
                      </Button>
                    </li>
                  ))}
                </ul>
              </CardContent>
            </Card>

            <div className="mt-5 flex flex-col items-start gap-3">
              {!confirmingClear ? (
                <Button
                  disabled={busy}
                  onClick={() => setConfirmingClear(true)}
                  type="button"
                  variant="destructive"
                >
                  <Trash2 aria-hidden="true" data-icon="inline-start" />
                  Очистить список
                </Button>
              ) : (
                <div className="flex flex-col gap-3 rounded-2xl border border-destructive/30 bg-card p-4 sm:flex-row sm:items-center">
                  <p className="font-medium">Очистить весь список покупок?</p>
                  <div className="flex gap-2">
                    <Button
                      disabled={busy}
                      onClick={() => setConfirmingClear(false)}
                      type="button"
                      variant="outline"
                    >
                      Отмена
                    </Button>
                    <Button
                      disabled={busy}
                      onClick={() => void clearList()}
                      type="button"
                      variant="destructive"
                    >
                      {clearing ? 'Очищаем...' : 'Да, очистить'}
                    </Button>
                  </div>
                </div>
              )}
              {actionError && (
                <p className="text-sm text-destructive" role="alert">
                  {actionError}
                </p>
              )}
            </div>
          </>
        )}
      </section>
    </main>
  )
}

function ShoppingListLoading() {
  return (
    <div className="grid gap-3">
      <span className="sr-only">Загружаем список покупок</span>
      {[0, 1, 2].map((item) => (
        <div className="h-16 animate-pulse rounded-2xl border bg-card" key={item} />
      ))}
    </div>
  )
}

function ShoppingListEmpty() {
  return (
    <div className="rounded-3xl border bg-card px-6 py-14 text-center shadow-sm">
      <span className="mx-auto grid size-16 place-items-center rounded-full bg-secondary text-primary">
        <ShoppingBasket aria-hidden="true" className="size-7" />
      </span>
      <h2 className="mt-5 font-heading text-2xl font-semibold">Список пока пуст</h2>
      <p className="mx-auto mt-3 max-w-lg text-muted-foreground">
        Добавь продукт вручную или выбери рецепт.
      </p>
      <Button asChild className="mt-6">
        <Link to="/#recipes">Выбрать рецепт</Link>
      </Button>
    </div>
  )
}

function ShoppingListError({
  message,
  onRetry,
}: {
  message: string
  onRetry: () => void
}) {
  return (
    <div className="rounded-3xl border border-destructive/30 bg-card px-6 py-14 text-center">
      <AlertTriangle aria-hidden="true" className="mx-auto size-10 text-destructive" />
      <h2 className="mt-5 font-heading text-2xl font-semibold">
        Список покупок не загрузился
      </h2>
      <p className="mt-3 text-muted-foreground" role="alert">
        {message}
      </p>
      <Button className="mt-6" onClick={onRetry} variant="outline">
        <RefreshCw aria-hidden="true" data-icon="inline-start" />
        Повторить
      </Button>
    </div>
  )
}
