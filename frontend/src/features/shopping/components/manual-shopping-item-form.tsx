import { type FormEvent, useEffect, useRef, useState } from 'react'

import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import {
  loadRecipeFormOptions,
  type EnumOption,
} from '@/features/management/api/recipe-management'
import {
  ShoppingListApiError,
  type ManualShoppingItem,
} from '@/features/shopping/api/shopping-list'

type UnitsState =
  | { status: 'loading' }
  | { status: 'success'; units: EnumOption[] }
  | { status: 'error'; message: string }

const fieldClass = 'mt-2 h-11 w-full rounded-lg border bg-background px-3 text-sm'

export function ManualShoppingItemForm({
  disabled,
  pending,
  onAdd,
}: {
  disabled: boolean
  pending: boolean
  onAdd: (input: ManualShoppingItem) => Promise<void>
}) {
  const [unitsState, setUnitsState] = useState<UnitsState>({ status: 'loading' })
  const [requestNumber, setRequestNumber] = useState(0)
  const [ingredientName, setIngredientName] = useState('')
  const [amount, setAmount] = useState('1')
  const [unit, setUnit] = useState('PIECE')
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const submitting = useRef(false)

  useEffect(() => {
    let active = true
    loadRecipeFormOptions()
      .then(({ measurementUnits }) => {
        if (!measurementUnits?.length) throw new Error('Список единиц измерения пуст')
        if (active) {
          setUnitsState({ status: 'success', units: measurementUnits })
          setUnit((current) =>
            measurementUnits.some((option) => option.value === current)
              ? current
              : measurementUnits[0].value,
          )
        }
      })
      .catch((requestError: unknown) => {
        if (active) {
          setUnitsState({
            status: 'error',
            message: requestError instanceof Error
              ? requestError.message
              : 'Не удалось загрузить единицы измерения',
          })
        }
      })
    return () => { active = false }
  }, [requestNumber])

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (disabled || submitting.current || unitsState.status !== 'success') return
    setSaved(false)
    setError(null)
    const errors: Record<string, string> = {}
    const name = ingredientName.trim()
    const quantity = amount.trim().replace(',', '.')
    if (!name || name.length > 150) errors.ingredientName = 'Укажи название длиной до 150 символов'
    if (!/^\d{1,7}(\.\d{1,3})?$/.test(quantity) || Number(quantity) <= 0) {
      errors.amount = 'Укажи количество больше нуля с точностью до трёх знаков после запятой'
    }
    if (!unitsState.units.some((option) => option.value === unit)) errors.unit = 'Выбери единицу измерения'
    setFieldErrors(errors)
    if (Object.keys(errors).length > 0) return

    submitting.current = true
    try {
      await onAdd({ ingredientName: name, amount: Number(quantity), unit })
      setIngredientName('')
      setAmount('1')
      setSaved(true)
    } catch (requestError: unknown) {
      if (requestError instanceof ShoppingListApiError) setFieldErrors(requestError.fieldErrors)
      setError(requestError instanceof Error ? requestError.message : 'Не удалось добавить продукт')
    } finally {
      submitting.current = false
    }
  }

  return (
    <Card className="mt-8">
      <CardContent>
        <h2 className="font-heading text-xl font-semibold">Добавить продукт</h2>
        {unitsState.status === 'error' && (
          <div className="mt-4 flex flex-wrap items-center gap-3">
            <p className="text-sm text-destructive" role="alert">{unitsState.message}</p>
            <Button
              onClick={() => {
                setUnitsState({ status: 'loading' })
                setRequestNumber((value) => value + 1)
              }}
              type="button"
              variant="outline"
            >
              Повторить загрузку единиц
            </Button>
          </div>
        )}
        <form className="mt-4" noValidate onSubmit={submit}>
          <fieldset
            className="grid gap-4 sm:grid-cols-[2fr_1fr_1fr]"
            disabled={disabled || unitsState.status !== 'success'}
          >
            <div>
              <label className="text-sm font-semibold" htmlFor="shopping-product-name">Название продукта</label>
              <input
                aria-describedby={fieldErrors.ingredientName ? 'shopping-name-error' : undefined}
                aria-invalid={Boolean(fieldErrors.ingredientName)}
                className={fieldClass}
                id="shopping-product-name"
                maxLength={150}
                onChange={(event) => { setIngredientName(event.target.value); setSaved(false) }}
                placeholder="Молоко"
                value={ingredientName}
              />
              {fieldErrors.ingredientName && (
                <p className="mt-2 text-sm text-destructive" id="shopping-name-error" role="alert">
                  {fieldErrors.ingredientName}
                </p>
              )}
            </div>
            <div>
              <label className="text-sm font-semibold" htmlFor="shopping-product-amount">Количество</label>
              <input
                aria-describedby={fieldErrors.amount ? 'shopping-amount-error' : undefined}
                aria-invalid={Boolean(fieldErrors.amount)}
                className={fieldClass}
                id="shopping-product-amount"
                inputMode="decimal"
                onChange={(event) => { setAmount(event.target.value); setSaved(false) }}
                value={amount}
              />
              {fieldErrors.amount && (
                <p className="mt-2 text-sm text-destructive" id="shopping-amount-error" role="alert">
                  {fieldErrors.amount}
                </p>
              )}
            </div>
            <div>
              <label className="text-sm font-semibold" htmlFor="shopping-product-unit">Единица измерения</label>
              <select
                aria-describedby={fieldErrors.unit ? 'shopping-unit-error' : undefined}
                aria-invalid={Boolean(fieldErrors.unit)}
                className={fieldClass}
                id="shopping-product-unit"
                onChange={(event) => { setUnit(event.target.value); setSaved(false) }}
                value={unit}
              >
                {unitsState.status === 'loading' && <option value="">Загружаем...</option>}
                {unitsState.status === 'success' && unitsState.units.map((option) => (
                  <option key={option.value} value={option.value}>{option.name}</option>
                ))}
              </select>
              {fieldErrors.unit && (
                <p className="mt-2 text-sm text-destructive" id="shopping-unit-error" role="alert">
                  {fieldErrors.unit}
                </p>
              )}
            </div>
            <Button className="sm:col-span-3 sm:justify-self-start" type="submit">
              {pending ? 'Добавляем...' : 'Добавить продукт'}
            </Button>
          </fieldset>
          {error && <p className="mt-3 text-sm text-destructive" role="alert">{error}</p>}
          {saved && <p className="mt-3 text-sm text-muted-foreground" role="status">Продукт добавлен</p>}
        </form>
      </CardContent>
    </Card>
  )
}
