import { useEffect, useState } from 'react'
import { ArrowLeft, ArrowRight, Database } from 'lucide-react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'

import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader } from '@/components/ui/card'
import { loadProducts, type ProductPage } from '@/features/products/api/product-catalog'
import { ProductError, ProductsLoading } from '@/features/products/components/product-feedback'
import { ProductSearchForm } from '@/features/products/components/product-search-form'
import { nutrientText, productListPath, productSearch, readProductLocation } from '@/features/products/lib/product-location'

type CatalogState = { key: string } & (
  | { status: 'loading' }
  | { status: 'success'; data: ProductPage }
  | { status: 'error'; message: string }
)

export function ProductCatalogPage() {
  const [params] = useSearchParams()
  const { query, page, collection, error } = readProductLocation(params)
  const navigate = useNavigate()
  const [reload, setReload] = useState(0)
  const [state, setState] = useState<CatalogState>({ key: '', status: 'loading' })
  const key = JSON.stringify([query, page, collection, reload])
  const current: CatalogState = state.key === key ? state : { key, status: 'loading' }

  useEffect(() => {
    if (error) return
    let active = true
    const controller = new AbortController()
    const requestKey = JSON.stringify([query, page, collection, reload])
    loadProducts(query, page, controller.signal, collection).then((data) => {
      if (active) setState({ key: requestKey, status: 'success', data })
    }).catch((failure: unknown) => {
      if (active) setState({ key: requestKey, status: 'error', message: failure instanceof Error ? failure.message : 'Не удалось загрузить продукты.' })
    })
    return () => { active = false; controller.abort() }
  }, [query, page, collection, error, reload])

  const search = (nextQuery: string) => {
    if (nextQuery === query && page === 0 && !error) setReload((value) => value + 1)
    else navigate(productListPath(nextQuery, 0, collection))
  }
  const clear = () => navigate(productListPath('', 0, collection))
  const data = current.status === 'success' ? current.data : null

  return (
    <main className="mx-auto w-full max-w-6xl px-5 py-10 sm:px-8 sm:py-14">
      <Button asChild className="mb-7" variant="ghost"><Link to="/">
        <ArrowLeft aria-hidden="true" data-icon="inline-start" />Вернуться в каталог
      </Link></Button>
      <header className="mb-8 max-w-3xl">
        <p className="mb-3 flex items-center gap-2 text-sm font-semibold tracking-widest text-primary uppercase">
          <Database aria-hidden="true" className="size-4" />Справочник пищевой ценности
        </p>
        <h1 className="font-heading text-4xl font-semibold tracking-tight sm:text-5xl">Продукты</h1>
        <p className="mt-4 leading-7 text-muted-foreground">Найди продукт, посмотри КБЖУ на 100 г и проверь, откуда взяты значения.</p>
      </header>

      <div aria-label="Набор продуктов" className="mb-5 flex flex-wrap gap-2" role="group">
        <Button aria-pressed={collection === 'russian'} onClick={() => navigate(productListPath(query, 0, 'russian'))} variant={collection === 'russian' ? 'default' : 'outline'}>Русский набор</Button>
        <Button aria-pressed={collection === 'all'} onClick={() => navigate(productListPath(query, 0, 'all'))} variant={collection === 'all' ? 'default' : 'outline'}>Весь справочник</Button>
      </div>
      {collection === 'russian' && <p className="mb-5 max-w-3xl text-sm leading-6 text-muted-foreground">Начальный русский набор проекта. Переводы подготовлены с помощью ИИ и требуют сверки; исходные описания и КБЖУ сохранены.</p>}
      <ProductSearchForm key={productSearch(query, page, collection)} query={query} onSearch={search} onClear={clear} />

      {error ? <ProductError title="Проверь параметры поиска">
        <p>{error}</p><Button asChild className="mt-4" variant="outline"><Link to="/products">Сбросить параметры</Link></Button>
      </ProductError> : <>
        {current.status === 'loading' && <ProductsLoading />}
        {current.status === 'error' && <ProductError title="Не удалось загрузить продукты" onRetry={() => setReload((value) => value + 1)}>{current.message}</ProductError>}
        {data && <>
          <div aria-live="polite" className="mb-5 flex flex-wrap items-center justify-between gap-3">
            <p className="text-sm text-muted-foreground">{query ? <>Поиск: <span className="font-medium text-foreground">{query}</span></> : collection === 'russian' ? 'Русский набор проекта' : 'Все продукты справочника'}</p>
            <Badge variant="secondary">Найдено продуктов: {data.total.toLocaleString('ru-RU')}</Badge>
          </div>
          {data.items.length === 0 ? <div className="rounded-2xl border bg-card p-8 text-center">
            <Database aria-hidden="true" className="mx-auto size-9 text-primary" />
            <h2 className="mt-4 font-heading text-2xl font-semibold">{data.total > 0 ? 'На этой странице нет продуктов' : query ? 'Продукты не найдены' : collection === 'russian' ? 'Русский набор пока пуст' : 'Справочник пока пуст'}</h2>
            <p className="mx-auto mt-3 max-w-xl leading-7 text-muted-foreground">{data.total > 0 ? 'Вернись к первой странице результатов.' : query ? 'Попробуй другое название, в том числе исходное английское, или сбрось поиск.' : collection === 'russian' ? 'Записи появятся после применения русского набора. Полная база доступна через «Весь справочник».' : 'Продукты появятся после импорта справочника в базу. Инструкция есть в README проекта; каталог рецептов и кладовая хранятся отдельно.'}</p>
            {page > 0 && <Button asChild className="mt-5" variant="outline"><Link to={productListPath(query, 0, collection)}>К первой странице</Link></Button>}
            {query && <Button className="mt-5" onClick={clear} variant="outline">Показать все продукты</Button>}
          </div> : <>
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {data.items.map((product) => <Card className="h-full" key={product.id}>
                <CardHeader>
                  <p className="text-xs font-medium text-muted-foreground">{product.category ?? 'Без категории'}</p>
                  <h2 className="mt-2 font-heading text-lg font-semibold leading-7"><Link className="break-words hover:text-primary hover:underline" to={`/products/${product.id}${productSearch(query, page, collection)}`}>{product.name}</Link></h2>
                </CardHeader>
                <CardContent className="mt-auto grid gap-3">
                  <p className="text-lg font-semibold tabular-nums">{nutrientText(product.per100g.energyKcal, 'ккал')}<span className="ml-1 text-sm font-normal text-muted-foreground">/ 100 г</span></p>
                  <p className="text-xs leading-5 text-muted-foreground">{product.source.name}</p>
                  {product.translation && <Badge className="w-fit" variant="secondary">{product.translation.method === 'CURATED' ? 'Русский набор проекта' : 'Машинный перевод'}</Badge>}
                  {!product.stateConfirmed && <Badge className="w-fit" variant="outline">Нужна проверка состояния</Badge>}
                </CardContent>
              </Card>)}
            </div>
            <nav aria-label="Страницы продуктов" className="mt-7 flex flex-wrap items-center justify-between gap-3">
              <Button disabled={page === 0} onClick={() => navigate(productListPath(query, page - 1, collection))} variant="outline" aria-label="Предыдущая страница">
                <ArrowLeft aria-hidden="true" data-icon="inline-start" />Назад
              </Button>
              <p aria-live="polite" className="text-sm text-muted-foreground">Страница {page + 1} из {Math.max(1, Math.ceil(data.total / data.size))}</p>
              <Button disabled={!data.hasNext || page >= 1_000_000} onClick={() => navigate(productListPath(query, page + 1, collection))} variant="outline" aria-label="Следующая страница">
                Далее<ArrowRight aria-hidden="true" data-icon="inline-end" />
              </Button>
            </nav>
          </>}
        </>}
      </>}
    </main>
  )
}
