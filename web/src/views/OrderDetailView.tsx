import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../api'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { MyReview } from '../components/Reviews'
import { ErrorView, InlineAlert, LoadingView } from '../components/StateViews'
import {
  formatAddress,
  formatDateTime,
  formatMoney,
  formatStepDetail,
  formatTime,
  isHttpUrl,
  ORDER_STATE_LABEL,
  STEP_LABEL,
} from '../format'
import { useInOrder } from '../hooks/useInOrder'
import type { Order, Payment, Step, Tracking } from '../types'

const HAPPY_PATH: { step: Step; shortLabel: string }[] = [
  { step: 'PAID', shortLabel: 'Paid' },
  { step: 'ACCEPTED', shortLabel: 'Accepted' },
  { step: 'PREPARING', shortLabel: 'Cooking' },
  { step: 'READY', shortLabel: 'Ready' },
  { step: 'ON_THE_WAY', shortLabel: 'On the way' },
  { step: 'DELIVERED', shortLabel: 'Delivered' },
]

const CANCELLABLE_STATES = new Set(['AWAITING_PAYMENT', 'PLACED', 'ACCEPTED'])

interface OrderDetailViewProps {
  orderId: number
  onBackToOrders: () => void
  onOpenRestaurant: (restaurantId: number) => void
}

