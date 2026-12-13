import { type FormEvent, useState } from 'react'
import { RotateCcw, Search } from 'lucide-react'

import { Button } from '@/components/ui/button'
import { queryError } from '@/features/products/api/product-catalog'

export function ProductSearchForm({ query, onSearch, onClear }: {
  query: string
  onSearch: (query: string) => void
  onClear: () => void
}) {
  const [draftQuery, setDraftQuery] = useState(query)
  const [error, setError] = useState<string | null>(null)
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const inputError = queryError(draftQuery)
    setError(inputError)
    if (!inputError) onSearch(draftQuery.trim())
  }
  const clear = () => { setDraftQuery(''); setError(null); onClear() }

  return (
    <form aria-label="Поиск продуктов" className="mb-7 rounded-2xl border bg-card p-5 sm:p-6" onSubmit={submit}>
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
        <label className="grid flex-1 gap-2 text-sm font-medium">
          Название продукта
          <input
            aria-describedby={error ? 'product-query-error' : 'product-search-hint'}
            aria-invalid={Boolean(error)}
            className="h-11 w-full rounded-lg border bg-background px-3 outline-none focus:border-ring focus:ring-3 focus:ring-ring/20"
            maxLength={200}
            onChange={(event) => { setDraftQuery(event.target.value); setError(null) }}
            placeholder="Например, рис, курица или свёкла"
            type="search"
            value={draftQuery}
          />
        </label>
        <Button className="h-11" type="submit"><Search aria-hidden="true" data-icon="inline-start" />Найти</Button>
        {(query || draftQuery) && <Button className="h-11" onClick={clear} type="button" variant="outline">
          <RotateCcw aria-hidden="true" data-icon="inline-start" />Сбросить поиск
        </Button>}
      </div>
      {error && <p className="mt-3 text-sm text-destructive" id="product-query-error" role="alert">{error}</p>}
      <p className="mt-3 text-sm leading-6 text-muted-foreground" id="product-search-hint">
        Ищи по русским названиям и синонимам. Исходные английские названия тоже доступны для поиска. Машинный перевод отмечен отдельно и требует проверки.
      </p>
    </form>
  )
}
