import { useCallback, useEffect, useId, useMemo, useState, type FormEvent } from 'react'
import { api, ApiError } from '../api'
import { LoginLink } from '../login'
import { AddressFields, cleanAddress, EMPTY_ADDRESS } from '../components/AddressFields'
import { RatingBadge, ReviewList, useRatings } from '../components/Reviews'
import { EmptyView, ErrorView, InlineAlert, LoadingView } from '../components/StateViews'
import { formatAddress, formatMoney } from '../format'
import { useVisibilityPolling } from '../hooks/usePolling'
import type { Address, CardToken, Consumer, Restaurant, RestaurantWithMenu } from '../types'
import type { Route } from '../router'

const CARD_OPTIONS: { token: CardToken; label: string; hint: string }[] = [
  {
    token: 'pm_card_visa',
    label: 'Visa that works',
    hint: 'Paid right away',
  },
  {
    token: 'pm_card_visa_chargeDeclined',
    label: 'Card that the bank declines',
    hint: 'Tests a declined payment',
  },
  {
    token: 'pm_card_threeDSecure2Required',
    label: 'Card that asks for a confirmation (3-D Secure)',
    hint: 'Sends you to your bank to confirm',
  },
]

interface RestaurantsListProps {
  onSelect: (id: number) => void
  loggedIn: boolean
}

