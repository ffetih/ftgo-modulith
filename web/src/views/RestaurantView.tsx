import { useCallback, useEffect, useId, useMemo, useState, type FormEvent } from 'react'
import { api, ApiError } from '../api'
import { AddressFields, cleanAddress, EMPTY_ADDRESS } from '../components/AddressFields'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { RatingBadge, useRatings } from '../components/Reviews'
import { EmptyView, ErrorView, InlineAlert, LoadingView, OFFLINE_MESSAGE } from '../components/StateViews'
import { formatAddress, formatMoney, formatTime } from '../format'
import { StatementCard } from '../components/Statement'
import { useInOrder } from '../hooks/useInOrder'
import { useVisibilityPolling } from '../hooks/usePolling'
import type { Address, MenuItem, Order, RestaurantWithMenu, Tracking } from '../types'

type MenuDraftItem = {
  key: string
  id: string
  name: string
  price: string
}

let draftCounter = 0
function nextDraftKey(): string {
  draftCounter += 1
  return `draft-${draftCounter}`
}

function makeItemId(name: string, used: Set<string>): string {
  const base =
    name
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, 40) || 'item'
  let candidate = base
  let suffix = 2
  while (used.has(candidate)) {
    candidate = `${base}-${suffix}`
    suffix += 1
  }
  used.add(candidate)
  return candidate
}

function toDraftItems(menu: MenuItem[]): MenuDraftItem[] {
  if (menu.length === 0) {
    return [{ key: nextDraftKey(), id: '', name: '', price: '' }]
  }
  return menu.map((item) => ({
    key: nextDraftKey(),
    id: item.id,
    name: item.name,
    price: item.price.toFixed(2),
  }))
}

function validateAndBuildMenu(
  drafts: MenuDraftItem[],
): { ok: true; menu: MenuItem[] } | { ok: false; error: string } {
  if (drafts.length === 0) {
    return { ok: false, error: 'Add at least one dish to the menu.' }
  }

  const usedIds = new Set<string>()
  const result: MenuItem[] = []

  for (const row of drafts) {
    const name = row.name.trim()
    if (!name) {
      return { ok: false, error: 'Every menu item needs a name.' }
    }
    const priceRaw = row.price.trim()
    const price = Number(priceRaw)
    if (!priceRaw || Number.isNaN(price) || price < 0) {
      return { ok: false, error: `Enter a valid price for "${name}".` }
    }
    const rounded = Math.round(price * 100) / 100
    if (Math.abs(price - rounded) > 1e-6) {
      return { ok: false, error: `Price for "${name}" can have at most two decimal places.` }
    }

    let id = row.id.trim()
    if (id) {
      if (usedIds.has(id)) {
        return { ok: false, error: `Two menu items have the same ID "${id}".` }
      }
      usedIds.add(id)
    } else {
      id = makeItemId(name, usedIds)
    }

    result.push({ id, name, price: rounded })
  }

  return { ok: true, menu: result }
}

interface MenuItemsEditorProps {
  items: MenuDraftItem[]
  onChange: (next: MenuDraftItem[]) => void
  disabled?: boolean
}

function MenuItemsEditor({ items, onChange, disabled = false }: MenuItemsEditorProps) {
  const baseId = useId()

  const updateRow = (key: string, field: 'name' | 'price', value: string) => {
    onChange(items.map((item) => (item.key === key ? { ...item, [field]: value } : item)))
  }

  const removeRow = (key: string) => {
    if (items.length <= 1) return
    onChange(items.filter((item) => item.key !== key))
  }

  const addRow = () => {
    onChange([...items, { key: nextDraftKey(), id: '', name: '', price: '' }])
  }

  return (
    <fieldset className="menu-editor-fieldset" disabled={disabled}>
      <legend>Menu items</legend>
      <div className="menu-editor-rows">
        {items.map((item, idx) => (
          <div key={item.key} className="menu-editor-row">
            <div className="field">
              <label htmlFor={`${baseId}-name-${idx}`}>
                Dish name <span aria-hidden="true">*</span>
              </label>
              <input
                id={`${baseId}-name-${idx}`}
                name={`menuName-${idx}`}
                type="text"
                required
                value={item.name}
                onChange={(e) => updateRow(item.key, 'name', e.target.value)}
              />
            </div>

            <div className="field field-price">
              <label htmlFor={`${baseId}-price-${idx}`}>
                Price (USD) <span aria-hidden="true">*</span>
              </label>
              <input
                id={`${baseId}-price-${idx}`}
                name={`menuPrice-${idx}`}
                type="text"
                inputMode="decimal"
                required
                value={item.price}
                onChange={(e) => updateRow(item.key, 'price', e.target.value)}
              />
            </div>

            <div className="menu-editor-remove">
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={() => removeRow(item.key)}
                disabled={disabled || items.length <= 1}
                aria-label={`Remove dish ${idx + 1}`}
              >
                Remove
              </button>
            </div>
          </div>
        ))}
      </div>

      <button type="button" className="btn btn-secondary btn-sm" onClick={addRow} disabled={disabled}>
        + Add another dish
      </button>
    </fieldset>
  )
}

