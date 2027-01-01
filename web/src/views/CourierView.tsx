import { useCallback, useEffect, useMemo, useState } from 'react'
import { api, ApiError } from '../api'
import { ProfileSetupForm } from '../components/ProfileSetupForm'
import { EmptyView, ErrorView, InlineAlert, LoadingView, OFFLINE_MESSAGE } from '../components/StateViews'
import { formatAddress, formatTime } from '../format'
import { useInOrder } from '../hooks/useInOrder'
import { useVisibilityPolling } from '../hooks/usePolling'
import type { Courier, Delivery } from '../types'

const COURIER_STATE_LABEL = {
  OFF_DUTY: 'Off duty',
  FREE: 'On duty · Ready for a delivery',
  BUSY: 'On a delivery',
} as const

export function CourierView() {
  const [courier, setCourier] = useState<Courier | null>(null)
  const [needsProfile, setNeedsProfile] = useState(false)
  const [deliveries, setDeliveries] = useState<Delivery[]>([])

  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [actionAlert, setActionAlert] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [busyAction, setBusyAction] = useState<string | null>(null)

  const ask = useInOrder()

  const loadAll = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    if (!options?.silent) {
      setLoading(true)
      setError(null)
    }
    const isNew = ask()
    try {
      const me = await api.getCourierMe(options?.signal)
      if (!isNew()) return
      setCourier(me)
      setNeedsProfile(false)

      const list = await api.getDeliveries(options?.signal)
      if (!isNew()) return
      setDeliveries(list)
      setError(null)
      setOffline(false)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (!isNew()) return
      if (err instanceof ApiError && err.status === 404) {
        setCourier(null)
        setNeedsProfile(true)
        setDeliveries([])
        setError(null)
      } else {
        const msg = err instanceof Error ? err.message : 'Could not load your courier profile.'
        if (!options?.silent) {
          setError(msg)
        } else if (!(err instanceof ApiError && err.status === 401)) {
          setOffline(true)
        }
      }
    } finally {
      if (!options?.silent) {
        setLoading(false)
      }
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void loadAll({ signal: controller.signal })
    return () => controller.abort()
  }, [loadAll])

  const isOnDuty = courier !== null && courier.state !== 'OFF_DUTY'

  useVisibilityPolling(
    () => {
      void loadAll({ silent: true })
    },
    5000,
    isOnDuty,
  )

  const activeDelivery = useMemo(
    () => deliveries.find((d) => d.state === 'ASSIGNED' || d.state === 'PICKED_UP') ?? null,
    [deliveries],
  )

  const pastDeliveries = useMemo(
    () => deliveries.filter((d) => d.state === 'DELIVERED' || d.state === 'CANCELLED'),
    [deliveries],
  )

  const runAction = async (key: string, fn: () => Promise<void>) => {
    setBusyAction(key)
    setActionAlert(null)
    try {
      await fn()
      await loadAll({ silent: true })
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not complete that action.'
      setActionAlert(msg)
      if (err instanceof ApiError && err.status === 409) {
        await loadAll({ silent: true })
      }
    } finally {
      setBusyAction(null)
    }
  }

  return (
    <section className="page-section courier-page">
      <div className="page-header">
        <div>
          <h1 id="main-heading" tabIndex={-1}>
            Deliveries
          </h1>
          {courier && (
            <p className="muted">
              {courier.firstName} {courier.lastName}
            </p>
          )}
        </div>
      </div>

      {loading && <LoadingView label="Loading courier workspace…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void loadAll()} />}

      {!loading && !error && needsProfile && (
        <ProfileSetupForm
          title="Set up your courier profile"
          description="Customers see your first name while you bring their food."
          submitLabel="Save name"
          onSubmit={async (firstName, lastName) => {
            await api.createCourier({ firstName, lastName })
            await loadAll()
          }}
        />
      )}

      {!loading && !error && courier && (
        <>
          <div className="card duty-card">
            <div className="duty-card-info">
              <span
                className={
                  courier.state === 'OFF_DUTY'
                    ? 'badge badge-neutral'
                    : courier.state === 'BUSY'
                      ? 'badge badge-warning'
                      : 'badge badge-live'
                }
              >
                {COURIER_STATE_LABEL[courier.state]}
              </span>
              <p className="muted small">
                {courier.state === 'OFF_DUTY'
                  ? 'Start work when you are ready for your next delivery.'
                  : 'Checking for updates every 5 seconds while you are on duty.'}
              </p>
            </div>

            {courier.state === 'OFF_DUTY' ? (
              <button
                type="button"
                className="btn btn-primary"
                disabled={busyAction !== null}
                onClick={() => void runAction('on-duty', () => api.goOnDuty(courier.id))}
              >
                {busyAction === 'on-duty' ? 'Starting…' : 'Start work'}
              </button>
            ) : (
              <button
                type="button"
                className="btn btn-secondary"
                disabled={busyAction !== null}
                onClick={() => void runAction('off-duty', () => api.goOffDuty(courier.id))}
              >
                {busyAction === 'off-duty' ? 'Stopping…' : 'Stop work'}
              </button>
            )}
          </div>

          {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}
          {actionAlert && (
            <InlineAlert message={actionAlert} onDismiss={() => setActionAlert(null)} />
          )}

          {activeDelivery ? (
            <section className="card active-delivery-card" aria-label="Current delivery">
              <div className="delivery-card-header">
                <div>
                  <span className="badge badge-live">
                    {activeDelivery.state === 'ASSIGNED'
                      ? 'Assigned · Head to restaurant'
                      : 'Picked up · Head to customer'}
                  </span>
                  <h2 className="delivery-title">{activeDelivery.restaurantName}</h2>
                </div>
                <div className="delivery-meta">
                  <span className="muted small">Order #{activeDelivery.orderId}</span>
                  <span className="info-chip">Ready by {formatTime(activeDelivery.readyBy)}</span>
                </div>
              </div>

              <div className="delivery-stops">
                <div
                  className={`delivery-stop ${activeDelivery.state === 'ASSIGNED' ? 'delivery-stop-current' : 'delivery-stop-done'}`}
                >
                  <span className="small-label">1. Pick up</span>
                  <strong>{activeDelivery.restaurantName}</strong>
                  <p>{formatAddress(activeDelivery.pickupAddress)}</p>
                </div>

                <div
                  className={`delivery-stop ${activeDelivery.state === 'PICKED_UP' ? 'delivery-stop-current' : ''}`}
                >
                  <span className="small-label">2. Deliver to</span>
                  <p>{formatAddress(activeDelivery.deliveryAddress)}</p>
                </div>
              </div>

              {activeDelivery.state === 'ASSIGNED' ? (
                <button
                  type="button"
                  className="btn btn-primary btn-lg btn-block"
                  disabled={busyAction !== null || !activeDelivery.foodReady}
                  onClick={() =>
                    void runAction('picked-up', () =>
                      api.markDeliveryPickedUp(activeDelivery.orderId),
                    )
                  }
                >
                  {busyAction === 'picked-up'
                    ? 'Updating…'
                    : activeDelivery.foodReady
                      ? 'Picked up'
                      : 'The kitchen is still working'}
                </button>
              ) : (
                <button
                  type="button"
                  className="btn btn-primary btn-lg btn-block"
                  disabled={busyAction !== null}
                  onClick={() =>
                    void runAction('delivered', () =>
                      api.markDeliveryDelivered(activeDelivery.orderId),
                    )
                  }
                >
                  {busyAction === 'delivered' ? 'Updating…' : 'Delivered'}
                </button>
              )}
            </section>
          ) : (
            <EmptyView
              title={courier.state === 'OFF_DUTY' ? 'You are off duty' : 'Waiting for a delivery'}
              message={
                courier.state === 'OFF_DUTY'
                  ? 'Tap "Start work" above when you are ready to take deliveries.'
                  : 'You are free and online. The next available order will appear here automatically.'
              }
            />
          )}

          <section className="past-deliveries">
            <h2>Recent deliveries</h2>
            {pastDeliveries.length === 0 ? (
              <EmptyView
                title="No completed deliveries yet"
                message="Finished deliveries will show up here."
              />
            ) : (
              <ul className="deliveries-list" role="list">
                {pastDeliveries.map((delivery) => (
                  <li key={delivery.orderId} className="card past-delivery-row">
                    <div>
                      <strong>
                        {delivery.restaurantName}{' '}
                        <span className="muted small">· Order #{delivery.orderId}</span>
                      </strong>
                      <p className="muted small">{formatAddress(delivery.deliveryAddress)}</p>
                    </div>
                    <span
                      className={
                        delivery.state === 'CANCELLED' ? 'badge badge-danger' : 'badge badge-neutral'
                      }
                    >
                      {delivery.state === 'DELIVERED' ? 'Delivered' : 'Cancelled'}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
    </section>
  )
}
