import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from './App'
import { lastMonths } from './components/Statement'
import { LoginLink, returnToPlace } from './login'
import type { Tracking } from './types'

type MockResponse = {
  status?: number
  body?: unknown
}

type FetchCall = {
  url: string
  method: string
  headers: Record<string, string>
  body: unknown
}

class FakeEventSource {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSED = 2

  static instances: FakeEventSource[] = []

  readonly url: string
  readyState: number = FakeEventSource.CONNECTING
  closed = false
  onopen: ((ev: Event) => void) | null = null
  onerror: ((ev: Event) => void) | null = null
  private listeners = new Map<string, Set<EventListener>>()

  constructor(url: string) {
    this.url = url
    FakeEventSource.instances.push(this)
  }

  addEventListener(type: string, listener: EventListener) {
    let set = this.listeners.get(type)
    if (!set) {
      set = new Set()
      this.listeners.set(type, set)
    }
    set.add(listener)
  }

  removeEventListener(type: string, listener: EventListener) {
    this.listeners.get(type)?.delete(listener)
  }

  close() {
    this.closed = true
    this.readyState = FakeEventSource.CLOSED
  }

  emitOpen() {
    this.readyState = FakeEventSource.OPEN
    this.onopen?.(new Event('open'))
  }

  emitTracking(data: Tracking) {
    this.readyState = FakeEventSource.OPEN
    const event = new MessageEvent('tracking', { data: JSON.stringify(data) })
    for (const listener of this.listeners.get('tracking') ?? []) {
      listener(event)
    }
  }

  emitClosedError() {
    this.readyState = FakeEventSource.CLOSED
    this.onerror?.(new Event('error'))
  }
}