export function OrderDetailView({
  orderId,
  onBackToOrders,
  onOpenRestaurant,
}: OrderDetailViewProps) {
  const [order, setOrder] = useState<Order | null>(null)
  const [tracking, setTracking] = useState<Tracking | null>(null)
  const [payment, setPayment] = useState<Payment | null>(null)
  const [paymentError, setPaymentError] = useState<string | null>(null)

  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [streamError, setStreamError] = useState<string | null>(null)
  const [streamStatus, setStreamStatus] = useState<'connecting' | 'live' | 'reconnecting' | 'closed'>('connecting')

  const [confirmCancelOpen, setConfirmCancelOpen] = useState(false)
  const [cancelling, setCancelling] = useState(false)
  const [actionAlert, setActionAlert] = useState<string | null>(null)

  const [streamEpoch, setStreamEpoch] = useState(0)
  const lastStepCountRef = useRef(-1)

  const ask = useInOrder()

  const loadOrder = useCallback(
    async (signal?: AbortSignal) => {
      const isNew = ask()
      try {
        const fetched = await api.getOrder(orderId, signal)
        if (!isNew()) return
        setOrder(fetched)
        setLoadError(null)
      } catch (err) {
        if (err instanceof DOMException && err.name === 'AbortError') return
        if (!isNew()) return
        setLoadError(
          err instanceof ApiError && err.status === 404
            ? 'We could not find this order.'
            : err instanceof Error
              ? err.message
              : 'Could not load this order.',
        )
      } finally {
        setLoading(false)
      }
    },
    [ask, orderId],
  )

  useEffect(() => {
    setLoading(true)
    setOrder(null)
    setTracking(null)
    setPayment(null)
    setPaymentError(null)
    setLoadError(null)
    setStreamError(null)
    setActionAlert(null)
    lastStepCountRef.current = -1

    const controller = new AbortController()
    void loadOrder(controller.signal)
    return () => controller.abort()
  }, [loadOrder])

  useEffect(() => {
    let disposed = false
    setStreamStatus('connecting')
    setStreamError(null)

    const stream = new EventSource(`/tracking/${orderId}/stream`)

    stream.onopen = () => {
      if (!disposed) {
        setStreamStatus('live')
        setStreamError(null)
      }
    }

    const handleTrackingEvent = (event: MessageEvent) => {
      if (disposed) return
      try {
        const next = JSON.parse(event.data) as Tracking
        setTracking(next)
        setStreamStatus(next.finished ? 'closed' : 'live')
        setStreamError(null)

        if (next.finished) {
          stream.close()
        }

        // also for the first one: it can be newer than the order that we have
        if (next.steps.length !== lastStepCountRef.current) {
          void loadOrder()
        }
        lastStepCountRef.current = next.steps.length
      } catch {
        // Ignore malformed event payloads
      }
    }

    stream.addEventListener('tracking', handleTrackingEvent as EventListener)

    stream.onerror = () => {
      if (disposed) return
      if (stream.readyState === EventSource.CLOSED) {
        setStreamStatus('closed')
        void api
          .getTracking(orderId)
          .then((snapshot) => {
            if (disposed) return
            setTracking(snapshot)
            if (!snapshot.finished) {
              setStreamError('Live updates stopped. You can reload to reconnect.')
            }
          })
          .catch((err) => {
            if (disposed) return
            if (err instanceof ApiError && err.status === 401) {
              setStreamError('Your session has ended. Log in again to keep following this order.')
            } else if (err instanceof ApiError && err.status === 404) {
              setStreamError('We could not find live updates for this order.')
            } else {
              setStreamError(err instanceof Error ? err.message : 'Live updates are unavailable.')
            }
          })
      } else {
        setStreamStatus('reconnecting')
      }
    }

    return () => {
      disposed = true
      stream.removeEventListener('tracking', handleTrackingEvent as EventListener)
      stream.close()
    }
  }, [orderId, streamEpoch, loadOrder])

  const lastStep = tracking && tracking.steps.length > 0 ? tracking.steps[tracking.steps.length - 1] : null
  const needsConfirmation = lastStep?.step === 'CONFIRMATION_NEEDED'

  useEffect(() => {
    if (!needsConfirmation) {
      setPayment(null)
      setPaymentError(null)
      return
    }
    const controller = new AbortController()
    setPaymentError(null)
    void api
      .getPayment(orderId, controller.signal)
      .then((data) => setPayment(data))
      .catch((err) => {
        if (err instanceof DOMException && err.name === 'AbortError') return
        setPaymentError(err instanceof Error ? err.message : 'Could not load bank confirmation details.')
      })
    return () => controller.abort()
  }, [needsConfirmation, orderId])

  const handleConfirmCancel = async () => {
    setConfirmCancelOpen(false)
    setCancelling(true)
    setActionAlert(null)
    try {
      await api.cancelOrder(orderId)
      await loadOrder()
      const freshTracking = await api.getTracking(orderId).catch(() => null)
      if (freshTracking) setTracking(freshTracking)
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not cancel this order.'
      setActionAlert(msg)
      if (err instanceof ApiError && err.status === 409) {
        await loadOrder()
        const freshTracking = await api.getTracking(orderId).catch(() => null)
        if (freshTracking) setTracking(freshTracking)
      }
    } finally {
      setCancelling(false)
    }
  }

  const receivedStep = tracking?.steps.find((s) => s.step === 'RECEIVED')
  const displayRestaurant = order?.restaurantName ?? receivedStep?.detail
  const courierStep = tracking?.steps.find((s) => s.step === 'COURIER_FOUND')
  const reachedSteps = new Set(tracking?.steps.map((s) => s.step) ?? [])

  const isCancelled =
    reachedSteps.has('CANCELLED') || order?.state === 'CANCELLED'
  const isDeclined =
    reachedSteps.has('PAYMENT_DECLINED') || order?.state === 'PAYMENT_DECLINED'
  const isDelivered = reachedSteps.has('DELIVERED')
  // not the same as cancelled: the money can still be on its way
  const isFinished = tracking ? tracking.finished : isCancelled || isDeclined

  const canCancel =
    order !== null &&
    CANCELLABLE_STATES.has(order.state) &&
    !isCancelled &&
    !isDeclined &&
    !isDelivered &&
    !reachedSteps.has('PREPARING') &&
    !reachedSteps.has('READY') &&
    !reachedSteps.has('ON_THE_WAY')

  const headline = lastStep
    ? STEP_LABEL[lastStep.step]
    : order
      ? ORDER_STATE_LABEL[order.state]
      : 'Sending your order…'

  const headlineDetail = lastStep ? formatStepDetail(lastStep.step, lastStep.detail) : null

  return (
    <section className="page-section">
      <p className="breadcrumb">
        <a
          href="#/orders"
          onClick={(e) => {
            e.preventDefault()
            onBackToOrders()
          }}
        >
          ← Your orders
        </a>
      </p>

      {loading && <LoadingView label="Loading order…" />}

      {!loading && loadError && !tracking && (
        <ErrorView
          message={loadError}
          onRetry={() => {
            setLoading(true)
            void loadOrder()
            setStreamEpoch((n) => n + 1)
          }}
        />
      )}

      {!loading && (order || tracking) && (
        <div className="tracking-layout">
          <div className="tracking-main">
            <div
              className={`card hero-status-card ${
                isDeclined || isCancelled
                  ? 'hero-status-danger'
                  : isDelivered
                    ? 'hero-status-success'
                    : needsConfirmation
                      ? 'hero-status-warning'
                      : 'hero-status-active'
              }`}
            >
              <div className="hero-status-meta">
                <span className="muted small">
                  Order #{orderId}
                  {displayRestaurant ? ` · ${displayRestaurant}` : ''}
                </span>
                {!isFinished && streamStatus === 'live' && (
                  <span className="live-pill">
                    <span className="live-dot" aria-hidden="true" />
                    Live
                  </span>
                )}
                {!isFinished && streamStatus === 'reconnecting' && (
                  <span className="badge badge-neutral">Reconnecting…</span>
                )}
                {isFinished && <span className="badge badge-neutral">Finished</span>}
              </div>

              <div aria-live="polite" aria-atomic="true">
                <h1 id="main-heading" tabIndex={-1} className="hero-status-title">
                  {headline}
                </h1>
                {headlineDetail && <p className="hero-status-detail">{headlineDetail}</p>}
                {!lastStep && (
                  <p className="hero-status-detail muted">
                    Just placed — waiting for the first update.
                  </p>
                )}
              </div>

              <div className="hero-chips">
                {order?.readyBy && !isCancelled && !isDeclined && (
                  <span className="info-chip">Ready by {formatTime(order.readyBy)}</span>
                )}
                {courierStep?.detail && !isCancelled && (
                  <span className="info-chip">Courier: {courierStep.detail}</span>
                )}
              </div>

              {!isCancelled && !isDeclined && (
                <ol className="progress-rail" aria-label="Order progress">
                  {HAPPY_PATH.map((stage) => {
                    const done = reachedSteps.has(stage.step)
                    const current = lastStep?.step === stage.step
                    return (
                      <li
                        key={stage.step}
                        className={`progress-node ${done ? 'is-done' : ''} ${current ? 'is-current' : ''}`}
                        aria-current={current ? 'step' : undefined}
                      >
                        <span className="progress-dot" aria-hidden="true" />
                        <span className="progress-label">{stage.shortLabel}</span>
                      </li>
                    )
                  })}
                </ol>
              )}

              {needsConfirmation && (
                <div className="confirmation-box">
                  <h2>Confirm with your bank</h2>
                  <p>
                    Your bank asks for one extra step before the kitchen receives your order
                    {payment ? ` (${formatMoney(payment.amount)})` : ''}.
                  </p>
                  {paymentError && <InlineAlert message={paymentError} />}
                  {payment && isHttpUrl(payment.confirmationUrl) && (
                    <a href={payment.confirmationUrl} className="btn btn-primary">
                      Go to my bank
                    </a>
                  )}
                  {payment && !isHttpUrl(payment.confirmationUrl) && (
                    <p className="muted small">
                      Waiting for the bank link. Please refresh in a moment if it does not appear.
                    </p>
                  )}
                </div>
              )}

              {isDeclined && (
                <div className="confirmation-box confirmation-box-danger">
                  <p>Your bank declined this card, so nothing was charged.</p>
                  {order && (
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      onClick={() => onOpenRestaurant(order.restaurantId)}
                    >
                      Try another card
                    </button>
                  )}
                </div>
              )}
            </div>

            {streamError && (
              <InlineAlert
                kind="warning"
                message={streamError}
                onDismiss={() => setStreamError(null)}
              />
            )}

            {actionAlert && (
              <InlineAlert message={actionAlert} onDismiss={() => setActionAlert(null)} />
            )}

            {isDelivered && order && <MyReview orderId={orderId} restaurantName={order.restaurantName} />}

            <div className="card timeline-card">
              <div className="section-header-row">
                <h2>Updates</h2>
                {!isFinished && streamStatus === 'closed' && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    onClick={() => setStreamEpoch((n) => n + 1)}
                  >
                    Try again
                  </button>
                )}
              </div>

              {!tracking || tracking.steps.length === 0 ? (
                <p className="muted">
                  Updates will appear here as soon as your order starts moving.
                </p>
              ) : (
                <ol className="timeline" role="list">
                  {[...tracking.steps].reverse().map((entry, idx) => {
                    const detailText = formatStepDetail(entry.step, entry.detail)
                    const isLatest = idx === 0
                    return (
                      <li
                        key={`${entry.step}-${entry.at}-${idx}`}
                        className={`timeline-item ${isLatest ? 'timeline-item-latest' : ''}`}
                      >
                        <span className="timeline-marker" aria-hidden="true" />
                        <div className="timeline-content">
                          <div className="timeline-row">
                            <span className="timeline-step">{STEP_LABEL[entry.step]}</span>
                            <time className="timeline-time muted small" dateTime={entry.at}>
                              {formatTime(entry.at)}
                            </time>
                          </div>
                          {detailText && <p className="timeline-detail muted">{detailText}</p>}
                        </div>
                      </li>
                    )
                  })}
                </ol>
              )}
            </div>
          </div>

          {order && (
            <aside className="tracking-sidebar">
              <div className="card receipt-card">
                <h2>Order summary</h2>
                <p className="muted small">Placed {formatDateTime(order.placedAt)}</p>

                <ul className="basket-list" role="list">
                  {order.lines.map((line) => (
                    <li key={line.menuItemId} className="basket-row">
                      <span>
                        {line.quantity} × {line.name}
                      </span>
                      <span>{formatMoney(line.price * line.quantity)}</span>
                    </li>
                  ))}
                </ul>

                <div className="basket-total">
                  <span>Total</span>
                  <strong>{formatMoney(order.total)}</strong>
                </div>

                <div className="receipt-address">
                  <h3 className="small-label">Delivery address</h3>
                  <p>{formatAddress(order.deliveryAddress)}</p>
                </div>

                {canCancel && (
                  <div className="quiet-danger-area">
                    <button
                      type="button"
                      className="btn btn-quiet-danger btn-sm"
                      onClick={() => setConfirmCancelOpen(true)}
                      disabled={cancelling}
                    >
                      {cancelling ? 'Cancelling…' : 'Cancel order'}
                    </button>
                  </div>
                )}
              </div>
            </aside>
          )}
        </div>
      )}

      <ConfirmDialog
        open={confirmCancelOpen}
        title="Cancel this order?"
        message="If the kitchen has not started cooking yet, your order will be cancelled and any payment refunded."
        confirmLabel="Yes, cancel order"
        cancelLabel="Keep order"
        busy={cancelling}
        onConfirm={() => void handleConfirmCancel()}
        onClose={() => setConfirmCancelOpen(false)}
      />
    </section>
  )
}
