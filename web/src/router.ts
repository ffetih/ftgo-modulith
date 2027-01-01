import { useCallback, useEffect, useState } from 'react'

export type Route =
  | { name: 'home' }
  | { name: 'restaurant'; id: number }
  | { name: 'orders' }
  | { name: 'order'; id: number }
  | { name: 'kitchen' }
  | { name: 'menu' }
  | { name: 'deliveries' }
  | { name: 'office' }

export function parseHash(hash: string): Route {
  const cleaned = hash.replace(/^#/, '') || '/'
  const path = cleaned.startsWith('/') ? cleaned : `/${cleaned}`

  const orderMatch = /^\/orders\/(\d+)$/.exec(path)
  if (orderMatch) {
    return { name: 'order', id: Number(orderMatch[1]) }
  }

  if (path === '/orders') {
    return { name: 'orders' }
  }

  const restaurantMatch = /^\/restaurants\/(\d+)$/.exec(path)
  if (restaurantMatch) {
    return { name: 'restaurant', id: Number(restaurantMatch[1]) }
  }

  if (path === '/kitchen') {
    return { name: 'kitchen' }
  }

  if (path === '/menu') {
    return { name: 'menu' }
  }

  if (path === '/deliveries') {
    return { name: 'deliveries' }
  }

  if (path === '/office') {
    return { name: 'office' }
  }

  return { name: 'home' }
}

export function toHash(route: Route): string {
  switch (route.name) {
    case 'home':
      return '#/'
    case 'restaurant':
      return `#/restaurants/${route.id}`
    case 'orders':
      return '#/orders'
    case 'order':
      return `#/orders/${route.id}`
    case 'kitchen':
      return '#/kitchen'
    case 'menu':
      return '#/menu'
    case 'deliveries':
      return '#/deliveries'
    case 'office':
      return '#/office'
  }
}

export function navigate(route: Route) {
  window.location.hash = toHash(route)
}

export function useHashRoute(): [Route, (route: Route) => void] {
  const [route, setRoute] = useState<Route>(() => parseHash(window.location.hash))

  useEffect(() => {
    const handleHashChange = () => {
      setRoute(parseHash(window.location.hash))
    }
    window.addEventListener('hashchange', handleHashChange)
    return () => window.removeEventListener('hashchange', handleHashChange)
  }, [])

  const go = useCallback((next: Route) => {
    navigate(next)
  }, [])

  return [route, go]
}
