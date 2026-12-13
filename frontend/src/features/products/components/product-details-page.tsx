import { useEffect, useState } from 'react'
import { ArrowLeft, ExternalLink, FileSearch } from 'lucide-react'
import { Link, useParams, useSearchParams } from 'react-router-dom'

import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { loadProduct, ProductApiError, type Product } from '@/features/products/api/product-catalog'
import { ProductError, ProductsLoading } from '@/features/products/components/product-feedback'
import { ProductNutrition } from '@/features/products/components/product-nutrition'
import { productListPath, publicationDateText, readProductLocation, safeSourceUrl } from '@/features/products/lib/product-location'

type DetailsState = { key: string } & (
  | { status: 'loading' }
  | { status: 'success'; product: Product }
  | { status: 'error'; message: string; notFound: boolean }
)
const stateNames = { RAW: 'Сырой', COOKED: 'Готовый', DRY: 'Сухой', AS_SOLD: 'Как продаётся' }

export function ProductDetailsPage() {
  const { productId } = useParams()
  const id = Number(productId)
  const validId = Boolean(productId && /^[1-9]\d*$/.test(productId)) && Number.isSafeInteger(id) && id > 0
  const [params] = useSearchParams()
  const location = readProductLocation(params)
  const back = location.error ? productListPath() : productListPath(location.query, location.page, location.collection)
  const [reload, setReload] = useState(0)
  const [state, setState] = useState<DetailsState>({ key: '', status: 'loading' })
  const key = JSON.stringify([id, reload])
  const current: DetailsState = state.key === key ? state : { key, status: 'loading' }

  useEffect(() => {
    if (!validId) return
    let active = true
    const controller = new AbortController()
    const requestKey = JSON.stringify([id, reload])
    loadProduct(id, controller.signal).then((product) => {
      if (active) setState({ key: requestKey, status: 'success', product })
    }).catch((failure: unknown) => {
      if (active) setState({ key: requestKey, status: 'error', message: failure instanceof Error ? failure.message : 'Не удалось загрузить продукт.', notFound: failure instanceof ProductApiError && failure.status === 404 })
    })
    return () => { active = false; controller.abort() }
  }, [id, validId, reload])

  const product = current.status === 'success' ? current.product : null
  const sourceUrl = product ? safeSourceUrl(product.source.url) : null
  return (
    <main className="mx-auto w-full max-w-6xl px-5 py-10 sm:px-8 sm:py-14">
      <Button asChild className="mb-7" variant="ghost"><Link to={back}>
        <ArrowLeft aria-hidden="true" data-icon="inline-start" />Вернуться к продуктам
      </Link></Button>
      {!product && <h1 className="mb-6 font-heading text-3xl font-semibold">Карточка продукта</h1>}
      {!validId ? <ProductError title="Некорректный номер продукта">Открой продукт из справочника.</ProductError> : <>
        {current.status === 'loading' && <ProductsLoading />}
        {current.status === 'error' && <ProductError title={current.notFound ? 'Продукт не найден' : 'Не удалось загрузить продукт'} onRetry={current.notFound ? undefined : () => setReload((value) => value + 1)}>{current.message}</ProductError>}
        {product && <>
          <header className="mb-6 rounded-3xl border bg-card p-6 sm:p-9">
            <p className="mb-4 text-sm font-semibold tracking-widest text-primary uppercase">Профиль продукта</p>
            <h1 className="max-w-4xl font-heading text-3xl font-semibold leading-tight tracking-tight break-words sm:text-4xl">{product.name}</h1>
            <div className="mt-5 flex flex-wrap gap-2">
              <Badge variant="secondary">{product.category ?? 'Без категории'}</Badge>
              <Badge variant="outline">{product.stateConfirmed && product.state ? stateNames[product.state] : 'Состояние не подтверждено'}</Badge>
              {product.translation && <Badge variant="outline">{product.translation.method === 'CURATED' ? 'Русский набор проекта' : 'Машинный перевод'}</Badge>}
            </div>
            {!product.stateConfirmed && <p className="mt-4 max-w-3xl text-sm leading-6 text-muted-foreground">До использования в расчёте проверь состояние, съедобную часть и особенности продукта. Слова в исходном названии не заменяют подтверждение соответствия ингредиенту.</p>}
          </header>
          <ProductNutrition product={product} />
          <section aria-label="Источник данных продукта" className="mt-6 rounded-2xl border bg-card p-6 sm:p-8">
            <h2 className="flex items-center gap-2 font-heading text-2xl font-semibold"><FileSearch aria-hidden="true" className="size-6 text-primary" />Источник данных</h2>
            <dl className="mt-6 grid gap-6 sm:grid-cols-2">
              <div><dt className="text-sm text-muted-foreground">Оригинальное название</dt><dd className="mt-1 break-words">{product.originalName}</dd></div>
              {product.originalCategory && <div><dt className="text-sm text-muted-foreground">Оригинальная категория</dt><dd className="mt-1 break-words">{product.originalCategory}</dd></div>}
              <div><dt className="text-sm text-muted-foreground">Источник</dt><dd className="mt-1">{sourceUrl ? <a className="inline-flex items-center gap-1 text-primary underline underline-offset-4" href={sourceUrl} rel="noopener noreferrer" target="_blank">{product.source.name}<ExternalLink aria-hidden="true" className="size-4 shrink-0" /></a> : <><span>{product.source.name}</span><p className="mt-1 text-sm text-muted-foreground">Ссылка на источник недоступна.</p></>}</dd></div>
              <div><dt className="text-sm text-muted-foreground">Набор данных</dt><dd className="mt-1 break-words">{product.source.dataset}</dd></div>
              <div><dt className="text-sm text-muted-foreground">Версия источника</dt><dd className="mt-1 break-words">{product.source.version}</dd></div>
              <div><dt className="text-sm text-muted-foreground">Идентификатор в источнике</dt><dd className="mt-1 break-words">{product.source.externalId}</dd></div>
              <div><dt className="text-sm text-muted-foreground">Дата публикации</dt><dd className="mt-1">{publicationDateText(product.source.publicationDate)}</dd></div>
            </dl>
            {product.translation?.method === 'MACHINE' && <p className="mt-6 text-sm leading-6 text-muted-foreground">Переведено локальной моделью {product.translation.model}. {product.translation.reviewed ? 'Перевод проверен.' : 'Перевод пока не проверен человеком: при сомнениях сверься с оригиналом.'} КБЖУ и сведения об источнике взяты из оригинала, а не сгенерированы моделью.</p>}
            {product.translation?.method === 'CURATED' && <p className="mt-6 text-sm leading-6 text-muted-foreground">Подготовлено для проекта с помощью ИИ. Версия набора: {product.translation.catalogVersion}. {product.translation.reviewed ? 'Перевод проверен.' : 'Проверка человеком пока не отмечена; сверь описание с оригиналом.'} КБЖУ и источник не изменены.</p>}
            {!product.nameRu && <p className="mt-6 text-sm leading-6 text-muted-foreground">Русское название пока не добавлено. Показано исходное описание; перевод выполняется отдельно, а не во время поиска.</p>}
          </section>
        </>}
      </>}
    </main>
  )
}
