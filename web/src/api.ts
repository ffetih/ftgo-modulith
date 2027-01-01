import type {
  Address,
  CardToken,
  Consumer,
  Contact,
  Courier,
  CourierNumbers,
  DayReport,
  Delivery,
  Me,
  MenuItem,
  OpenOrder,
  Order,
  Payment,
  ProblemDetail,
  ProblemsReport,
  Rating,
  Restaurant,
  RestaurantReport,
  RestaurantWithMenu,
  Review,
  StatementMail,
  Tracking,
} from './types'

export class ApiError extends Error {
  readonly status: number
  readonly detail: string | null
  readonly problem: ProblemDetail | null

  constructor(status: number, message: string, problem: ProblemDetail | null = null) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.detail = problem?.detail ?? null
    this.problem = problem
  }
}

export function getCsrfToken(): string {
  const cookies = document.cookie ? document.cookie.split(';') : []
  for (const part of cookies) {
    const eqIndex = part.indexOf('=')
    if (eqIndex === -1) continue
    const key = part.slice(0, eqIndex).trim()
    if (key === 'FTGO_CSRF') {
      return decodeURIComponent(part.slice(eqIndex + 1).trim())
    }
  }
  return ''
}

type UnauthorizedListener = () => void
const unauthorizedListeners = new Set<UnauthorizedListener>()

export function onUnauthorized(listener: UnauthorizedListener): () => void {
  unauthorizedListeners.add(listener)
  return () => {
    unauthorizedListeners.delete(listener)
  }
}

function notifyUnauthorized() {
  for (const listener of unauthorizedListeners) {
    listener()
  }
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT'
  body?: unknown
  notifyOn401?: boolean
  signal?: AbortSignal
}

async function request<T>(url: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, notifyOn401 = true, signal } = options
  const headers: Record<string, string> = {
    Accept: 'application/json',
  }

  if (method === 'POST' || method === 'PUT') {
    headers['X-XSRF-TOKEN'] = getCsrfToken()
  }

  let serializedBody: string | undefined
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
    serializedBody = JSON.stringify(body)
  }

  const response = await fetch(url, {
    method,
    headers,
    body: serializedBody,
    signal,
  })

  if (!response.ok) {
    let problem: ProblemDetail | null = null
    try {
      const text = await response.text()
      if (text) {
        problem = JSON.parse(text) as ProblemDetail
      }
    } catch {
      // Ignore non-JSON error bodies
    }

    if (response.status === 401 && notifyOn401) {
      notifyUnauthorized()
    }

    const message =
      problem?.detail ||
      problem?.title ||
      (response.status === 401
        ? 'Your session has ended. Please log in again.'
        : response.status === 409
          ? 'This action is no longer possible. We have refreshed the page.'
          : `Request failed (${response.status}).`)

    throw new ApiError(response.status, message, problem)
  }

  if (response.status === 204) {
    return undefined as T
  }

  const text = await response.text()
  if (!text) {
    return undefined as T
  }
  return JSON.parse(text) as T
}