function jsonResponse({ status = 200, body }: MockResponse): Response {
  const payload = status === 204 || body === undefined ? null : JSON.stringify(body)
  return new Response(payload, {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function installFakeFetch(
  handler: (call: FetchCall) => MockResponse | Promise<MockResponse>,
) {
  const calls: FetchCall[] = []
  const mock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = typeof input === 'string' ? input : input.toString()
    const method = (init?.method ?? 'GET').toUpperCase()
    const headers: Record<string, string> = {}
    if (init?.headers && !(init.headers instanceof Headers) && !Array.isArray(init.headers)) {
      for (const [k, v] of Object.entries(init.headers)) {
        if (typeof v === 'string') headers[k] = v
      }
    }
    const body = typeof init?.body === 'string' && init.body ? JSON.parse(init.body) : undefined
    const call: FetchCall = { url, method, headers, body }
    calls.push(call)
    const res = await handler(call)
    return jsonResponse(res)
  })
  vi.stubGlobal('fetch', mock)
  return { calls, mock }
}

describe('FTGO web application', () => {
  beforeEach(() => {
    FakeEventSource.instances = []
    vi.stubGlobal('EventSource', FakeEventSource)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows restaurants, menus, and a Log in link when nobody is logged in (401 on /me)', async () => {
    const user = userEvent.setup()
    installFakeFetch(({ url }) => {
      if (url === '/me') return { status: 401 }
      if (url === '/restaurants') {
        return {
          body: [
            {
              id: 1,
              name: 'Sunny Kitchen',
              address: { street1: '10 Oak St', city: 'Boston', state: 'MA', zip: '02110' },
            },
          ],
        }
      }
      if (url === '/restaurants/1') {
        return {
          body: {
            id: 1,
            name: 'Sunny Kitchen',
            address: { street1: '10 Oak St', city: 'Boston', state: 'MA', zip: '02110' },
            menu: [{ id: 'soup', name: 'Tomato Soup', price: 8.5 }],
          },
        }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Sunny Kitchen')).toBeInTheDocument()
    const loginLink = screen.getByRole('link', { name: 'Log in' })
    expect(loginLink).toHaveAttribute('href', '/oauth2/authorization/ftgo')

    await user.click(screen.getByRole('link', { name: 'See menu' }))
    expect(await screen.findByText('Tomato Soup')).toBeInTheDocument()
    expect(screen.getByText('$8.50')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Order and pay/i })).not.toBeInTheDocument()
  })

  it('shows each role only its own page (consumer, restaurant, courier) and renders a real logout form with CSRF', async () => {
    document.cookie = 'FTGO_CSRF=token-role-check'

    // 1. Consumer
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 50 } }
      }
      if (url === '/restaurants') return { body: [] }
      return { status: 404 }
    })

    const { unmount } = render(<App />)
    expect(await screen.findByRole('heading', { name: 'Restaurants' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Orders' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Kitchen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Deliveries' })).not.toBeInTheDocument()

    const logoutButton = screen.getByRole('button', { name: 'Log out' })
    const logoutForm = logoutButton.closest('form')
    expect(logoutForm).toHaveAttribute('method', 'post')
    expect(logoutForm).toHaveAttribute('action', '/logout')
    const csrfInput = logoutForm?.querySelector('input[name="_csrf"]') as HTMLInputElement | null
    expect(csrfInput?.value).toBe('token-role-check')
    unmount()

    // 2. Restaurant
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      if (url === '/restaurants/mine') {
        return {
          body: [
            {
              id: 5,
              name: 'Rita Pasta',
              address: { street1: '2 Main St', city: 'Boston', zip: '02110' },
              menu: [{ id: 'p1', name: 'Penne', price: 14 }],
            },
          ],
        }
      }
      if (url === '/orders?restaurantId=5') return { body: [] }
      return { status: 404 }
    })

    const restaurantRender = render(<App />)
    expect(await screen.findByRole('heading', { name: 'Kitchen' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Menu' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Orders' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Deliveries' })).not.toBeInTheDocument()
    restaurantRender.unmount()

    // 3. Courier
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'carl', roles: ['courier'] } }
      if (url === '/couriers/me') {
        return { body: { id: 9, firstName: 'Carl', lastName: 'Li', state: 'OFF_DUTY' } }
      }
      if (url === '/deliveries') return { body: [] }
      return { status: 404 }
    })

    render(<App />)
    expect(await screen.findByRole('heading', { name: 'Deliveries' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Start work' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Kitchen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Orders' })).not.toBeInTheDocument()
  })

  it('sends POST /orders with the right body and fresh X-XSRF-TOKEN header', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=initial-csrf'
    window.location.hash = '#/restaurants/3'

    const { calls } = installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [
              { id: 'bread', name: 'Sourdough Loaf', price: 6.5 },
              { id: 'stew', name: 'Lentil Stew', price: 12 },
            ],
          },
        }
      }
      if (url === '/orders' && method === 'POST') {
        return {
          status: 201,
          body: {
            id: 42,
            consumerId: 1,
            restaurantId: 3,
            state: 'AWAITING_PAYMENT',
            deliveryAddress: {
              street1: '25 Maple Ave',
              street2: 'Apt 4',
              city: 'Cambridge',
              state: 'MA',
              zip: '02139',
            },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 2 }],
            total: 24,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: null,
          },
        }
      }
      if (url === '/orders/42') {
        return {
          body: {
            id: 42,
            consumerId: 1,
            restaurantId: 3,
            state: 'AWAITING_PAYMENT',
            deliveryAddress: {
              street1: '25 Maple Ave',
              street2: 'Apt 4',
              city: 'Cambridge',
              state: 'MA',
              zip: '02139',
            },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 2 }],
            total: 24,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: null,
          },
        }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Lentil Stew')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Add Lentil Stew' }))
    await user.click(screen.getByRole('button', { name: 'Add one more Lentil Stew' }))

    await user.type(screen.getByLabelText(/Street address/i), '25 Maple Ave')
    await user.type(screen.getByLabelText(/Apartment, suite/i), 'Apt 4')
    await user.type(screen.getByLabelText(/City/i), 'Cambridge')
    await user.type(screen.getByLabelText(/State/i), 'MA')
    await user.type(screen.getByLabelText(/ZIP code/i), '02139')

    // Rotate CSRF cookie before submitting to prove it is read fresh on every request
    document.cookie = 'FTGO_CSRF=rotated-csrf-999'

    await user.click(screen.getByRole('button', { name: /Order and pay \$24\.00/i }))

    await waitFor(() => {
      expect(window.location.hash).toBe('#/orders/42')
    })

    const postCall = calls.find((c) => c.url === '/orders' && c.method === 'POST')
    expect(postCall).toBeDefined()
    expect(postCall?.headers['X-XSRF-TOKEN']).toBe('rotated-csrf-999')
    expect(postCall?.body).toEqual({
      restaurantId: 3,
      deliveryAddress: {
        street1: '25 Maple Ave',
        street2: 'Apt 4',
        city: 'Cambridge',
        state: 'MA',
        zip: '02139',
      },
      items: [{ menuItemId: 'stew', quantity: 2 }],
      cardToken: 'pm_card_visa',
    })
  })

  it('shows why an order is refused, sends to the bank for 3-D Secure, and shows a declined card', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=csrf-123'
    window.location.hash = '#/restaurants/3'

    installFakeFetch(({ url, method, body }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [{ id: 'stew', name: 'Lentil Stew', price: 12 }],
          },
        }
      }
      if (url === '/orders' && method === 'POST') {
        const req = body as { cardToken: string }
        if (req.cardToken === 'pm_card_visa') {
          return { status: 422, body: { detail: 'The order is 12.00, but the limit is 10.00' } }
        }
        return {
          status: 201,
          body: {
            id: 77,
            consumerId: 1,
            restaurantId: 3,
            state: 'AWAITING_PAYMENT',
            deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 1 }],
            total: 12,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: null,
          },
        }
      }
      if (url === '/orders/77') {
        return {
          body: {
            id: 77,
            consumerId: 1,
            restaurantId: 3,
            state: 'AWAITING_PAYMENT',
            deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 1 }],
            total: 12,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: null,
          },
        }
      }
      if (url === '/payments/77') {
        return {
          body: {
            reference: 77,
            state: 'NEEDS_CONFIRMATION',
            amount: 12,
            confirmationUrl: 'https://bank.example/confirm/77',
          },
        }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Lentil Stew')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add Lentil Stew' }))
    await user.type(screen.getByLabelText(/Street address/i), '1 Main')
    await user.type(screen.getByLabelText(/City/i), 'Boston')
    await user.type(screen.getByLabelText(/ZIP code/i), '02110')
    await user.click(screen.getByRole('button', { name: /Order and pay/i }))

    expect(await screen.findByRole('alert')).toHaveTextContent('the limit is 10.00')

    // Switch to 3-D Secure card and submit
    await user.click(screen.getByLabelText(/3-D Secure/i))
    await user.click(screen.getByRole('button', { name: /Order and pay/i }))

    await waitFor(() => {
      expect(window.location.hash).toBe('#/orders/77')
    })

    const stream = FakeEventSource.instances[FakeEventSource.instances.length - 1]
    expect(stream.url).toBe('/tracking/77/stream')

    act(() => {
      stream.emitTracking({
        orderId: 77,
        finished: false,
        steps: [
          { step: 'RECEIVED', detail: 'Warm Hearth', at: '2026-01-01T12:00:01Z' },
          { step: 'CONFIRMATION_NEEDED', detail: null, at: '2026-01-01T12:00:02Z' },
        ],
      })
    })

    const bankLink = await screen.findByRole('link', { name: 'Go to my bank' })
    expect(bankLink).toHaveAttribute('href', 'https://bank.example/confirm/77')
    expect(bankLink).not.toHaveAttribute('target', '_blank')

    // a declined card is not an error of the request, the news comes later
    act(() => {
      stream.emitTracking({
        orderId: 77,
        finished: true,
        steps: [
          { step: 'RECEIVED', detail: 'Warm Hearth', at: '2026-01-01T12:00:01Z' },
          { step: 'PAYMENT_DECLINED', detail: null, at: '2026-01-01T12:00:03Z' },
        ],
      })
    })

    expect(await screen.findByText(/declined this card/)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Go to my bank' })).not.toBeInTheDocument()
    expect(stream.closed).toBe(true)
  })

  it('closes the live tracking stream when finished is true and when leaving the order page', async () => {
    window.location.hash = '#/orders/7'

    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/orders/7') {
        return {
          body: {
            id: 7,
            consumerId: 1,
            restaurantId: 3,
            state: 'ACCEPTED',
            deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 1 }],
            total: 12,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: '2026-01-01T12:30:00Z',
          },
        }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [],
          },
        }
      }
      return { status: 404 }
    })

    const { unmount } = render(<App />)
    await screen.findByText(/Order #7/i)

    expect(FakeEventSource.instances).toHaveLength(1)
    const stream = FakeEventSource.instances[0]
    expect(stream.url).toBe('/tracking/7/stream')
    expect(stream.closed).toBe(false)

    act(() => {
      stream.emitTracking({
        orderId: 7,
        finished: false,
        steps: [
          { step: 'RECEIVED', detail: 'Warm Hearth', at: '2026-01-01T12:00:01Z' },
          { step: 'COURIER_FOUND', detail: 'Carl Li', at: '2026-01-01T12:05:00Z' },
        ],
      })
    })

    expect(await screen.findByText('Courier: Carl Li')).toBeInTheDocument()
    expect(screen.getAllByText('Carl Li will bring your order').length).toBeGreaterThan(0)
    expect(stream.closed).toBe(false)

    act(() => {
      stream.emitTracking({
        orderId: 7,
        finished: true,
        steps: [
          { step: 'RECEIVED', detail: 'Warm Hearth', at: '2026-01-01T12:00:01Z' },
          { step: 'COURIER_FOUND', detail: 'Carl Li', at: '2026-01-01T12:05:00Z' },
          { step: 'DELIVERED', detail: null, at: '2026-01-01T12:35:00Z' },
        ],
      })
    })

    expect(stream.closed).toBe(true)
    expect(await screen.findByRole('heading', { name: 'Delivered' })).toBeInTheDocument()
    unmount()

    // Also verify stream closes on unmount even if not finished
    FakeEventSource.instances = []
    const second = render(<App />)
    await screen.findByText(/Order #7/i)
    const openStream = FakeEventSource.instances[0]
    expect(openStream.closed).toBe(false)
    second.unmount()
    expect(openStream.closed).toBe(true)
  })

  it('shows 409 conflict message and reloads kitchen orders, and hides READY orders already ON_THE_WAY', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=kitchen-csrf'
    let kitchenLoads = 0

    installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      if (url === '/restaurants/mine') {
        return {
          body: [
            {
              id: 5,
              name: 'Rita Pasta',
              address: { street1: '2 Main St', city: 'Boston', zip: '02110' },
              menu: [{ id: 'p1', name: 'Penne', price: 14 }],
            },
          ],
        }
      }
      if (url === '/orders?restaurantId=5' && method === 'GET') {
        kitchenLoads += 1
        if (kitchenLoads === 1) {
          return {
            body: [
              {
                id: 101,
                consumerId: 1,
                restaurantId: 5,
                state: 'PLACED',
                deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
                lines: [{ menuItemId: 'p1', name: 'Penne', price: 14, quantity: 1 }],
                total: 14,
                placedAt: '2026-01-01T12:00:00Z',
                readyBy: null,
              },
              {
                id: 102,
                consumerId: 1,
                restaurantId: 5,
                state: 'READY',
                deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
                lines: [{ menuItemId: 'p1', name: 'Penne', price: 14, quantity: 2 }],
                total: 28,
                placedAt: '2026-01-01T11:30:00Z',
                readyBy: '2026-01-01T12:00:00Z',
              },
              {
                id: 103,
                consumerId: 1,
                restaurantId: 5,
                state: 'READY',
                deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
                lines: [{ menuItemId: 'p1', name: 'Penne', price: 14, quantity: 1 }],
                total: 14,
                placedAt: '2026-01-01T11:45:00Z',
                readyBy: '2026-01-01T12:10:00Z',
              },
            ],
          }
        }
        return { body: [] }
      }
      if (url === '/tracking?order=102&order=103') {
        return {
          body: [
            {
              orderId: 102,
              finished: false,
              steps: [
                { step: 'READY', detail: null, at: '2026-01-01T11:55:00Z' },
                { step: 'ON_THE_WAY', detail: null, at: '2026-01-01T11:58:00Z' },
              ],
            },
            {
              orderId: 103,
              finished: false,
              steps: [
                { step: 'COURIER_FOUND', detail: 'Carl Li', at: '2026-01-01T11:50:00Z' },
                { step: 'READY', detail: null, at: '2026-01-01T12:00:00Z' },
              ],
            },
          ],
        }
      }
      if (url === '/orders/101/accept' && method === 'POST') {
        return {
          status: 409,
          body: { title: 'Conflict', detail: 'This order was already cancelled by the customer.' },
        }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Order #101')).toBeInTheDocument()
    // Order #102 is ON_THE_WAY so it should be moved out of the kitchen; #103 stays in Ready
    expect(screen.queryByText('Order #102')).not.toBeInTheDocument()
    expect(screen.getByText('Order #103')).toBeInTheDocument()
    expect(screen.getByText(/Waiting for Carl Li to pick up/i)).toBeInTheDocument()

    const newCol = screen.getByRole('region', { name: 'New orders' })
    await user.click(within(newCol).getByRole('button', { name: 'Accept' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This order was already cancelled by the customer.',
    )
    await waitFor(() => {
      expect(kitchenLoads).toBe(2)
    })
  })

  it('keeps the newer order when an older answer comes late', async () => {
    window.location.hash = '#/orders/7'
    const late: ((answer: MockResponse) => void)[] = []
    const order = (state: string) => ({
      body: {
        id: 7,
        consumerId: 1,
        restaurantId: 3,
        restaurantName: 'Warm Hearth',
        state,
        deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
        lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 1 }],
        total: 12,
        placedAt: '2026-01-01T12:00:00Z',
        readyBy: null,
      },
    })
    let loads = 0
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/orders/7') {
        loads += 1
        if (loads === 2) return new Promise<MockResponse>((resolve) => late.push(resolve))
        return order(loads === 1 ? 'AWAITING_PAYMENT' : 'PREPARING')
      }
      return { status: 404 }
    })
    render(<App />)
    expect(await screen.findByRole('button', { name: 'Cancel order' })).toBeInTheDocument()
    const step = (...steps: string[]) =>
      act(async () =>
        FakeEventSource.instances[0].emitTracking({
          orderId: 7,
          finished: false,
          steps: steps.map((it) => ({ step: it, detail: null, at: '2026-01-01T12:00:01Z' })),
        } as Tracking),
      )

    await step('RECEIVED')
    await step('RECEIVED', 'PAID')
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument())
    await act(async () => late[0](order('ACCEPTED')))

    expect(screen.queryByRole('button', { name: 'Cancel order' })).not.toBeInTheDocument()
  })

  it('works with the keyboard alone: the focus stays where it was, and the page too', async () => {
    window.location.hash = '#/restaurants/3'
    const user = userEvent.setup()
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [{ id: 'stew', name: 'Lentil Stew', price: 12 }],
          },
        }
      }
      return { body: [] }
    })
    render(<App />)

    ;(await screen.findByRole('button', { name: 'Add Lentil Stew' })).focus()
    await user.keyboard('{Enter}')
    expect(screen.getByRole('button', { name: 'Add one more Lentil Stew' })).toHaveFocus()
    screen.getByRole('button', { name: 'Remove one Lentil Stew' }).focus()
    await user.keyboard('{Enter}')
    expect(screen.getByRole('button', { name: 'Add Lentil Stew' })).toHaveFocus()

    await user.click(screen.getByRole('link', { name: 'Skip to main content' }))
    expect(screen.getByRole('main')).toHaveFocus()
    expect(window.location.hash).toBe('#/restaurants/3')
  })

  it('offers login on 401 without navigating away or wiping form input', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=expired-csrf'
    window.location.hash = '#/restaurants/3'

    installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [{ id: 'stew', name: 'Lentil Stew', price: 12 }],
          },
        }
      }
      if (url === '/orders' && method === 'POST') {
        return { status: 401 }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Lentil Stew')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add Lentil Stew' }))
    const streetInput = screen.getByLabelText(/Street address/i)
    await user.type(streetInput, '99 Harbor Rd')
    await user.type(screen.getByLabelText(/City/i), 'Boston')
    await user.type(screen.getByLabelText(/ZIP code/i), '02110')

    await user.click(screen.getByRole('button', { name: /Order and pay/i }))

    expect(
      await screen.findByText(/Your session has ended\. Log in again to continue\./i),
    ).toBeInTheDocument()
    const loginLink = screen.getByRole('link', { name: 'Log in' })
    expect(loginLink).toHaveAttribute('href', '/oauth2/authorization/ftgo')

    // Form input must still be preserved
    expect(streetInput).toHaveValue('99 Harbor Rd')
    expect(window.location.hash).toBe('#/restaurants/3')
  })

  it('lets a courier wait while the kitchen works', async () => {
    const address = { street1: '2 Main St', city: 'Boston', zip: '02110' }
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'carl', roles: ['courier'] } }
      if (url === '/couriers/me') {
        return { body: { id: 9, firstName: 'Carl', lastName: 'Li', state: 'BUSY' } }
      }
      return {
        body: [{
          orderId: 55, state: 'ASSIGNED', courierId: 9, restaurantName: 'Rita Pasta', pickupAddress: address,
          deliveryAddress: address, readyBy: '2026-01-01T12:30:00Z', foodReady: false,
        }],
      }
    })

    render(<App />)

    expect(await screen.findByRole('button', { name: 'The kitchen is still working' })).toBeDisabled()
  })

  it('says that a new menu is saved, and why it is not', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/menu'
    let answer: MockResponse = {}
    installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      if (method === 'PUT') return answer
      return {
        body: [{
          id: 3, name: 'Rita Pasta', address: { street1: '2 Main St', city: 'Boston', zip: '02110' },
          menu: [{ id: '1', name: 'Lasagne', price: 12 }],
        }],
      }
    })

    render(<App />)

    await user.click(await screen.findByRole('button', { name: 'Save menu' }))
    expect(await screen.findByText('Menu updated.')).toBeInTheDocument()

    answer = { status: 409, body: { detail: 'Somebody else has just changed this menu' } }
    await user.click(screen.getByRole('button', { name: 'Save menu' }))
    expect(await screen.findByText('Somebody else has just changed this menu')).toBeInTheDocument()
  })

  it('asks for a review when the food has arrived, and only once', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=review-csrf'
    window.location.hash = '#/orders/7'
    let reviewsWork = false
    const { calls } = installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/orders/7') {
        return {
          body: {
            id: 7, consumerId: 1, restaurantId: 3, restaurantName: 'Rita Pasta', state: 'READY',
            deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' }, lines: [], total: 12,
            placedAt: '2026-01-01T12:00:00Z', readyBy: null,
          },
        }
      }
      if (url === '/reviews/7' && !reviewsWork) {
        reviewsWork = true
        return { status: 500 }
      }
      if (url === '/reviews' && method === 'POST') {
        return { status: 201, body: { stars: 4, comment: 'Warm', at: '2026-01-01T13:00:00Z' } }
      }
      return { status: 404 }
    })

    render(<App />)
    await waitFor(() => expect(FakeEventSource.instances.length).toBeGreaterThan(0))
    const steps: Tracking['steps'] = [{ step: 'ON_THE_WAY', detail: null, at: '2026-01-01T12:30:00Z' }]
    act(() => FakeEventSource.instances.at(-1)!.emitTracking({ orderId: 7, finished: false, steps }))
    expect(screen.queryByText('How was Rita Pasta?')).not.toBeInTheDocument()
    act(() =>
      FakeEventSource.instances.at(-1)!.emitTracking({
        orderId: 7,
        finished: true,
        steps: [...steps, { step: 'DELIVERED', detail: null, at: '2026-01-01T12:45:00Z' }],
      }),
    )

    expect(await screen.findByText('Could not load your review.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('How was Rita Pasta?')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Send review' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a number of stars first.')
    await user.click(screen.getByRole('radio', { name: /4 stars/ }))
    await user.type(screen.getByLabelText(/Do you want to say more/), 'Warm')
    await user.click(screen.getByRole('button', { name: 'Send review' }))

    expect(await screen.findByText('Thank you for your review')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Send review' })).not.toBeInTheDocument()
    const sent = calls.find((call) => call.url === '/reviews')!
    expect(sent.body).toEqual({ orderId: 7, stars: 4, comment: 'Warm' })
    expect(sent.headers['X-XSRF-TOKEN']).toBe('review-csrf')
  })

  it('shows a new restaurant without a reload', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      let restaurants: unknown[] = []
      installFakeFetch(({ url }) => (url === '/restaurants' ? { body: restaurants } : { status: 401 }))
      render(<App />)
      expect(await screen.findByText('No restaurants yet')).toBeInTheDocument()

      restaurants = [{ id: 1, name: 'Rita Pasta', address: { street1: '2 Main St', city: 'Boston', zip: '02110' } }]
      await act(() => vi.advanceTimersByTimeAsync(10_000))

      expect(await screen.findByText('Rita Pasta')).toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })

  it('opens both pages for somebody who cooks and drives', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/'
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant', 'courier'] } }
      if (url === '/couriers/me') return { body: { id: 9, firstName: 'Rita', lastName: 'Li', state: 'FREE' } }
      if (url === '/restaurants/mine' || url === '/deliveries') return { body: [] }
      return { status: 404 }
    })
    render(<App />)
    expect(await screen.findByRole('heading', { level: 1, name: 'Kitchen' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Deliveries' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Deliveries' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Kitchen' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Kitchen' })).toBeInTheDocument()
  })

  it('says that the session is over, not that the server is away, and stops asking', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      window.location.hash = '#/'
      let loggedIn = true
      const { calls } = installFakeFetch(({ url }) => {
        if (url === '/me') return { body: { name: 'carl', roles: ['courier'] } }
        if (!loggedIn) return { status: 401 }
        if (url === '/couriers/me') return { body: { id: 9, firstName: 'Carl', lastName: 'Li', state: 'FREE' } }
        return { body: [] }
      })
      render(<App />)
      expect(await screen.findByText(/Ready for a delivery/)).toBeInTheDocument()

      loggedIn = false
      await act(() => vi.advanceTimersByTimeAsync(5_000))
      expect(await screen.findByText(/Your session has ended/)).toBeInTheDocument()
      expect(screen.queryByText(/We cannot reach the server/)).not.toBeInTheDocument()

      const asked = calls.length
      await act(() => vi.advanceTimersByTimeAsync(20_000))
      expect(calls).toHaveLength(asked)
    } finally {
      vi.useRealTimers()
    }
  })

  it('keeps the menu that somebody types when the list does not load', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/menu'
    let works = true
    installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      if (method === 'PUT') {
        works = false
        return { status: 409, body: { detail: 'Somebody else has just changed this menu' } }
      }
      if (url === '/restaurants/mine' && works) {
        return {
          body: [{
            id: 3, name: 'Rita Pasta', address: { street1: '2 Main St', city: 'Boston', zip: '02110' },
            menu: [{ id: 'stew', name: 'Stew', price: 12 }],
          }],
        }
      }
      return { status: 500 }
    })
    render(<App />)
    await screen.findByRole('button', { name: 'Save menu' })
    await user.type(screen.getByDisplayValue('Stew'), ' of the day')
    await user.click(screen.getByRole('button', { name: 'Save menu' }))

    expect(await screen.findByText('Somebody else has just changed this menu')).toBeInTheDocument()
    expect(screen.getByDisplayValue('Stew of the day')).toBeInTheDocument()
  })

  it('offers the statement of a month as a file', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/menu'
    const address = { street1: '2 Main St', city: 'Boston', zip: '02110' }
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      return url === '/restaurants/mine' ? { body: [{ id: 3, name: 'Rita Pasta', address, menu: [] }] } : { body: [] }
    })
    render(<App />)
    const month = await screen.findByLabelText<HTMLSelectElement>('Statement for')
    const last = month.options[1].value

    await user.selectOptions(month, last)

    expect(last).toMatch(/^\d{4}-\d{2}$/)
    expect(screen.getByRole('link', { name: /statement of Rita Pasta/ }))
      .toHaveAttribute('href', expect.stringContaining(`/reports/restaurants/3/statement?month=${last}&zone=`))
  })

  it('sends the statement to an address after the code from there', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=mail-csrf'
    window.location.hash = '#/menu'
    const address = { street1: '2 Main St', city: 'Boston', zip: '02110' }
    const { calls } = installFakeFetch(({ url, method, body }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant'] } }
      if (url === '/restaurants/mine') return { body: [{ id: 3, name: 'Rita Pasta', address, menu: [] }] }
      if (url === '/restaurants/3/contact') {
        return { body: { email: method === 'PUT' ? (body as { email: string }).email : null, confirmed: false } }
      }
      if (url === '/restaurants/3/contact/confirmation') return { body: { email: 'rita@example.com', confirmed: true } }
      return method === 'POST' ? { status: 202 } : { body: [] }
    })
    render(<App />)
    const field = await screen.findByLabelText('Send it every month to')
    expect(screen.queryByRole('button', { name: 'Send by mail' })).not.toBeInTheDocument()

    await user.type(field, 'rita@example.com')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await user.type(await screen.findByLabelText('The code from the mail'), '0042 0042')
    expect(screen.queryByRole('button', { name: 'Send by mail' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Confirm' }))
    await user.click(await screen.findByRole('button', { name: 'Send by mail' }))

    expect(await screen.findByText(/is on its way to rita@example.com/)).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'PUT')!.body).toEqual({ email: 'rita@example.com' })
    const [confirmed, sent] = calls.filter((call) => call.method === 'POST')
    expect(confirmed.body).toEqual({ code: '00420042' })
    expect(sent.url).toMatch(/^\/reports\/restaurants\/3\/statement\/mail\?month=\d{4}-\d{2}&zone=/)
    expect(sent.headers['X-XSRF-TOKEN']).toBe('mail-csrf')
  })

  it('shows the office which restaurant has not got its statement', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/office'
    const mail = {
      restaurantId: 3, month: '2026-12', zone: 'Europe/Istanbul', recipient: null, sentAt: null, problem: null,
      createdAt: '2027-01-01T12:07:00Z',
    }
    const { calls } = installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') return { body: { refusedRefunds: [], stuckEvents: [] } }
      if (url === '/notifications/statement-mails') {
        return {
          body: [
            { ...mail, id: 'a', restaurantName: 'Rita Pasta', state: 'NO_ADDRESS' },
            { ...mail, id: 'b', restaurantName: 'Pizzeria', state: 'SENT', recipient: 'pizza@example.com' },
          ],
        }
      }
      return { body: [] }
    })
    render(<App />)
    const row = (await screen.findByRole('rowheader', { name: 'Rita Pasta' })).closest('tr')!
    expect(within(row).getByText('! No address')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('We try it again for Rita Pasta.')).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'POST')!.url)
      .toBe('/reports/restaurants/3/statement/mail?month=2026-12&zone=Europe%2FIstanbul')
  })

  it('shows the couriers of the chosen days', async () => {
    const user = userEvent.setup()
    window.location.hash = '#/office'
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') return { body: { refusedRefunds: [], stuckEvents: [] } }
      if (url.startsWith('/reports/couriers?days=7&')) {
        return { body: [{ courierId: 5, name: 'Carl', delivered: 2, foodWaitedMinutes: 6, onTheWayMinutes: 25 }] }
      }
      return { body: [] }
    })
    render(<App />)
    expect(await screen.findByText('Nothing was delivered in the last 30 days.')).toBeInTheDocument()

    await user.click(screen.getByRole('radio', { name: '7 days' }))

    const row = (await screen.findByRole('rowheader', { name: /Carl/ })).closest('tr')!
    expect(within(row).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['2', '6 min', '25 min'])
  })

  it('knows the months also in January', () => {
    expect(lastMonths(new Date(2027, 0, 31)).slice(0, 3)).toEqual(['2027-01', '2026-12', '2026-11'])
  })

  it('opens the same place again after the login', async () => {
    window.location.hash = '#/orders/7'
    render(<LoginLink className="" />)
    // jsdom cannot leave the page
    window.addEventListener('click', event => event.preventDefault(), { once: true })
    await userEvent.click(screen.getByRole('link', { name: 'Log in' }))

    window.history.replaceState(null, '', '/')
    returnToPlace()
    expect(window.location.hash).toBe('#/orders/7')

    // only once
    window.history.replaceState(null, '', '/')
    returnToPlace()
    expect(window.location.hash).toBe('')
  })

  it('handles courier 409 on picked-up by showing the message and reloading deliveries', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=courier-csrf'
    let deliveryLoads = 0

    installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'carl', roles: ['courier'] } }
      if (url === '/couriers/me') {
        return { body: { id: 9, firstName: 'Carl', lastName: 'Li', state: 'BUSY' } }
      }
      if (url === '/deliveries' && method === 'GET') {
        deliveryLoads += 1
        return {
          body: [
            {
              orderId: 55,
              state: 'ASSIGNED',
              courierId: 9,
              restaurantName: 'Rita Pasta',
              pickupAddress: { street1: '2 Main St', city: 'Boston', zip: '02110' },
              deliveryAddress: { street1: '77 Pine St', city: 'Boston', zip: '02114' },
              readyBy: '2026-01-01T12:30:00Z',
              foodReady: true,
            },
          ],
        }
      }
      if (url === '/deliveries/55/picked-up' && method === 'POST') {
        return {
          status: 409,
          body: { title: 'Conflict', detail: 'The kitchen is still preparing this order.' },
        }
      }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByText('Order #55')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Picked up' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'The kitchen is still preparing this order.',
    )
    await waitFor(() => {
      expect(deliveryLoads).toBe(2)
    })
  })

  it('asks GET /tracking/{id} when the stream closes with an error and offers login on 401', async () => {
    window.location.hash = '#/orders/19'

    const { calls } = installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 100 } }
      }
      if (url === '/orders/19') {
        return {
          body: {
            id: 19,
            consumerId: 1,
            restaurantId: 3,
            state: 'PLACED',
            deliveryAddress: { street1: '1 Main', city: 'Boston', zip: '02110' },
            lines: [{ menuItemId: 'stew', name: 'Lentil Stew', price: 12, quantity: 1 }],
            total: 12,
            placedAt: '2026-01-01T12:00:00Z',
            readyBy: null,
          },
        }
      }
      if (url === '/restaurants/3') {
        return {
          body: {
            id: 3,
            name: 'Warm Hearth',
            address: { street1: '8 Elm St', city: 'Boston', zip: '02110' },
            menu: [],
          },
        }
      }
      if (url === '/tracking/19') {
        return { status: 401 }
      }
      return { status: 404 }
    })

    render(<App />)
    await screen.findByText(/Order #19/i)

    const stream = FakeEventSource.instances[0]
    act(() => {
      stream.emitClosedError()
    })

    expect(
      await screen.findByText(/Your session has ended\. Log in again to continue\./i),
    ).toBeInTheDocument()
    expect(calls.some((c) => c.url === '/tracking/19' && c.method === 'GET')).toBe(true)
  })

  it('asks a first-time consumer for their name on 404 and sends POST /consumers with CSRF', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=new-consumer-csrf'
    let created = false

    const { calls } = installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        if (!created) return { status: 404 }
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 50 } }
      }
      if (url === '/consumers' && method === 'POST') {
        created = true
        return { status: 201, body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 50 } }
      }
      if (url === '/restaurants') return { body: [] }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByRole('heading', { name: 'What is your name?' })).toBeInTheDocument()
    await user.type(screen.getByLabelText(/First name/i), 'Alice')
    await user.type(screen.getByLabelText(/Last name/i), 'Ng')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByRole('heading', { name: 'Restaurants' })).toBeInTheDocument()
    const postConsumer = calls.find((c) => c.url === '/consumers' && c.method === 'POST')
    expect(postConsumer?.headers['X-XSRF-TOKEN']).toBe('new-consumer-csrf')
    expect(postConsumer?.body).toEqual({ firstName: 'Alice', lastName: 'Ng' })
  })

  it('starts an admin at Office with all four parts, and hides Office from a consumer', async () => {
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') {
        return {
          body: {
            refusedRefunds: [
              {
                orderId: 7,
                restaurantName: 'Rita Pasta',
                total: 12,
                refusedAt: '2027-01-01T18:00:00Z',
              },
            ],
            stuckEvents: [
              {
                event: 'OrderReady',
                listener: 'TrackingListener',
                since: '2027-01-01T18:00:00Z',
                attempts: 3,
              },
            ],
          },
        }
      }
      if (url.startsWith('/reports/days?days=2&')) {
        return {
          body: [
            {
              day: '2027-01-01',
              numbers: {
                orders: 12,
                delivered: 9,
                cancelled: 1,
                declined: 1,
                revenue: 214.5,
                averageMinutes: 34,
              },
            },
            {
              day: '2026-12-31',
              numbers: {
                orders: 9,
                delivered: 8,
                cancelled: 1,
                declined: 0,
                revenue: 180,
                averageMinutes: 30,
              },
            },
          ],
        }
      }
      if (url.startsWith('/reports/days?days=30&')) {
        return {
          body: [
            {
              day: '2027-01-01',
              numbers: {
                orders: 12,
                delivered: 9,
                cancelled: 1,
                declined: 1,
                revenue: 214.5,
                averageMinutes: 34,
              },
            },
            {
              day: '2026-12-31',
              numbers: {
                orders: 9,
                delivered: 8,
                cancelled: 1,
                declined: 0,
                revenue: 180,
                averageMinutes: 30,
              },
            },
          ],
        }
      }
      if (url.startsWith('/reports/restaurants?days=30&')) {
        return {
          body: [
            {
              restaurantId: 3,
              name: 'Rita Pasta',
              numbers: {
                orders: 12,
                delivered: 9,
                cancelled: 1,
                declined: 1,
                revenue: 214.5,
                averageMinutes: 34,
              },
            },
          ],
        }
      }
      if (url === '/reviews/ratings?restaurant=3') {
        return { body: [{ restaurantId: 3, average: 4.8, count: 5 }] }
      }
      if (url === '/reports/open-orders') {
        return {
          body: [
            {
              orderId: 41,
              restaurantName: 'Rita Pasta',
              total: 21.5,
              receivedAt: '2027-01-01T18:00:00Z',
              waitsFor: 'KITCHEN',
              since: '2027-01-01T18:05:00Z',
              readyBy: '2027-01-01T18:40:00Z',
              courierFound: true,
              late: false,
            },
          ],
        }
      }
      return { status: 404 }
    })

    const adminRender = render(<App />)
    expect(await screen.findByRole('heading', { level: 1, name: 'Office' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Office' })).toHaveAttribute('href', '#/office')
    expect(await screen.findByRole('heading', { name: 'Problems' })).toBeInTheDocument()
    expect(
      screen.getByText('The bank did not give the money back for order #7.'),
    ).toBeInTheDocument()
    expect(
      screen.getByText(
        'TrackingListener could not handle OrderReady, 3 attempts. We try again by ourselves.',
      ),
    ).toBeInTheDocument()

    expect(screen.getByRole('heading', { name: 'Today' })).toBeInTheDocument()
    expect(await screen.findByText('3 more than yesterday')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Open orders' })).toBeInTheDocument()
    expect(await screen.findByText(/Order #41 · Rita Pasta/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Reports' })).toBeInTheDocument()
    expect(await screen.findByText('4.8')).toBeInTheDocument()
    adminRender.unmount()

    // Consumer does not see Office link and #/office falls back to Restaurants
    window.location.hash = '#/office'
    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'alice', roles: ['consumer'] } }
      if (url === '/consumers/me') {
        return { body: { id: 1, firstName: 'Alice', lastName: 'Ng', orderLimit: 50 } }
      }
      if (url === '/restaurants') return { body: [] }
      return { status: 404 }
    })

    render(<App />)
    expect(await screen.findByRole('heading', { name: 'Restaurants' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Office' })).not.toBeInTheDocument()
  })

  it('lets a user with restaurant and admin roles open both Kitchen and Office', async () => {
    const user = userEvent.setup()

    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'rita', roles: ['restaurant', 'admin'] } }
      if (url === '/restaurants/mine') {
        return {
          body: [
            {
              id: 5,
              name: 'Rita Pasta',
              address: { street1: '2 Main St', city: 'Boston', zip: '02110' },
              menu: [{ id: 'p1', name: 'Penne', price: 14 }],
            },
          ],
        }
      }
      if (url === '/orders?restaurantId=5') return { body: [] }
      if (url === '/reports/problems') return { body: { refusedRefunds: [], stuckEvents: [] } }
      if (url.startsWith('/reports/days?')) return { body: [] }
      if (url.startsWith('/reports/restaurants?')) return { body: [] }
      if (url === '/reports/open-orders') return { body: [] }
      return { status: 404 }
    })

    render(<App />)

    expect(await screen.findByRole('heading', { level: 1, name: 'Kitchen' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Kitchen' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Office' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Office' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Office' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Kitchen' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Kitchen' })).toBeInTheDocument()
  })

  it('asks before marking a refused refund done, sends POST with CSRF, and removes the order', async () => {
    const user = userEvent.setup()
    document.cookie = 'FTGO_CSRF=office-csrf-77'
    let done = false

    const { calls } = installFakeFetch(({ url, method }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') {
        return {
          body: {
            refusedRefunds: done
              ? []
              : [
                  {
                    orderId: 7,
                    restaurantName: 'Rita Pasta',
                    total: 12,
                    refusedAt: '2027-01-01T18:00:00Z',
                  },
                ],
            stuckEvents: [],
          },
        }
      }
      if (url === '/reports/refused-refunds/7/done' && method === 'POST') {
        done = true
        return { status: 204 }
      }
      if (url.startsWith('/reports/days?')) return { body: [] }
      if (url.startsWith('/reports/restaurants?')) return { body: [] }
      if (url === '/reports/open-orders') return { body: [] }
      return { status: 404 }
    })

    render(<App />)

    const takeCareBtn = await screen.findByRole('button', { name: 'I have taken care of it' })
    await user.click(takeCareBtn)

    // Dialog asks first; POST must not be sent yet
    expect(screen.getByText(/This does not send money/i)).toBeInTheDocument()
    expect(calls.some((c) => c.url === '/reports/refused-refunds/7/done')).toBe(false)

    await user.click(screen.getByRole('button', { name: 'Yes, remove it' }))

    await waitFor(() => {
      expect(
        screen.queryByText('The bank did not give the money back for order #7.'),
      ).not.toBeInTheDocument()
    })

    const postCall = calls.find(
      (c) => c.url === '/reports/refused-refunds/7/done' && c.method === 'POST',
    )
    expect(postCall).toBeDefined()
    expect(postCall?.headers['X-XSRF-TOKEN']).toBe('office-csrf-77')
  })

  it('isolates a 500 error to only that Office section and recovers with Try again', async () => {
    const user = userEvent.setup()
    let openOrdersAttempts = 0

    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') return { body: { refusedRefunds: [], stuckEvents: [] } }
      if (url.startsWith('/reports/days?days=2&')) {
        return {
          body: [
            {
              day: '2027-01-01',
              numbers: {
                orders: 5,
                delivered: 4,
                cancelled: 0,
                declined: 0,
                revenue: 75,
                averageMinutes: 25,
              },
            },
          ],
        }
      }
      if (url.startsWith('/reports/days?days=30&')) return { body: [] }
      if (url.startsWith('/reports/restaurants?')) return { body: [] }
      if (url === '/reports/open-orders') {
        openOrdersAttempts += 1
        if (openOrdersAttempts === 1) {
          return { status: 500, body: { detail: 'Database busy' } }
        }
        return {
          body: [
            {
              orderId: 88,
              restaurantName: 'Warm Hearth',
              total: 18,
              receivedAt: '2027-01-01T18:00:00Z',
              waitsFor: 'KITCHEN',
              since: '2027-01-01T18:05:00Z',
              readyBy: '2027-01-01T18:35:00Z',
              courierFound: false,
              late: false,
            },
          ],
        }
      }
      return { status: 404 }
    })

    render(<App />)

    // Today still loads cleanly
    expect(await screen.findByText('$75.00')).toBeInTheDocument()

    // Open orders shows its own error and Try again
    const openSection = screen.getByRole('region', { name: 'Open orders' })
    expect(await within(openSection).findByRole('alert')).toHaveTextContent('Database busy')

    await user.click(within(openSection).getByRole('button', { name: 'Try again' }))
    expect(await within(openSection).findByText(/Order #88 · Warm Hearth/)).toBeInTheDocument()
  })

  it('lists late open orders before older on-time orders and supports the late-only filter', async () => {
    const user = userEvent.setup()

    installFakeFetch(({ url }) => {
      if (url === '/me') return { body: { name: 'amy', roles: ['admin'] } }
      if (url === '/reports/problems') return { body: { refusedRefunds: [], stuckEvents: [] } }
      if (url.startsWith('/reports/days?')) return { body: [] }
      if (url.startsWith('/reports/restaurants?')) return { body: [] }
      if (url === '/reports/open-orders') {
        return {
          body: [
            {
              orderId: 40,
              restaurantName: 'Early Bird',
              total: 15,
              receivedAt: '2027-01-01T17:00:00Z',
              waitsFor: 'DELIVERY',
              since: '2027-01-01T17:20:00Z',
              readyBy: '2027-01-01T17:30:00Z',
              courierFound: true,
              late: false,
            },
            {
              orderId: 41,
              restaurantName: 'Rita Pasta',
              total: 21.5,
              receivedAt: '2027-01-01T17:10:00Z',
              waitsFor: 'KITCHEN',
              since: '2027-01-01T17:15:00Z',
              readyBy: '2027-01-01T17:40:00Z',
              courierFound: true,
              late: true,
            },
          ],
        }
      }
      return { status: 404 }
    })

    render(<App />)

    const openSection = await screen.findByRole('region', { name: 'Open orders' })
    const items = await within(openSection).findAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0]).toHaveTextContent('Order #41 · Rita Pasta')
    expect(items[1]).toHaveTextContent('Order #40 · Early Bird')

    await user.click(within(openSection).getByLabelText(/Late only/i))
    const filtered = within(openSection).getAllByRole('listitem')
    expect(filtered).toHaveLength(1)
    expect(filtered[0]).toHaveTextContent('Order #41 · Rita Pasta')
  })
})
