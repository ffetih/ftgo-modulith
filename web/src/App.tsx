import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, onUnauthorized } from './api'
import { ProfileSetupForm } from './components/ProfileSetupForm'
import {
  ErrorView,
  InlineAlert,
  LoadingView,
  LogoutForm,
  SessionExpiredBanner,
} from './components/StateViews'
import { LoginLink } from './login'
import { useHashRoute, type Route } from './router'
import type { Consumer, Me, Role } from './types'
import { CourierView } from './views/CourierView'
import { OfficeView } from './views/OfficeView'
import { OrderDetailView } from './views/OrderDetailView'
import { OrdersListView } from './views/OrdersListView'
import { RestaurantView } from './views/RestaurantView'
import { RestaurantDetailView, RestaurantsListView } from './views/RestaurantsView'

function hasRole(me: Me | null, role: Role): boolean {
  return me?.roles.includes(role) ?? false
}

function getPageTitle(route: Route, me: Me | null): string {
  if (!me) {
    if (route.name === 'restaurant') return 'Menu | FTGO'
    return 'Restaurants | FTGO'
  }
  const isConsumer = hasRole(me, 'consumer')
  const isRestaurant = hasRole(me, 'restaurant')
  const isCourier = hasRole(me, 'courier')
  const isAdmin = hasRole(me, 'admin')

  if (route.name === 'office' && isAdmin) return 'Office | FTGO'
  if (route.name === 'menu' && isRestaurant) return 'Restaurant menu | FTGO'
  if (route.name === 'kitchen' && isRestaurant) return 'Kitchen | FTGO'
  if (route.name === 'deliveries' && isCourier) return 'Deliveries | FTGO'

  if (isConsumer) {
    if (route.name === 'order') return `Order #${route.id} | FTGO`
    if (route.name === 'orders') return 'Your orders | FTGO'
    if (route.name === 'restaurant') return 'Menu | FTGO'
    return 'Restaurants | FTGO'
  }
  if (isRestaurant) return 'Kitchen | FTGO'
  if (isCourier) return 'Deliveries | FTGO'
  if (isAdmin) return 'Office | FTGO'
  return 'Restaurants | FTGO'
}