interface OpenRestaurantFormProps {
  title: string
  description: string
  onCreated: (created?: RestaurantWithMenu) => Promise<void>
  onCancel?: () => void
}

function OpenRestaurantForm({ title, description, onCreated, onCancel }: OpenRestaurantFormProps) {
  const [name, setName] = useState('')
  const [address, setAddress] = useState<Address>(EMPTY_ADDRESS)
  const [menuDrafts, setMenuDrafts] = useState<MenuDraftItem[]>(() => [
    { key: nextDraftKey(), id: '', name: '', price: '' },
  ])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const baseId = useId()

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault()
    const trimmedName = name.trim()
    if (!trimmedName) {
      setError('Enter a name for your restaurant.')
      return
    }
    const cleaned = cleanAddress(address)
    if (!cleaned.street1 || !cleaned.city || !cleaned.zip) {
      setError('Enter your restaurant street address, city, and ZIP code.')
      return
    }

    const menuResult = validateAndBuildMenu(menuDrafts)
    if (!menuResult.ok) {
      setError(menuResult.error)
      return
    }

    setSubmitting(true)
    setError(null)
    try {
      const created = await api.createRestaurant({
        name: trimmedName,
        address: cleaned,
        menu: menuResult.menu,
      })
      await onCreated(created ?? undefined)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not open the restaurant.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="card form-card">
      <h2 id={`${baseId}-heading`}>{title}</h2>
      <p className="muted">{description}</p>

      {error && <InlineAlert message={error} onDismiss={() => setError(null)} />}

      <form onSubmit={handleSubmit} aria-labelledby={`${baseId}-heading`} className="stack-form">
        <div className="field">
          <label htmlFor={`${baseId}-name`}>
            Restaurant name <span aria-hidden="true">*</span>
          </label>
          <input
            id={`${baseId}-name`}
            name="restaurantName"
            type="text"
            required
            value={name}
            onChange={(e) => setName(e.target.value)}
            disabled={submitting}
          />
        </div>

        <AddressFields
          legend="Restaurant address"
          value={address}
          onChange={setAddress}
          disabled={submitting}
        />

        <MenuItemsEditor items={menuDrafts} onChange={setMenuDrafts} disabled={submitting} />

        <div className="form-actions">
          <button type="submit" className="btn btn-primary" disabled={submitting}>
            {submitting ? 'Opening…' : 'Open restaurant'}
          </button>
          {onCancel && (
            <button type="button" className="btn btn-secondary" onClick={onCancel} disabled={submitting}>
              Back
            </button>
          )}
        </div>
      </form>
    </div>
  )
}

const READY_IN_OPTIONS = [15, 30, 45] as const

interface KitchenBoardProps {
  restaurant: RestaurantWithMenu
}

