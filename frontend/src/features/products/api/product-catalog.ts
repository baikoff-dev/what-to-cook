export type ProductCollection = 'all' | 'russian'
export type ProductTranslation =
  | { method: 'MACHINE'; model: string; reviewed: boolean; catalogVersion?: null }
  | { method: 'CURATED'; model: null; reviewed: boolean; catalogVersion: string }

export interface Product {
  id: number
  name: string
  nameRu: string | null
  originalName: string
  category: string | null
  originalCategory?: string | null
  translation?: ProductTranslation | null
  state: 'RAW' | 'COOKED' | 'DRY' | 'AS_SOLD' | null
  stateConfirmed: boolean
  per100g: {
    energyKcal: number | null
    proteinGrams: number | null
    fatGrams: number | null
    carbohydrateGrams: number | null
  }
  source: {
    code: string
    name: string
    dataset: string
    externalId: string
    version: string
    url: string
    publicationDate: string | null
  }
}

export interface ProductPage {
  items: Product[]
  total: number
  page: number
  size: number
  hasNext: boolean
}

export class ProductApiError extends Error {
  readonly status: number | null
  constructor(message: string, status: number | null = null) {
    super(message)
    this.name = 'ProductApiError'
    this.status = status
  }
}

export const PRODUCT_PAGE_SIZE = 25

export function queryError(query: string): string | null {
  if (query.length > 200) return 'Название для поиска должно быть не длиннее 200 символов.'
  if (query.trim().split(/\s+/).length > 20) return 'В поиске можно указать не больше 20 слов.'
  return null
}

export async function loadProducts(query: string, page: number, signal?: AbortSignal, collection: ProductCollection = 'all'): Promise<ProductPage> {
  if (collection !== 'all' && collection !== 'russian') throw new ProductApiError('Выбери весь справочник или русский набор продуктов.')
  const error = queryError(query)
  if (error || !Number.isSafeInteger(page) || page < 0 || page > 1_000_000) {
    throw new ProductApiError(error ?? 'Некорректный номер страницы продуктов.')
  }
  const params = new URLSearchParams()
  if (query) params.set('query', query)
  params.set('page', String(page))
  params.set('size', String(PRODUCT_PAGE_SIZE))
  if (collection !== 'all') params.set('collection', collection)
  const value = await requestJson(`/api/products?${params}`, signal)
  if (!isRecord(value) || !Array.isArray(value.items) || !value.items.every(isProduct)
    || !isNonnegativeInteger(value.total) || value.page !== page || value.size !== PRODUCT_PAGE_SIZE
    || typeof value.hasNext !== 'boolean' || value.items.length > PRODUCT_PAGE_SIZE) {
    throw invalidResponse()
  }
  return value as unknown as ProductPage
}

export async function loadProduct(id: number, signal?: AbortSignal): Promise<Product> {
  if (!Number.isSafeInteger(id) || id < 1) throw new ProductApiError('Некорректный номер продукта.')
  const value = await requestJson(`/api/products/${id}`, signal)
  if (!isProduct(value) || value.id !== id) throw invalidResponse()
  return value
}

async function requestJson(path: string, signal?: AbortSignal): Promise<unknown> {
  let response: Response
  try {
    response = await fetch(path, { signal })
  } catch {
    throw new ProductApiError('Не удалось связаться с сервером. Проверь запуск backend и попробуй ещё раз.')
  }
  const value: unknown = await response.json().catch(() => null)
  if (!response.ok) {
    const message = isRecord(value) && typeof value.message === 'string'
      && value.message.trim() && value.message.length <= 300 ? value.message : 'Не удалось загрузить продукты.'
    throw new ProductApiError(message, response.status)
  }
  return value
}

function invalidResponse() { return new ProductApiError('Сервер вернул некорректные данные продуктов. Попробуй загрузить их ещё раз.') }
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}
function isNonnegativeInteger(value: unknown): value is number { return Number.isSafeInteger(value) && Number(value) >= 0 }
function isNullableString(value: unknown) { return value === null || typeof value === 'string' }
function isNutrient(value: unknown) { return value === null || (typeof value === 'number' && Number.isFinite(value) && value >= 0) }
function isTranslation(value: unknown) {
  if (value === undefined || value === null) return true
  if (!isRecord(value) || typeof value.reviewed !== 'boolean') return false
  if (value.method === 'MACHINE') return typeof value.model === 'string' && Boolean(value.model.trim())
    && (value.catalogVersion === undefined || value.catalogVersion === null)
  return value.method === 'CURATED' && value.model === null && typeof value.catalogVersion === 'string'
    && /^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$/.test(value.catalogVersion)
}
function isProduct(value: unknown): value is Product {
  if (!isRecord(value) || !isNonnegativeInteger(value.id) || value.id === 0 || typeof value.name !== 'string'
    || !value.name.trim() || !isNullableString(value.nameRu) || typeof value.originalName !== 'string'
    || !isNullableString(value.category) || typeof value.stateConfirmed !== 'boolean'
    || (value.originalCategory !== undefined && !isNullableString(value.originalCategory))
    || !isTranslation(value.translation)
    || (value.state !== null && (typeof value.state !== 'string' || !['RAW', 'COOKED', 'DRY', 'AS_SOLD'].includes(value.state)))
    || !isRecord(value.per100g) || !isRecord(value.source)) return false
  const nutrients = value.per100g
  const source = value.source
  return ['energyKcal', 'proteinGrams', 'fatGrams', 'carbohydrateGrams'].every((key) => isNutrient(nutrients[key]))
    && ['code', 'name', 'dataset', 'externalId', 'version', 'url'].every((key) => typeof source[key] === 'string')
    && isNullableString(source.publicationDate)
}