export function App() {
  const [route, navigate] = useHashRoute()
  const [me, setMe] = useState<Me | null>(null)
  const [meLoading, setMeLoading] = useState(true)
  const [meError, setMeError] = useState<string | null>(null)
  const [sessionExpired, setSessionExpired] = useState(false)
  const [loginFailed, setLoginFailed] = useState(() => {
    const params = new URLSearchParams(window.location.search)
    return params.get('login') === 'failed'
  })

  const [consumer, setConsumer] = useState<Consumer | null>(null)
  const [consumerStatus, setConsumerStatus] = useState<
    'idle' | 'loading' | 'ready' | 'needs_profile' | 'error'
  >('idle')
  const [consumerError, setConsumerError] = useState<string | null>(null)

  const loadMe = useCallback(async (signal?: AbortSignal) => {
    setMeLoading(true)
    setMeError(null)
    try {
      const user = await api.getMe(signal)
      setMe(user)
      setSessionExpired(false)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (err instanceof ApiError && err.status === 401) {
        setMe(null)
      } else {
        setMeError(err instanceof Error ? err.message : 'Could not check your login.')
      }
    } finally {
      setMeLoading(false)
    }
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    void loadMe(controller.signal)
    return () => controller.abort()
  }, [loadMe])

  useEffect(() => {
    return onUnauthorized(() => {
      setSessionExpired(true)
    })
  }, [])

  const isConsumer = hasRole(me, 'consumer')
  const isRestaurant = hasRole(me, 'restaurant')
  const isCourier = hasRole(me, 'courier')
  const isAdmin = hasRole(me, 'admin')

  const loadConsumerProfile = useCallback(async (signal?: AbortSignal) => {
    setConsumerStatus('loading')
    setConsumerError(null)
    try {
      const profile = await api.getConsumerMe(signal)
      setConsumer(profile)
      setConsumerStatus('ready')
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (err instanceof ApiError && err.status === 404) {
        setConsumer(null)
        setConsumerStatus('needs_profile')
      } else {
        setConsumerError(err instanceof Error ? err.message : 'Could not load your profile.')
        setConsumerStatus('error')
      }
    }
  }, [])

  useEffect(() => {
    if (!isConsumer) {
      setConsumer(null)
      setConsumerStatus('idle')
      setConsumerError(null)
      return
    }
    const controller = new AbortController()
    void loadConsumerProfile(controller.signal)
    return () => controller.abort()
  }, [isConsumer, loadConsumerProfile])

  useEffect(() => {
    document.title = getPageTitle(route, me)
  }, [route, me])

  const defaultRoute: Route = isConsumer
    ? { name: 'home' }
    : isRestaurant
      ? { name: 'kitchen' }
      : isCourier
        ? { name: 'deliveries' }
        : isAdmin
          ? { name: 'office' }
          : { name: 'home' }

  const activeNav = (() => {
    if (route.name === 'office' && isAdmin) return 'office'
    if (route.name === 'kitchen' && isRestaurant) return 'kitchen'
    if (route.name === 'menu' && isRestaurant) return 'menu'
    if (route.name === 'deliveries' && isCourier) return 'deliveries'
    if ((route.name === 'orders' || route.name === 'order') && isConsumer) return 'orders'
    if (route.name === 'restaurant' && isConsumer) return 'restaurants'
    if (isConsumer) return 'restaurants'
    if (isRestaurant) return 'kitchen'
    if (isCourier) return 'deliveries'
    if (isAdmin) return 'office'
    return 'restaurants'
  })()

  const renderMain = () => {
    if (meLoading) {
      return <LoadingView label="Starting FTGO…" />
    }

    if (meError) {
      return <ErrorView message={meError} onRetry={() => void loadMe()} />
    }

    // Logged out visitor: show restaurants & menus + Log in
    if (!me) {
      if (route.name === 'restaurant') {
        return (
          <RestaurantDetailView
            key={route.id}
            restaurantId={route.id}
            canOrder={false}
            consumer={null}
            onBack={() => navigate({ name: 'home' })}
            onNavigate={navigate}
          />
        )
      }
      return (
        <RestaurantsListView
          loggedIn={false}
          onSelect={(id) => navigate({ name: 'restaurant', id })}
        />
      )
    }

    // Explicit role routes first so multi-role users can open every page
    if (route.name === 'office' && isAdmin) {
      return <OfficeView />
    }

    if ((route.name === 'kitchen' || route.name === 'menu') && isRestaurant) {
      return (
        <RestaurantView
          mode={route.name}
          onModeChange={(nextMode) => navigate({ name: nextMode })}
        />
      )
    }

    if (route.name === 'deliveries' && isCourier) {
      return <CourierView />
    }

    // Consumer views (explicit consumer routes or consumer default home)
    if (isConsumer) {
      if (consumerStatus === 'idle' || consumerStatus === 'loading') {
        return <LoadingView label="Loading your profile…" />
      }
      if (consumerStatus === 'error' && consumerError) {
        return <ErrorView message={consumerError} onRetry={() => void loadConsumerProfile()} />
      }
      if (consumerStatus === 'needs_profile') {
        return (
          <section className="page-section">
            <div className="page-header">
              <h1 id="main-heading" tabIndex={-1}>
                Welcome to FTGO
              </h1>
            </div>
            <ProfileSetupForm
              title="What is your name?"
              description="We ask only once."
              submitLabel="Continue"
              onSubmit={async (firstName, lastName) => {
                await api.createConsumer({ firstName, lastName })
                await loadConsumerProfile()
              }}
            />
          </section>
        )
      }

      if (route.name === 'order') {
        return (
          <OrderDetailView
            key={route.id}
            orderId={route.id}
            onBackToOrders={() => navigate({ name: 'orders' })}
            onOpenRestaurant={(id) => navigate({ name: 'restaurant', id })}
          />
        )
      }

      if (route.name === 'orders') {
        return (
          <OrdersListView
            onOpenOrder={(id) => navigate({ name: 'order', id })}
            onBrowseRestaurants={() => navigate({ name: 'home' })}
          />
        )
      }

      if (route.name === 'restaurant') {
        return (
          <RestaurantDetailView
            key={route.id}
            restaurantId={route.id}
            canOrder={true}
            consumer={consumer}
            onBack={() => navigate({ name: 'home' })}
            onNavigate={navigate}
          />
        )
      }

      return (
        <RestaurantsListView
          loggedIn={true}
          onSelect={(id) => navigate({ name: 'restaurant', id })}
        />
      )
    }

    // Default start pages for non-consumer roles
    if (isRestaurant) {
      return (
        <RestaurantView
          mode="kitchen"
          onModeChange={(nextMode) => navigate({ name: nextMode })}
        />
      )
    }

    if (isCourier) {
      return <CourierView />
    }

    if (isAdmin) {
      return <OfficeView />
    }

    // Logged-in user with no recognized role
    if (route.name === 'restaurant') {
      return (
        <RestaurantDetailView
          key={route.id}
          restaurantId={route.id}
          canOrder={false}
          consumer={null}
          onBack={() => navigate({ name: 'home' })}
          onNavigate={navigate}
        />
      )
    }

    return (
      <>
        <InlineAlert
          kind="info"
          message="Your account does not have a consumer, restaurant, or courier role yet."
        />
        <RestaurantsListView
          loggedIn={true}
          onSelect={(id) => navigate({ name: 'restaurant', id })}
        />
      </>
    )
  }

  return (
    <div className="app-shell">
      <a
        href="#main-content"
        className="skip-link visually-hidden"
        onClick={(event) => {
          // the address says which page it is, so this link must not change it
          event.preventDefault()
          document.getElementById('main-content')?.focus()
        }}
      >
        Skip to main content
      </a>

      {sessionExpired && <SessionExpiredBanner />}

      <header className="site-header">
        <div className="site-header-inner">
          <a
            href="#/"
            className="brand"
            onClick={(e) => {
              e.preventDefault()
              navigate(defaultRoute)
            }}
          >
            <img src="/favicon.svg" alt="" width="28" height="28" className="brand-mark" />
            <span className="brand-name">FTGO</span>
          </a>

          {me && (isConsumer || isRestaurant || isCourier || isAdmin) && (
            <nav aria-label="Primary" className="primary-nav">
              {isConsumer && (
                <>
                  <a
                    href="#/"
                    className={`nav-link ${activeNav === 'restaurants' ? 'is-active' : ''}`}
                    aria-current={activeNav === 'restaurants' ? 'page' : undefined}
                    onClick={(e) => {
                      e.preventDefault()
                      navigate({ name: 'home' })
                    }}
                  >
                    Restaurants
                  </a>
                  <a
                    href="#/orders"
                    className={`nav-link ${activeNav === 'orders' ? 'is-active' : ''}`}
                    aria-current={activeNav === 'orders' ? 'page' : undefined}
                    onClick={(e) => {
                      e.preventDefault()
                      navigate({ name: 'orders' })
                    }}
                  >
                    Orders
                  </a>
                </>
              )}

              {isRestaurant && (
                <>
                  <a
                    href="#/kitchen"
                    className={`nav-link ${activeNav === 'kitchen' ? 'is-active' : ''}`}
                    aria-current={activeNav === 'kitchen' ? 'page' : undefined}
                    onClick={(e) => {
                      e.preventDefault()
                      navigate({ name: 'kitchen' })
                    }}
                  >
                    Kitchen
                  </a>
                  <a
                    href="#/menu"
                    className={`nav-link ${activeNav === 'menu' ? 'is-active' : ''}`}
                    aria-current={activeNav === 'menu' ? 'page' : undefined}
                    onClick={(e) => {
                      e.preventDefault()
                      navigate({ name: 'menu' })
                    }}
                  >
                    Menu
                  </a>
                </>
              )}

              {isCourier && (
                <a
                  href="#/deliveries"
                  className={`nav-link ${activeNav === 'deliveries' ? 'is-active' : ''}`}
                  aria-current={activeNav === 'deliveries' ? 'page' : undefined}
                  onClick={(e) => {
                    e.preventDefault()
                    navigate({ name: 'deliveries' })
                  }}
                >
                  Deliveries
                </a>
              )}

              {isAdmin && (
                <a
                  href="#/office"
                  className={`nav-link ${activeNav === 'office' ? 'is-active' : ''}`}
                  aria-current={activeNav === 'office' ? 'page' : undefined}
                  onClick={(e) => {
                    e.preventDefault()
                    navigate({ name: 'office' })
                  }}
                >
                  Office
                </a>
              )}
            </nav>
          )}

          <div className="header-account">
            {me ? (
              <>
                <span className="account-name">{me.name}</span>
                <LogoutForm />
              </>
            ) : (
              !meLoading && (
                <LoginLink className="btn btn-primary btn-sm" />
              )
            )}
          </div>
        </div>
      </header>

      <main id="main-content" tabIndex={-1} className="site-main">
        {loginFailed && (
          <InlineAlert
            kind="error"
            message="Login did not complete. Please try logging in again."
            onDismiss={() => setLoginFailed(false)}
          />
        )}
        {renderMain()}
      </main>
    </div>
  )
}
