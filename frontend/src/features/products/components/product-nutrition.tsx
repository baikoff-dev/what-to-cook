import type { Product } from '@/features/products/api/product-catalog'
import { nutrientText } from '@/features/products/lib/product-location'

export function ProductNutrition({ product }: { product: Product }) {
  const values = product.per100g
  const fields = [
    { label: 'Энергия', value: values.energyKcal, unit: 'ккал' },
    { label: 'Белки', value: values.proteinGrams, unit: 'г' },
    { label: 'Жиры', value: values.fatGrams, unit: 'г' },
    { label: 'Углеводы', value: values.carbohydrateGrams, unit: 'г' },
  ]
  return (
    <section aria-label="Пищевая ценность на 100 г" className="rounded-2xl border bg-card p-6 sm:p-8">
      <h2 className="font-heading text-2xl font-semibold">Пищевая ценность на 100 г</h2>
      <dl className="mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        {fields.map(({ label, value, unit }) => <div className="rounded-xl border bg-background p-4" key={label}>
          <dt className="text-sm text-muted-foreground">{label}</dt>
          <dd className="mt-2 font-heading text-xl font-semibold tabular-nums">{nutrientText(value, unit)}</dd>
        </div>)}
      </dl>
      <p className="mt-5 text-sm leading-6 text-muted-foreground">
        Отсутствующие показатели не считаются нулём. Значения округлены при показе до 0,01.
        Это профиль продукта из источника, не расчёт готового рецепта или съеденной порции.
      </p>
    </section>
  )
}
