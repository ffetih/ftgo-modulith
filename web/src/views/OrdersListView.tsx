import { useCallback, useEffect, useState } from 'react'
import { api } from '../api'
import { EmptyView, ErrorView, LoadingView } from '../components/StateViews'
import { formatDateTime, formatMoney, ORDER_STATE_LABEL, STEP_LABEL } from '../format'
import { useInOrder } from '../hooks/useInOrder'
import { useVisibilityPolling } from '../hooks/usePolling'
import type { Order, Tracking } from '../types'

interface OrdersListViewProps {
  onOpenOrder: (id: number) => void
  onBrowseRestaurants: () => void
}

export function OrdersListView({ onOpenOrder, onBrowseRestaurants }: OrdersListViewProps) {
  const [orders, setOrders] = useState<Order[] | null>(null)
  const [trackingByOrder, setTrackingByOrder] = useState<Record<number, Tracking>>({})
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const ask = useInOrder()

  // silent: the list stays on the page while it loads again, also when that does not work
  const load = useCallback(async (signal?: AbortSignal, silent = false) => {
    if (!silent) setLoading(true)
    const isNew = ask()
    try {
      const orderList = await api.getOrders(signal)
      if (!isNew()) return
      setOrders(orderList)
      setError(null)

      if (orderList.length > 0) {
        try {
          const trackings = await api.getTrackingBatch(
            orderList.map((o) => o.id),
            signal,
          )
          const map: Record<number, Tracking> = {}
          for (const t of trackings) {
            map[t.orderId] = t
          }
          if (isNew()) setTrackingByOrder(map)
        } catch {
          // Order list is still usable even if batch tracking fails
        }
      } else {
        setTrackingByOrder({})
      }
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (!isNew()) return
      if (!silent) setError(err instanceof Error ? err.message : 'Could not load your orders.')
    } finally {
      setLoading(false)
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void load(controller.signal)
    return () => controller.abort()
  }, [load])

  useVisibilityPolling(() => void load(undefined, true), 10_000, orders !== null)

  return (
    <section className="page-section">
      <div className="page-header">
        <div>
          <h1 id="main-heading" tabIndex={-1}>
            Your orders
          </h1>
          <p className="muted">Open any order to follow it live or check its receipt.</p>
        </div>
      </div>

      {loading && <LoadingView label="Loading your orders…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void load()} />}

      {!loading && !error && orders && orders.length === 0 && (
        <EmptyView
          title="No orders yet"
          message="Pick a restaurant and choose a meal to place your first order."
          action={
            <button type="button" className="btn btn-primary" onClick={onBrowseRestaurants}>
              Browse restaurants
            </button>
          }
        />
      )}

      {!loading && !error && orders && orders.length > 0 && (
        <ul className="orders-list" role="list">
          {orders.map((order) => {
            const tracking = trackingByOrder[order.id]
            const lastStep = tracking?.steps[tracking.steps.length - 1]
            const statusText = lastStep ? STEP_LABEL[lastStep.step] : ORDER_STATE_LABEL[order.state]
            const isFinished =
              tracking?.finished ??
              (order.state === 'CANCELLED' || order.state === 'PAYMENT_DECLINED')
            const isProblem =
              lastStep?.step === 'PAYMENT_DECLINED' ||
              lastStep?.step === 'CANCELLED' ||
              order.state === 'PAYMENT_DECLINED' ||
              order.state === 'CANCELLED'
            const isNeedsAction = lastStep?.step === 'CONFIRMATION_NEEDED'

            return (
              <li key={order.id} className="card order-summary-card">
                <div className="order-summary-top">
                  <div>
                    <h2 className="order-card-title">
                      {order.restaurantName}
                    </h2>
                    <p className="muted small">
                      Order #{order.id} · {formatDateTime(order.placedAt)}
                    </p>
                  </div>
                  <span
                    className={
                      isProblem
                        ? 'badge badge-danger'
                        : isNeedsAction
                          ? 'badge badge-warning'
                          : isFinished
                            ? 'badge badge-neutral'
                            : 'badge badge-live'
                    }
                  >
                    {statusText}
                  </span>
                </div>

                <p className="order-lines-preview">
                  {order.lines.map((line) => `${line.quantity} × ${line.name}`).join(', ')}
                </p>

                <div className="order-summary-bottom">
                  <strong>{formatMoney(order.total)}</strong>
                  <a
                    href={`#/orders/${order.id}`}
                    className="btn btn-primary btn-sm"
                    onClick={(e) => {
                      e.preventDefault()
                      onOpenOrder(order.id)
                    }}
                  >
                    {isFinished ? 'View order' : 'Follow live'}
                  </a>
                </div>
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}