// Everybody
export const api = {
  getMe(signal?: AbortSignal): Promise<Me> {
    return request<Me>('/me', { notifyOn401: false, signal })
  },

  getRestaurants(signal?: AbortSignal): Promise<Restaurant[]> {
    return request<Restaurant[]>('/restaurants', { notifyOn401: false, signal })
  },

  getRestaurant(id: number, signal?: AbortSignal): Promise<RestaurantWithMenu> {
    return request<RestaurantWithMenu>(`/restaurants/${id}`, { notifyOn401: false, signal })
  },

  getRatings(restaurantIds: number[], signal?: AbortSignal): Promise<Rating[]> {
    if (restaurantIds.length === 0) return Promise.resolve([])
    const query = restaurantIds.slice(0, 100).map((id) => `restaurant=${id}`).join('&')
    return request<Rating[]>(`/reviews/ratings?${query}`, { notifyOn401: false, signal })
  },

  getReviews(restaurantId: number, signal?: AbortSignal): Promise<Review[]> {
    return request<Review[]>(`/reviews?restaurantId=${restaurantId}`, { notifyOn401: false, signal })
  },

  // Consumer
  getMyReview(orderId: number, signal?: AbortSignal): Promise<Review> {
    return request<Review>(`/reviews/${orderId}`, { signal })
  },

  createReview(body: { orderId: number; stars: number; comment: string }): Promise<Review> {
    return request<Review>('/reviews', { method: 'POST', body })
  },

  getConsumerMe(signal?: AbortSignal): Promise<Consumer> {
    return request<Consumer>('/consumers/me', { signal })
  },

  createConsumer(body: { firstName: string; lastName: string }): Promise<Consumer | void> {
    return request<Consumer | void>('/consumers', { method: 'POST', body })
  },

  getOrders(signal?: AbortSignal): Promise<Order[]> {
    return request<Order[]>('/orders', { signal })
  },

  createOrder(body: {
    restaurantId: number
    deliveryAddress: Address
    items: { menuItemId: string; quantity: number }[]
    cardToken: CardToken
  }): Promise<Order> {
    return request<Order>('/orders', { method: 'POST', body })
  },

  getOrder(id: number, signal?: AbortSignal): Promise<Order> {
    return request<Order>(`/orders/${id}`, { signal })
  },

  cancelOrder(id: number): Promise<void> {
    return request<void>(`/orders/${id}/cancel`, { method: 'POST' })
  },

  getPayment(orderId: number, signal?: AbortSignal): Promise<Payment> {
    return request<Payment>(`/payments/${orderId}`, { signal })
  },

  getTracking(orderId: number, signal?: AbortSignal): Promise<Tracking> {
    return request<Tracking>(`/tracking/${orderId}`, { signal })
  },

  getTrackingBatch(orderIds: number[], signal?: AbortSignal): Promise<Tracking[]> {
    if (orderIds.length === 0) return Promise.resolve([])
    const limited = orderIds.slice(0, 50)
    const params = new URLSearchParams()
    for (const id of limited) {
      params.append('order', String(id))
    }
    return request<Tracking[]>(`/tracking?${params.toString()}`, { signal })
  },

  // Restaurant
  getMyRestaurants(signal?: AbortSignal): Promise<RestaurantWithMenu[]> {
    return request<RestaurantWithMenu[]>('/restaurants/mine', { signal })
  },

  createRestaurant(body: {
    name: string
    address: Address
    menu: MenuItem[]
  }): Promise<RestaurantWithMenu | void> {
    return request<RestaurantWithMenu | void>('/restaurants', { method: 'POST', body })
  },

  updateMenu(id: number, body: { menu: MenuItem[] }): Promise<RestaurantWithMenu | void> {
    return request<RestaurantWithMenu | void>(`/restaurants/${id}/menu`, { method: 'PUT', body })
  },

  getContact(id: number, signal?: AbortSignal): Promise<Contact> {
    return request<Contact>(`/restaurants/${id}/contact`, { signal })
  },

  changeContact(id: number, email: string | null): Promise<Contact> {
    return request<Contact>(`/restaurants/${id}/contact`, { method: 'PUT', body: { email } })
  },

  confirmContact(id: number, code: string): Promise<Contact> {
    return request<Contact>(`/restaurants/${id}/contact/confirmation`, { method: 'POST', body: { code } })
  },

  /** For the restaurant, and for the office. */
  sendStatement(id: number, month: string, zone = browserTimeZone()): Promise<void> {
    return request<void>(
      `/reports/restaurants/${id}/statement/mail?month=${month}&zone=${encodeURIComponent(zone)}`,
      { method: 'POST' },
    )
  },

  getRestaurantOrders(restaurantId: number, signal?: AbortSignal): Promise<Order[]> {
    return request<Order[]>(`/orders?restaurantId=${restaurantId}`, { signal })
  },

  acceptOrder(id: number, readyBy: string): Promise<void> {
    return request<void>(`/orders/${id}/accept`, { method: 'POST', body: { readyBy } })
  },

  startPreparingOrder(id: number): Promise<void> {
    return request<void>(`/orders/${id}/preparing`, { method: 'POST' })
  },

  markOrderReady(id: number): Promise<void> {
    return request<void>(`/orders/${id}/ready`, { method: 'POST' })
  },

  // Courier
  getCourierMe(signal?: AbortSignal): Promise<Courier> {
    return request<Courier>('/couriers/me', { signal })
  },

  createCourier(body: { firstName: string; lastName: string }): Promise<Courier | void> {
    return request<Courier | void>('/couriers', { method: 'POST', body })
  },

  goOnDuty(id: number): Promise<void> {
    return request<void>(`/couriers/${id}/on-duty`, { method: 'POST' })
  },

  goOffDuty(id: number): Promise<void> {
    return request<void>(`/couriers/${id}/off-duty`, { method: 'POST' })
  },

  getDeliveries(signal?: AbortSignal): Promise<Delivery[]> {
    return request<Delivery[]>('/deliveries', { signal })
  },

  markDeliveryPickedUp(orderId: number): Promise<void> {
    return request<void>(`/deliveries/${orderId}/picked-up`, { method: 'POST' })
  },

  markDeliveryDelivered(orderId: number): Promise<void> {
    return request<void>(`/deliveries/${orderId}/delivered`, { method: 'POST' })
  },

  // Admin
  getReportDays(days: number, zone = browserTimeZone(), signal?: AbortSignal): Promise<DayReport[]> {
    return request<DayReport[]>(`/reports/days?days=${days}&zone=${encodeURIComponent(zone)}`, {
      signal,
    })
  },

  getReportRestaurants(
    days: number,
    zone = browserTimeZone(),
    signal?: AbortSignal,
  ): Promise<RestaurantReport[]> {
    return request<RestaurantReport[]>(
      `/reports/restaurants?days=${days}&zone=${encodeURIComponent(zone)}`,
      { signal },
    )
  },

  getReportCouriers(days: number, zone = browserTimeZone(), signal?: AbortSignal): Promise<CourierNumbers[]> {
    return request<CourierNumbers[]>(`/reports/couriers?days=${days}&zone=${encodeURIComponent(zone)}`, { signal })
  },

  getOpenOrders(signal?: AbortSignal): Promise<OpenOrder[]> {
    return request<OpenOrder[]>('/reports/open-orders', { signal })
  },

  getProblems(signal?: AbortSignal): Promise<ProblemsReport> {
    return request<ProblemsReport>('/reports/problems', { signal })
  },

  getStatementMails(signal?: AbortSignal): Promise<StatementMail[]> {
    return request<StatementMail[]>('/notifications/statement-mails', { signal })
  },

  markRefundDone(orderId: number): Promise<void> {
    return request<void>(`/reports/refused-refunds/${orderId}/done`, { method: 'POST' })
  },
}

export function browserTimeZone(): string {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
  } catch {
    return 'UTC'
  }
}
