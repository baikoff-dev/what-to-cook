import { queryError, type ProductCollection } from '@/features/products/api/product-catalog'

export function readProductLocation(params: URLSearchParams) {
  const query = params.get('query') ?? ''
  const rawCollection = params.get('collection') ?? 'all'
  const invalidCollection = !['all', 'russian'].includes(rawCollection) || params.getAll('collection').length > 1
  const collection: ProductCollection = rawCollection === 'russian' ? 'russian' : 'all'
  const rawPage = params.get('page') ?? '0'
  const page = Number(rawPage)
  const invalidPage = !/^(0|[1-9]\d*)$/.test(rawPage) || !Number.isSafeInteger(page) || page > 1_000_000
  const error = queryError(query) ?? (invalidPage || invalidCollection || params.getAll('page').length > 1 || params.getAll('query').length > 1
    ? 'Некорректные параметры поиска продуктов. Сбрось параметры или выполни новый поиск.' : null)
  return { query, page: invalidPage ? 0 : page, collection, error }
}

export function productSearch(query: string, page: number, collection: ProductCollection = 'all') {
  const params = new URLSearchParams()
  if (collection !== 'all') params.set('collection', collection)
  if (query) params.set('query', query)
  if (page > 0) params.set('page', String(page))
  return params.size ? `?${params}` : ''
}

export function productListPath(query = '', page = 0, collection: ProductCollection = 'all') { return `/products${productSearch(query, page, collection)}` }

export function safeSourceUrl(value: string): string | null {
  try {
    const url = new URL(value)
    return url.protocol === 'https:' && url.hostname && !url.username && !url.password ? url.href : null
  } catch { return null }
}

const numberFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 })
export function nutrientText(value: number | null, unit: string) {
  if (value === null) return 'Нет данных'
  const formatted = value > 0 && value < 0.005 ? '<0,01' : numberFormat.format(value)
  return `${formatted} ${unit}`
}

export function publicationDateText(value: string | null) {
  if (value === null || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return 'Не указана'
  const date = new Date(`${value}T00:00:00Z`)
  if (!Number.isFinite(date.getTime()) || date.toISOString().slice(0, 10) !== value) return 'Не указана'
  return new Intl.DateTimeFormat('ru-RU', { timeZone: 'UTC' }).format(date)
}
