import type { ReactNode } from 'react'
import { AlertTriangle, RefreshCw } from 'lucide-react'

import { Button } from '@/components/ui/button'

export function ProductsLoading() {
  return <div className="rounded-2xl border bg-card p-8 text-muted-foreground" role="status">Загружаем продукты…</div>
}

export function ProductError({ title, children, onRetry }: { title: string; children: ReactNode; onRetry?: () => void }) {
  return (
    <div className="rounded-2xl border border-destructive/30 bg-card p-6 sm:p-8" role="alert">
      <AlertTriangle aria-hidden="true" className="mb-3 size-7 text-destructive" />
      <h2 className="font-heading text-xl font-semibold">{title}</h2>
      <div className="mt-2 text-muted-foreground">{children}</div>
      {onRetry && <Button className="mt-5" onClick={onRetry} variant="outline">
        <RefreshCw aria-hidden="true" data-icon="inline-start" />Повторить
      </Button>}
    </div>
  )
}