function KitchenBoard({ restaurant }: KitchenBoardProps) {
  const [orders, setOrders] = useState<Order[] | null>(null)
  const [trackingByOrder, setTrackingByOrder] = useState<Record<number, Tracking>>({})
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [alertMessage, setAlertMessage] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [readyMinutesByOrder, setReadyMinutesByOrder] = useState<Record<number, number>>({})
  const [busyOrderId, setBusyOrderId] = useState<number | null>(null)
  const [cancelTargetId, setCancelTargetId] = useState<number | null>(null)

  const ask = useInOrder()

  const loadOrders = useCallback(
    async (options?: { silent?: boolean; signal?: AbortSignal }) => {
      if (!options?.silent) {
        setLoading(true)
      }
      const isNew = ask()
      try {
        const list = await api.getRestaurantOrders(restaurant.id, options?.signal)
        if (!isNew()) return
        setOrders(list)
        setError(null)
        setOffline(false)

        const readyIds = list.filter((o) => o.state === 'READY').map((o) => o.id)
        if (readyIds.length > 0) {
          try {
            const trackings = await api.getTrackingBatch(readyIds, options?.signal)
            const map: Record<number, Tracking> = {}
            for (const item of trackings) {
              map[item.orderId] = item
            }
            if (isNew()) setTrackingByOrder(map)
          } catch {
            // Keep existing tracking snapshot if batch tracking briefly fails
          }
        } else {
          setTrackingByOrder({})
        }
      } catch (err) {
        if (err instanceof DOMException && err.name === 'AbortError') return
        if (!isNew()) return
        const msg = err instanceof Error ? err.message : 'Could not load kitchen orders.'
        if (!options?.silent) {
          setError(msg)
        } else if (!(err instanceof ApiError && err.status === 401)) {
          setOffline(true)
        }
      } finally {
        if (!options?.silent) {
          setLoading(false)
        }
      }
    },
    [ask, restaurant.id],
  )

  useEffect(() => {
    setOrders(null)
    setTrackingByOrder({})
    setAlertMessage(null)
    const controller = new AbortController()
    void loadOrders({ signal: controller.signal })
    return () => controller.abort()
  }, [loadOrders])

  useVisibilityPolling(
    () => {
      void loadOrders({ silent: true })
    },
    5000,
    true,
  )

  const runOrderAction = async (orderId: number, action: () => Promise<void>) => {
    setBusyOrderId(orderId)
    setAlertMessage(null)
    try {
      await action()
      await loadOrders({ silent: true })
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not update this order.'
      setAlertMessage(msg)
      if (err instanceof ApiError && err.status === 409) {
        await loadOrders({ silent: true })
      }
    } finally {
      setBusyOrderId(null)
    }
  }

  const columns = useMemo(() => {
    const all = orders ?? []
    const placed: Order[] = []
    const accepted: Order[] = []
    const preparing: Order[] = []
    const ready: Order[] = []

    for (const order of all) {
      if (order.state === 'PLACED') {
        placed.push(order)
      } else if (order.state === 'ACCEPTED') {
        accepted.push(order)
      } else if (order.state === 'PREPARING') {
        preparing.push(order)
      } else if (order.state === 'READY') {
        const tracking = trackingByOrder[order.id]
        const takenByCourier = tracking?.steps.some(
          (s) => s.step === 'ON_THE_WAY' || s.step === 'DELIVERED',
        )
        if (!takenByCourier) {
          ready.push(order)
        }
      }
    }

    return { placed, accepted, preparing, ready }
  }, [orders, trackingByOrder])

  const totalActive =
    columns.placed.length +
    columns.accepted.length +
    columns.preparing.length +
    columns.ready.length

  if (loading) {
    return <LoadingView label="Loading kitchen orders…" />
  }

  if (error) {
    return <ErrorView message={error} onRetry={() => void loadOrders()} />
  }

  return (
    <div className="kitchen-section">
      {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}
      {alertMessage && (
        <InlineAlert message={alertMessage} onDismiss={() => setAlertMessage(null)} />
      )}

      {totalActive === 0 ? (
        <EmptyView
          title="No active kitchen orders"
          message="New paid orders will appear here automatically every 5 seconds."
        />
      ) : (
        <div className="kitchen-board">
          <section className="kitchen-column" aria-label="New orders">
            <header className="kitchen-column-header">
              <h2>New</h2>
              <span className="count-pill">{columns.placed.length}</span>
            </header>
            {columns.placed.length === 0 ? (
              <p className="column-empty muted small">No new orders.</p>
            ) : (
              <ul className="kitchen-cards" role="list">
                {columns.placed.map((order) => {
                  const selectedMins = readyMinutesByOrder[order.id] ?? 30
                  const isBusy = busyOrderId === order.id
                  return (
                    <li key={order.id} className="card kitchen-card">
                      <div className="kitchen-card-top">
                        <strong>Order #{order.id}</strong>
                        <span className="muted small">{formatTime(order.placedAt)}</span>
                      </div>

                      <ul className="kitchen-items" role="list">
                        {order.lines.map((line) => (
                          <li key={line.menuItemId}>
                            {line.quantity} × {line.name}
                          </li>
                        ))}
                      </ul>

                      <p className="muted small">{formatMoney(order.total)}</p>

                      <fieldset className="ready-in-fieldset" disabled={isBusy}>
                        <legend>Ready in</legend>
                        <div className="ready-in-options">
                          {READY_IN_OPTIONS.map((mins) => (
                            <label key={mins} className="ready-in-option">
                              <input
                                type="radio"
                                name={`readyBy-${order.id}`}
                                value={mins}
                                checked={selectedMins === mins}
                                onChange={() =>
                                  setReadyMinutesByOrder((prev) => ({ ...prev, [order.id]: mins }))
                                }
                              />
                              <span>{mins} min</span>
                            </label>
                          ))}
                        </div>
                      </fieldset>

                      <div className="kitchen-card-actions">
                        <button
                          type="button"
                          className="btn btn-primary btn-block"
                          disabled={isBusy}
                          onClick={() => {
                            const readyBy = new Date(
                              Date.now() + selectedMins * 60_000,
                            ).toISOString()
                            void runOrderAction(order.id, () => api.acceptOrder(order.id, readyBy))
                          }}
                        >
                          {isBusy ? 'Working…' : 'Accept'}
                        </button>
                        <button
                          type="button"
                          className="btn btn-quiet-danger btn-sm"
                          disabled={isBusy}
                          onClick={() => setCancelTargetId(order.id)}
                        >
                          Cancel
                        </button>
                      </div>
                    </li>
                  )
                })}
              </ul>
            )}
          </section>

          <section className="kitchen-column" aria-label="Accepted orders">
            <header className="kitchen-column-header">
              <h2>Accepted</h2>
              <span className="count-pill">{columns.accepted.length}</span>
            </header>
            {columns.accepted.length === 0 ? (
              <p className="column-empty muted small">None waiting to start.</p>
            ) : (
              <ul className="kitchen-cards" role="list">
                {columns.accepted.map((order) => {
                  const isBusy = busyOrderId === order.id
                  return (
                    <li key={order.id} className="card kitchen-card">
                      <div className="kitchen-card-top">
                        <strong>Order #{order.id}</strong>
                        {order.readyBy && (
                          <span className="badge badge-neutral">
                            By {formatTime(order.readyBy)}
                          </span>
                        )}
                      </div>

                      <ul className="kitchen-items" role="list">
                        {order.lines.map((line) => (
                          <li key={line.menuItemId}>
                            {line.quantity} × {line.name}
                          </li>
                        ))}
                      </ul>

                      <div className="kitchen-card-actions">
                        <button
                          type="button"
                          className="btn btn-primary btn-block"
                          disabled={isBusy}
                          onClick={() =>
                            void runOrderAction(order.id, () => api.startPreparingOrder(order.id))
                          }
                        >
                          {isBusy ? 'Working…' : 'Start cooking'}
                        </button>
                        <button
                          type="button"
                          className="btn btn-quiet-danger btn-sm"
                          disabled={isBusy}
                          onClick={() => setCancelTargetId(order.id)}
                        >
                          Cancel
                        </button>
                      </div>
                    </li>
                  )
                })}
              </ul>
            )}
          </section>

          <section className="kitchen-column" aria-label="Orders in the kitchen">
            <header className="kitchen-column-header">
              <h2>In the kitchen</h2>
              <span className="count-pill">{columns.preparing.length}</span>
            </header>
            {columns.preparing.length === 0 ? (
              <p className="column-empty muted small">Nothing cooking right now.</p>
            ) : (
              <ul className="kitchen-cards" role="list">
                {columns.preparing.map((order) => {
                  const isBusy = busyOrderId === order.id
                  return (
                    <li key={order.id} className="card kitchen-card">
                      <div className="kitchen-card-top">
                        <strong>Order #{order.id}</strong>
                        {order.readyBy && (
                          <span className="badge badge-neutral">
                            By {formatTime(order.readyBy)}
                          </span>
                        )}
                      </div>

                      <ul className="kitchen-items" role="list">
                        {order.lines.map((line) => (
                          <li key={line.menuItemId}>
                            {line.quantity} × {line.name}
                          </li>
                        ))}
                      </ul>

                      <div className="kitchen-card-actions">
                        <button
                          type="button"
                          className="btn btn-primary btn-block"
                          disabled={isBusy}
                          onClick={() =>
                            void runOrderAction(order.id, () => api.markOrderReady(order.id))
                          }
                        >
                          {isBusy ? 'Working…' : 'Food is ready'}
                        </button>
                      </div>
                    </li>
                  )
                })}
              </ul>
            )}
          </section>

          <section className="kitchen-column" aria-label="Ready orders">
            <header className="kitchen-column-header">
              <h2>Ready</h2>
              <span className="count-pill">{columns.ready.length}</span>
            </header>
            {columns.ready.length === 0 ? (
              <p className="column-empty muted small">No orders waiting for pickup.</p>
            ) : (
              <ul className="kitchen-cards" role="list">
                {columns.ready.map((order) => {
                  const tracking = trackingByOrder[order.id]
                  const courierStep = tracking?.steps.find((s) => s.step === 'COURIER_FOUND')
                  return (
                    <li key={order.id} className="card kitchen-card kitchen-card-ready">
                      <div className="kitchen-card-top">
                        <strong>Order #{order.id}</strong>
                        {order.readyBy && (
                          <span className="badge badge-neutral">
                            By {formatTime(order.readyBy)}
                          </span>
                        )}
                      </div>

                      <ul className="kitchen-items" role="list">
                        {order.lines.map((line) => (
                          <li key={line.menuItemId}>
                            {line.quantity} × {line.name}
                          </li>
                        ))}
                      </ul>

                      <p className="muted small">
                        {courierStep?.detail
                          ? `Waiting for ${courierStep.detail} to pick up`
                          : 'Waiting for courier pickup'}
                      </p>
                    </li>
                  )
                })}
              </ul>
            )}
          </section>
        </div>
      )}

      <ConfirmDialog
        open={cancelTargetId !== null}
        title={cancelTargetId !== null ? `Cancel order #${cancelTargetId}?` : 'Cancel order?'}
        message="The customer will be refunded and notified that the restaurant cancelled the order."
        confirmLabel="Yes, cancel order"
        cancelLabel="Keep order"
        busy={cancelTargetId !== null && busyOrderId === cancelTargetId}
        onConfirm={() => {
          if (cancelTargetId === null) return
          const id = cancelTargetId
          setCancelTargetId(null)
          void runOrderAction(id, () => api.cancelOrder(id))
        }}
        onClose={() => setCancelTargetId(null)}
      />
    </div>
  )
}