export function RestaurantsListView({ onSelect, loggedIn }: RestaurantsListProps) {
  const [restaurants, setRestaurants] = useState<Restaurant[] | null>(null)
  const ratings = useRatings(restaurants?.map((it) => it.id) ?? [], restaurants)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async (signal?: AbortSignal) => {
    setLoading(true)
    setError(null)
    try {
      const list = await api.getRestaurants(signal)
      setRestaurants(list)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      setError(err instanceof Error ? err.message : 'Could not load restaurants.')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    void load(controller.signal)
    return () => controller.abort()
  }, [load])

  // a new restaurant appears by itself. When it does not work, the old list is good enough.
  useVisibilityPolling(() => void api.getRestaurants().then(setRestaurants).catch(() => {}), 10_000, restaurants !== null)

  return (
    <section className="page-section">
      <div className="page-header">
        <div>
          <h1 id="main-heading" tabIndex={-1}>
            Restaurants
          </h1>
          <p className="muted">
            {loggedIn
              ? 'Choose a kitchen and pick what looks good.'
              : 'Browse local menus. Log in when you are ready to order.'}
          </p>
        </div>
      </div>

      {loading && <LoadingView label="Loading restaurants…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void load()} />}

      {!loading && !error && restaurants && restaurants.length === 0 && (
        <EmptyView
          title="No restaurants yet"
          message="There are no open restaurants right now. Check back in a little while."
        />
      )}

      {!loading && !error && restaurants && restaurants.length > 0 && (
        <ul className="restaurant-grid" role="list">
          {restaurants.map((restaurant) => (
            <li key={restaurant.id} className="card restaurant-card">
              <div className="restaurant-card-body">
                <h2 className="restaurant-card-name">{restaurant.name}</h2>
                <p className="muted">{formatAddress(restaurant.address)}</p>
                <RatingBadge rating={ratings.get(restaurant.id)} />
              </div>
              <div className="restaurant-card-footer">
                <a
                  href={`#/restaurants/${restaurant.id}`}
                  className="btn btn-primary"
                  onClick={(e) => {
                    e.preventDefault()
                    onSelect(restaurant.id)
                  }}
                >
                  See menu
                </a>
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

interface RestaurantDetailProps {
  restaurantId: number
  canOrder: boolean
  consumer: Consumer | null
  onBack: () => void
  onNavigate: (route: Route) => void
}

export function RestaurantDetailView({
  restaurantId,
  canOrder,
  consumer,
  onBack,
  onNavigate,
}: RestaurantDetailProps) {
  const [restaurant, setRestaurant] = useState<RestaurantWithMenu | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [quantities, setQuantities] = useState<Record<string, number>>({})
  const [address, setAddress] = useState<Address>(EMPTY_ADDRESS)
  const [cardToken, setCardToken] = useState<CardToken>('pm_card_visa')
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  const formId = useId()
  const ratings = useRatings([restaurantId])

  const load = useCallback(
    async (signal?: AbortSignal) => {
      setLoading(true)
      setError(null)
      try {
        const data = await api.getRestaurant(restaurantId, signal)
        setRestaurant(data)
      } catch (err) {
        if (err instanceof DOMException && err.name === 'AbortError') return
        setError(
          err instanceof ApiError && err.status === 404
            ? 'This restaurant could not be found.'
            : err instanceof Error
              ? err.message
              : 'Could not load the menu.',
        )
      } finally {
        setLoading(false)
      }
    },
    [restaurantId],
  )

  useEffect(() => {
    setQuantities({})
    setSubmitError(null)
    const controller = new AbortController()
    void load(controller.signal)
    return () => controller.abort()
  }, [load])

  const selectedItems = useMemo(() => {
    if (!restaurant) return []
    return restaurant.menu
      .map((item) => ({
        item,
        quantity: quantities[item.id] ?? 0,
      }))
      .filter((entry) => entry.quantity > 0)
  }, [restaurant, quantities])

  const total = useMemo(
    () => selectedItems.reduce((sum, entry) => sum + entry.item.price * entry.quantity, 0),
    [selectedItems],
  )

  const overLimit = consumer !== null && total > consumer.orderLimit

  const changeQty = (menuItemId: string, delta: number) => {
    setQuantities((prev) => {
      const next = Math.max(0, Math.min(99, (prev[menuItemId] ?? 0) + delta))
      if (next === 0) {
        const copy = { ...prev }
        delete copy[menuItemId]
        return copy
      }
      return { ...prev, [menuItemId]: next }
    })
  }

  const handlePlaceOrder = async (event: FormEvent) => {
    event.preventDefault()
    if (!restaurant) return

    if (selectedItems.length === 0) {
      setSubmitError('Add at least one item from the menu first.')
      return
    }

    const cleaned = cleanAddress(address)
    if (!cleaned.street1 || !cleaned.city || !cleaned.zip) {
      setSubmitError('Please fill in your street address, city, and ZIP code.')
      return
    }

    setSubmitting(true)
    setSubmitError(null)
    try {
      const order = await api.createOrder({
        restaurantId: restaurant.id,
        deliveryAddress: cleaned,
        items: selectedItems.map(({ item, quantity }) => ({
          menuItemId: item.id,
          quantity,
        })),
        cardToken,
      })
      onNavigate({ name: 'order', id: order.id })
    } catch (err) {
      setSubmitError(err instanceof Error ? err.message : 'Could not place your order.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="page-section">
      <p className="breadcrumb">
        <a
          href="#/"
          onClick={(e) => {
            e.preventDefault()
            onBack()
          }}
        >
          ← All restaurants
        </a>
      </p>

      {loading && <LoadingView label="Loading menu…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void load()} />}

      {!loading && !error && restaurant && (
        <div className={canOrder ? 'order-layout' : undefined}>
          <div className="menu-column">
            <div className="page-header">
              <div>
                <h1 id="main-heading" tabIndex={-1}>
                  {restaurant.name}
                </h1>
                <p className="muted">{formatAddress(restaurant.address)}</p>
                <RatingBadge rating={ratings.get(restaurantId)} />
              </div>
            </div>

            {!canOrder && (
              <div className="card notice-card">
                <p>Log in as a consumer to add dishes to your order and follow delivery live.</p>
                <LoginLink className="btn btn-primary btn-sm" />
              </div>
            )}

            <h2>Menu</h2>
            {restaurant.menu.length === 0 ? (
              <EmptyView
                title="Menu is empty"
                message="This restaurant has not added any dishes yet."
              />
            ) : (
              <ul className="menu-list" role="list">
                {restaurant.menu.map((item) => {
                  const qty = quantities[item.id] ?? 0
                  return (
                    <li key={item.id} className="card menu-item-row">
                      <div className="menu-item-info">
                        <span className="menu-item-name">{item.name}</span>
                        <span className="menu-item-price">{formatMoney(item.price)}</span>
                      </div>

                      {canOrder && (
                        <div className="qty-controls">
                          {qty > 0 && (
                            <>
                              <button
                                type="button"
                                className="btn btn-secondary btn-icon"
                                onClick={(event) => {
                                  // this button goes with the last one, so the focus moves to "Add"
                                  if (qty === 1) {
                                    event.currentTarget.parentElement
                                      ?.querySelector<HTMLButtonElement>('button:last-of-type')
                                      ?.focus()
                                  }
                                  changeQty(item.id, -1)
                                }}
                                aria-label={`Remove one ${item.name}`}
                              >
                                −
                              </button>
                              <span className="qty-value" aria-live="polite">
                                {qty}
                              </span>
                            </>
                          )}
                          {/* always the same button, or the focus would be lost after the first one */}
                          <button
                            type="button"
                            className={qty === 0 ? 'btn btn-secondary btn-sm' : 'btn btn-secondary btn-icon'}
                            onClick={() => changeQty(item.id, 1)}
                            aria-label={qty === 0 ? `Add ${item.name}` : `Add one more ${item.name}`}
                          >
                            {qty === 0 ? 'Add' : '+'}
                          </button>
                        </div>
                      )}
                    </li>
                  )
                })}
              </ul>
            )}
            <ReviewList restaurantId={restaurantId} />
          </div>

          {canOrder && (
            <aside className="checkout-column" aria-labelledby={`${formId}-heading`}>
              <div className="card checkout-card">
                <h2 id={`${formId}-heading`}>Your order</h2>

                {selectedItems.length === 0 ? (
                  <p className="muted">Pick dishes from the menu to start your order.</p>
                ) : (
                  <>
                    <ul className="basket-list" role="list">
                      {selectedItems.map(({ item, quantity }) => (
                        <li key={item.id} className="basket-row">
                          <span>
                            {quantity} × {item.name}
                          </span>
                          <span>{formatMoney(item.price * quantity)}</span>
                        </li>
                      ))}
                    </ul>
                    <div className="basket-total">
                      <span>Total</span>
                      <strong>{formatMoney(total)}</strong>
                    </div>
                  </>
                )}

                {consumer && (
                  <p className={overLimit ? 'limit-note limit-warning' : 'limit-note muted'}>
                    Your order limit is {formatMoney(consumer.orderLimit)}.
                    {overLimit ? ' This basket is above your limit.' : ''}
                  </p>
                )}

                {submitError && (
                  <InlineAlert message={submitError} onDismiss={() => setSubmitError(null)} />
                )}

                <form
                  onSubmit={handlePlaceOrder}
                  aria-labelledby={`${formId}-heading`}
                  className="stack-form"
                >
                  <AddressFields
                    legend="Delivery address"
                    value={address}
                    onChange={setAddress}
                    disabled={submitting}
                  />

                  <fieldset className="card-fieldset" disabled={submitting}>
                    <legend>Test card</legend>
                    {CARD_OPTIONS.map((option) => (
                      <div key={option.token} className="radio-row">
                        <input
                          id={`${formId}-${option.token}`}
                          type="radio"
                          name="cardToken"
                          value={option.token}
                          checked={cardToken === option.token}
                          onChange={() => setCardToken(option.token)}
                        />
                        <label htmlFor={`${formId}-${option.token}`}>
                          <span className="radio-label-main">{option.label}</span>
                          <span className="radio-label-hint">{option.hint}</span>
                        </label>
                      </div>
                    ))}
                  </fieldset>

                  <button type="submit" className="btn btn-primary btn-block" disabled={submitting}>
                    {submitting
                      ? 'Placing order…'
                      : total > 0
                        ? `Order and pay ${formatMoney(total)}`
                        : 'Order and pay'}
                  </button>
                </form>
              </div>
            </aside>
          )}
        </div>
      )}
    </section>
  )
}