interface MenuManagerProps {
  restaurant: RestaurantWithMenu
  onSaved: () => Promise<void>
}

function MenuManager({ restaurant, onSaved }: MenuManagerProps) {
  const [drafts, setDrafts] = useState<MenuDraftItem[]>(() => toDraftItems(restaurant.menu))
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [savedMessage, setSavedMessage] = useState<string | null>(null)
  const formId = useId()

  useEffect(() => {
    setDrafts(toDraftItems(restaurant.menu))
  }, [restaurant])

  const handleSave = async (event: FormEvent) => {
    event.preventDefault()
    const result = validateAndBuildMenu(drafts)
    if (!result.ok) {
      setError(result.error)
      return
    }

    setSaving(true)
    setError(null)
    setSavedMessage(null)
    try {
      await api.updateMenu(restaurant.id, { menu: result.menu })
      await onSaved()
      setSavedMessage('Menu updated.')
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not save the menu.'
      setError(msg)
      if (err instanceof ApiError && err.status === 409) {
        await onSaved()
      }
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="card form-card">
      <h2 id={`${formId}-heading`}>Menu for {restaurant.name}</h2>
      <p className="muted">{formatAddress(restaurant.address)}</p>

      {error && <InlineAlert message={error} onDismiss={() => setError(null)} />}
      {savedMessage && (
        <InlineAlert kind="info" message={savedMessage} onDismiss={() => setSavedMessage(null)} />
      )}

      <form onSubmit={handleSave} aria-labelledby={`${formId}-heading`} className="stack-form">
        <MenuItemsEditor items={drafts} onChange={setDrafts} disabled={saving} />
        <div className="form-actions">
          <button type="submit" className="btn btn-primary" disabled={saving}>
            {saving ? 'Saving menu…' : 'Save menu'}
          </button>
        </div>
      </form>
    </div>
  )
}

interface RestaurantViewProps {
  mode: 'kitchen' | 'menu'
  onModeChange: (mode: 'kitchen' | 'menu') => void
}

export function RestaurantView({ mode, onModeChange }: RestaurantViewProps) {
  const [restaurants, setRestaurants] = useState<RestaurantWithMenu[] | null>(null)
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [openingNew, setOpeningNew] = useState(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const selectId = useId()

  // silent: what is open stays open, or its message would be lost
  const loadMine = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    if (!options?.silent) {
      setLoading(true)
      setError(null)
    }
    try {
      const list = await api.getMyRestaurants(options?.signal)
      setRestaurants(list)
      setSelectedId((prev) => {
        if (prev !== null && list.some((r) => r.id === prev)) return prev
        return list[0]?.id ?? null
      })
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (options?.silent) return
      setError(err instanceof Error ? err.message : 'Could not load your restaurants.')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    void loadMine({ signal: controller.signal })
    return () => controller.abort()
  }, [loadMine])

  // who goes to another page does not want the form any more
  useEffect(() => setOpeningNew(false), [mode])

  const selectedRestaurant = useMemo(
    () => restaurants?.find((r) => r.id === selectedId) ?? restaurants?.[0] ?? null,
    [restaurants, selectedId],
  )

  const ratings = useRatings(restaurants?.map((it) => it.id) ?? [])

  return (
    <section className="page-section">
      <div className="page-header restaurant-toolbar">
        <div>
          <h1 id="main-heading" tabIndex={-1}>
            {openingNew
              ? 'Open a restaurant'
              : mode === 'menu'
                ? 'Restaurant menu'
                : 'Kitchen'}
          </h1>
          {selectedRestaurant && !openingNew && (
            <p className="muted">
              {selectedRestaurant.name} <RatingBadge rating={ratings.get(selectedRestaurant.id)} />
            </p>
          )}
        </div>

        {!loading && !error && restaurants && restaurants.length > 0 && !openingNew && (
          <div className="toolbar-controls">
            {restaurants.length > 1 && (
              <div className="inline-select">
                <label htmlFor={selectId}>Restaurant</label>
                <select
                  id={selectId}
                  value={selectedRestaurant?.id ?? ''}
                  onChange={(e) => setSelectedId(Number(e.target.value))}
                >
                  {restaurants.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.name}
                    </option>
                  ))}
                </select>
              </div>
            )}

            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={() => setOpeningNew(true)}
            >
              Open another restaurant
            </button>
          </div>
        )}
      </div>

      {loading && <LoadingView label="Loading your restaurants…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void loadMine()} />}

      {!loading && !error && restaurants && restaurants.length === 0 && (
        <OpenRestaurantForm
          title="Open your first restaurant"
          description="Add your restaurant details and at least one dish to start taking orders."
          onCreated={async (created) => {
            await loadMine()
            if (created) setSelectedId(created.id)
            onModeChange('kitchen')
          }}
        />
      )}

      {!loading && !error && restaurants && restaurants.length > 0 && openingNew && (
        <OpenRestaurantForm
          title="Open a new restaurant"
          description="Enter the restaurant name, address, and starting menu."
          onCreated={async (created) => {
            setOpeningNew(false)
            await loadMine()
            if (created) setSelectedId(created.id)
            onModeChange('kitchen')
          }}
          onCancel={() => setOpeningNew(false)}
        />
      )}

      {!loading && !error && selectedRestaurant && !openingNew && (
        <>
          {mode === 'kitchen' ? (
            <KitchenBoard key={selectedRestaurant.id} restaurant={selectedRestaurant} />
          ) : (
            <>
              <MenuManager
                key={selectedRestaurant.id}
                restaurant={selectedRestaurant}
                onSaved={() => loadMine({ silent: true })}
              />
              <StatementCard
                key={`statement-${selectedRestaurant.id}`}
                restaurantId={selectedRestaurant.id}
                name={selectedRestaurant.name}
              />
            </>
          )}
        </>
      )}
    </section>
  )
}
