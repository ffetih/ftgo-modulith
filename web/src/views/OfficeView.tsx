import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react'
import { api, ApiError } from '../api'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { CourierReport } from '../components/CourierReport'
import { RatingBadge, useRatings } from '../components/Reviews'
import { lastMonths, MonthSelect, StatementLink } from '../components/Statement'
import { StatementMails } from '../components/StatementMails'
import {
  EmptyView,
  ErrorView,
  InlineAlert,
  LoadingView,
  OFFLINE_MESSAGE,
} from '../components/StateViews'
import {
  formatDateTime,
  formatDay,
  formatElapsed,
  formatMinutes,
  formatMoney,
  formatShortDay,
  formatTime,
} from '../format'
import { useInOrder } from '../hooks/useInOrder'
import { useVisibilityPolling } from '../hooks/usePolling'
import type {
  DayReport,
  OpenOrder,
  ProblemsReport,
  RefusedRefund,
  RestaurantReport,
  WaitsFor,
} from '../types'

const POLL_MS = 10_000
const REPORT_RANGES = [7, 30, 90] as const
type ReportRange = (typeof REPORT_RANGES)[number]

const WAITS_FOR_LABEL: Record<WaitsFor, string> = {
  PAYMENT: 'payment',
  RESTAURANT: 'restaurant to accept',
  KITCHEN: 'kitchen',
  COURIER: 'courier pickup',
  DELIVERY: 'delivery',
}

function compareCount(today: number, yesterday: number | undefined): string | null {
  if (yesterday === undefined) return null
  const diff = today - yesterday
  if (diff === 0) return 'Same as yesterday'
  if (diff > 0) return `${diff} more than yesterday`
  return `${Math.abs(diff)} fewer than yesterday`
}

function compareMoney(today: number, yesterday: number | undefined): string | null {
  if (yesterday === undefined) return null
  const diff = Math.round((today - yesterday) * 100) / 100
  if (diff === 0) return 'Same as yesterday'
  if (diff > 0) return `${formatMoney(diff)} more than yesterday`
  return `${formatMoney(Math.abs(diff))} less than yesterday`
}

function compareMinutes(
  today: number | null,
  yesterday: number | null | undefined,
): string | null {
  if (today === null) return 'No deliveries yet'
  if (yesterday === undefined || yesterday === null) return 'No deliveries yesterday'
  const diff = Math.round(today) - Math.round(yesterday)
  if (diff === 0) return 'Same as yesterday'
  if (diff > 0) return `${diff} min more than yesterday`
  return `${Math.abs(diff)} min less than yesterday`
}

function ProblemsSection() {
  const [problems, setProblems] = useState<ProblemsReport | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [unauthorized, setUnauthorized] = useState(false)

  const [confirmRefund, setConfirmRefund] = useState<RefusedRefund | null>(null)
  const [busyOrderId, setBusyOrderId] = useState<number | null>(null)
  const [notice, setNotice] = useState<{ kind: 'error' | 'info'; message: string } | null>(null)
  const headingId = useId()

  const ask = useInOrder()

  const load = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    if (!options?.silent) {
      setLoading(true)
      setError(null)
    }
    const isNew = ask()
    try {
      const data = await api.getProblems(options?.signal)
      if (!isNew()) return
      setProblems(data)
      setError(null)
      setOffline(false)
      setUnauthorized(false)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (!isNew()) return
      if (err instanceof ApiError && err.status === 401) {
        setUnauthorized(true)
        if (!options?.silent) setError(err.message)
        return
      }
      const msg = err instanceof Error ? err.message : 'Could not load problems.'
      if (!options?.silent) {
        setError(msg)
      } else {
        setOffline(true)
      }
    } finally {
      if (!options?.silent) setLoading(false)
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void load({ signal: controller.signal })
    return () => controller.abort()
  }, [load])

  useVisibilityPolling(
    () => {
      void load({ silent: true })
    },
    POLL_MS,
    !unauthorized && problems !== null,
  )

  const handleConfirmDone = async () => {
    if (!confirmRefund) return
    const target = confirmRefund
    setConfirmRefund(null)
    setBusyOrderId(target.orderId)
    setNotice(null)
    try {
      await api.markRefundDone(target.orderId)
      await load({ silent: true })
    } catch (err) {
      if (err instanceof ApiError && err.status === 404) {
        setNotice({
          kind: 'info',
          message: `Somebody else has already taken care of order #${target.orderId}.`,
        })
        await load({ silent: true })
      } else {
        setNotice({
          kind: 'error',
          message: err instanceof Error ? err.message : 'Could not update this order.',
        })
      }
    } finally {
      setBusyOrderId(null)
    }
  }

  const count = problems ? problems.refusedRefunds.length + problems.stuckEvents.length : 0
  const hasItems = count > 0

  if (loading && !problems) {
    return null
  }

  if (!error && !hasItems && !notice && !offline) {
    return null
  }

  return (
    <section className="office-section" aria-labelledby={headingId}>
      <div className="section-header-row">
        <h2 id={headingId}>Problems</h2>
        {hasItems && (
          <span className="badge badge-danger">
            ! {count} {count === 1 ? 'needs' : 'need'} attention
          </span>
        )}
      </div>

      {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}

      {notice && (
        <InlineAlert
          kind={notice.kind}
          message={notice.message}
          onDismiss={() => setNotice(null)}
        />
      )}

      {error && <ErrorView message={error} onRetry={() => void load()} />}

      {!error && problems && hasItems && (
        <ul className="problems-list" role="list">
          {problems.refusedRefunds.map((refund) => (
            <li key={`refund-${refund.orderId}`} className="card problem-card problem-card-action">
              <div className="problem-body">
                <span className="badge badge-danger">! Refused refund</span>
                <p className="problem-title">
                  The bank did not give the money back for order #{refund.orderId}.
                </p>
                <p className="muted small">
                  {formatMoney(refund.total)} · {refund.restaurantName} ·{' '}
                  <time dateTime={refund.refusedAt}>{formatDateTime(refund.refusedAt)}</time>
                </p>
              </div>
              <div className="problem-actions">
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={busyOrderId === refund.orderId}
                  onClick={() => setConfirmRefund(refund)}
                >
                  {busyOrderId === refund.orderId ? 'Saving…' : 'I have taken care of it'}
                </button>
              </div>
            </li>
          ))}

          {problems.stuckEvents.map((ev, index) => (
            <li
              key={`event-${ev.listener}-${ev.event}-${ev.since}-${index}`}
              className="card problem-card"
            >
              <div className="problem-body">
                <span className="badge badge-warning">! Stuck event</span>
                <p className="problem-title">
                  {ev.listener} could not handle {ev.event}, {ev.attempts}{' '}
                  {ev.attempts === 1 ? 'attempt' : 'attempts'}. We try again by ourselves.
                </p>
                <p className="muted small">
                  Since <time dateTime={ev.since}>{formatDateTime(ev.since)}</time>
                </p>
              </div>
            </li>
          ))}
        </ul>
      )}

      <ConfirmDialog
        open={confirmRefund !== null}
        title={
          confirmRefund
            ? `Remove order #${confirmRefund.orderId} from problems?`
            : 'Remove from problems?'
        }
        message="This does not send money. It only takes the order off this list once you have sorted out the refund yourself."
        confirmLabel="Yes, remove it"
        cancelLabel="Keep it"
        busy={confirmRefund !== null && busyOrderId === confirmRefund.orderId}
        onConfirm={() => void handleConfirmDone()}
        onClose={() => setConfirmRefund(null)}
      />
    </section>
  )
}

function TodaySection() {
  const [days, setDays] = useState<DayReport[] | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [unauthorized, setUnauthorized] = useState(false)
  const headingId = useId()

  const ask = useInOrder()

  const load = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    if (!options?.silent) {
      setLoading(true)
      setError(null)
    }
    const isNew = ask()
    try {
      const list = await api.getReportDays(2, undefined, options?.signal)
      if (!isNew()) return
      setDays(list)
      setError(null)
      setOffline(false)
      setUnauthorized(false)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (!isNew()) return
      if (err instanceof ApiError && err.status === 401) {
        setUnauthorized(true)
        if (!options?.silent) setError(err.message)
        return
      }
      const msg = err instanceof Error ? err.message : 'Could not load today’s numbers.'
      if (!options?.silent) {
        setError(msg)
      } else {
        setOffline(true)
      }
    } finally {
      if (!options?.silent) setLoading(false)
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void load({ signal: controller.signal })
    return () => controller.abort()
  }, [load])

  useVisibilityPolling(
    () => {
      void load({ silent: true })
    },
    POLL_MS,
    !unauthorized && days !== null,
  )

  const today = days?.[0]
  const yesterday = days?.[1]

  const todayLost = today ? today.numbers.cancelled + today.numbers.declined : 0
  const yesterdayLost = yesterday
    ? yesterday.numbers.cancelled + yesterday.numbers.declined
    : undefined

  return (
    <section className="office-section" aria-labelledby={headingId}>
      <div className="section-header-row">
        <h2 id={headingId}>Today</h2>
        {today && <span className="muted small">{formatDay(today.day)}</span>}
      </div>

      {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}

      {loading && <LoadingView label="Loading today’s numbers…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void load()} />}

      {!loading && !error && today && (
        <div className="kpi-grid">
          <div className="card kpi-card">
            <span className="small-label">Orders</span>
            <strong className="kpi-value">{today.numbers.orders}</strong>
            <span className="muted small">
              {compareCount(today.numbers.orders, yesterday?.numbers.orders)}
            </span>
          </div>

          <div className="card kpi-card">
            <span className="small-label">Revenue</span>
            <strong className="kpi-value">{formatMoney(today.numbers.revenue)}</strong>
            <span className="muted small">
              {compareMoney(today.numbers.revenue, yesterday?.numbers.revenue)}
            </span>
          </div>

          <div className="card kpi-card">
            <span className="small-label">Average time to the door</span>
            <strong className="kpi-value">{formatMinutes(today.numbers.averageMinutes)}</strong>
            <span className="muted small">
              {compareMinutes(today.numbers.averageMinutes, yesterday?.numbers.averageMinutes)}
            </span>
          </div>

          <div className="card kpi-card">
            <span className="small-label">Cancelled or declined</span>
            <strong className="kpi-value">{todayLost}</strong>
            <span className="muted small">
              {today.numbers.cancelled} cancelled, {today.numbers.declined} declined
            </span>
            <span className="muted small">{compareCount(todayLost, yesterdayLost)}</span>
          </div>
        </div>
      )}
    </section>
  )
}

function OpenOrdersSection() {
  const [orders, setOrders] = useState<OpenOrder[] | null>(null)
  const [lateOnly, setLateOnly] = useState(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [unauthorized, setUnauthorized] = useState(false)
  const headingId = useId()
  const filterId = useId()

  const ask = useInOrder()

  const load = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    if (!options?.silent) {
      setLoading(true)
      setError(null)
    }
    const isNew = ask()
    try {
      const list = await api.getOpenOrders(options?.signal)
      if (!isNew()) return
      setOrders(list)
      setError(null)
      setOffline(false)
      setUnauthorized(false)
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') return
      if (!isNew()) return
      if (err instanceof ApiError && err.status === 401) {
        setUnauthorized(true)
        if (!options?.silent) setError(err.message)
        return
      }
      const msg = err instanceof Error ? err.message : 'Could not load open orders.'
      if (!options?.silent) {
        setError(msg)
      } else {
        setOffline(true)
      }
    } finally {
      if (!options?.silent) setLoading(false)
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void load({ signal: controller.signal })
    return () => controller.abort()
  }, [load])

  useVisibilityPolling(
    () => {
      void load({ silent: true })
    },
    POLL_MS,
    !unauthorized && orders !== null,
  )

  const sortedOrders = useMemo(() => {
    if (!orders) return []
    return [...orders].sort((a, b) => {
      if (a.late !== b.late) return a.late ? -1 : 1
      return Date.parse(a.receivedAt) - Date.parse(b.receivedAt)
    })
  }, [orders])

  const lateCount = useMemo(
    () => sortedOrders.filter((order) => order.late).length,
    [sortedOrders],
  )

  const visibleOrders = useMemo(
    () => (lateOnly ? sortedOrders.filter((order) => order.late) : sortedOrders),
    [sortedOrders, lateOnly],
  )

  return (
    <section className="office-section" aria-labelledby={headingId}>
      <div className="section-header-row">
        <div className="section-title-group">
          <h2 id={headingId}>Open orders</h2>
          {orders && <span className="count-pill">{orders.length}</span>}
        </div>

        <label htmlFor={filterId} className="filter-toggle">
          <input
            id={filterId}
            type="checkbox"
            checked={lateOnly}
            onChange={(e) => setLateOnly(e.target.checked)}
          />
          <span>Late only{orders ? ` (${lateCount})` : ''}</span>
        </label>
      </div>

      {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}

      {loading && <LoadingView label="Loading open orders…" />}

      {!loading && error && <ErrorView message={error} onRetry={() => void load()} />}

      {!loading && !error && orders && orders.length === 0 && (
        <EmptyView
          title="No open orders right now"
          message="Good news — everything has been delivered or closed."
        />
      )}

      {!loading && !error && orders && orders.length > 0 && visibleOrders.length === 0 && (
        <EmptyView
          title="No late orders"
          message="Good news — all open orders are on time."
        />
      )}

      {!loading && !error && visibleOrders.length > 0 && (
        <ul className="open-orders-list" role="list">
          {visibleOrders.map((order) => (
            <li
              key={order.orderId}
              className={`card open-order-card ${order.late ? 'open-order-late' : ''}`}
            >
              <div className="open-order-top">
                <div>
                  <strong className="open-order-title">
                    Order #{order.orderId} · {order.restaurantName}
                  </strong>
                  <p className="muted small">
                    {formatMoney(order.total)} · Placed {formatTime(order.receivedAt)}
                  </p>
                </div>
                {order.late && <span className="badge badge-danger">! Late · Call them</span>}
              </div>

              <div className="open-order-meta">
                <span className="info-chip">
                  Waiting for {WAITS_FOR_LABEL[order.waitsFor]}, {formatElapsed(order.since)}
                </span>
                <span className="info-chip">
                  {order.readyBy ? `Ready by ${formatTime(order.readyBy)}` : 'Not accepted yet'}
                </span>
                <span className={order.courierFound ? 'badge badge-live' : 'badge badge-neutral'}>
                  {order.courierFound ? 'Courier found' : 'No courier yet'}
                </span>
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

function RevenueChart({ days }: { days: DayReport[] }) {
  const chronological = useMemo(() => [...days].reverse(), [days])
  const [activeIndex, setActiveIndex] = useState<number | null>(null)
  const barRefs = useRef<Array<SVGGElement | null>>([])

  useEffect(() => {
    setActiveIndex(null)
  }, [days])

  const maxRevenue = useMemo(
    () => chronological.reduce((max, item) => Math.max(max, item.numbers.revenue), 0),
    [chronological],
  )

  const activeDay = activeIndex !== null ? chronological[activeIndex] ?? null : null

  if (chronological.length === 0) {
    return (
      <EmptyView
        title="No days to show"
        message="Daily revenue numbers will appear here."
      />
    )
  }

  const width = 640
  const height = 186
  const padLeft = 10
  const padRight = 10
  const padTop = 14
  const padBottom = 4
  const plotWidth = width - padLeft - padRight
  const plotHeight = height - padTop - padBottom
  const slotWidth = plotWidth / chronological.length
  const barGap = chronological.length > 40 ? 1 : chronological.length > 15 ? 2 : 6
  const barWidth = Math.max(2, slotWidth - barGap)
  const midIndex = Math.floor((chronological.length - 1) / 2)

  const focusBar = (index: number) => {
    const clamped = Math.max(0, Math.min(chronological.length - 1, index))
    setActiveIndex(clamped)
    barRefs.current[clamped]?.focus()
  }

  return (
    <div className="card chart-card">
      <div className="chart-header">
        <div>
          <h3>Daily revenue</h3>
          <p className="muted small">
            Oldest on the left · Peak {formatMoney(maxRevenue)}
          </p>
        </div>

        <div className="chart-tooltip" role="status" aria-live="polite">
          {activeDay ? (
            <>
              <strong>{formatDay(activeDay.day)}</strong>:{' '}
              <span>{formatMoney(activeDay.numbers.revenue)}</span> ·{' '}
              <span>
                {activeDay.numbers.orders}{' '}
                {activeDay.numbers.orders === 1 ? 'order' : 'orders'}
              </span>
              {activeDay.numbers.averageMinutes !== null && (
                <span> · {formatMinutes(activeDay.numbers.averageMinutes)} avg</span>
              )}
            </>
          ) : (
            <span className="muted">
              Hover, tap, or focus a bar to see a day’s revenue and orders.
            </span>
          )}
        </div>
      </div>

      <div className="chart-canvas" onMouseLeave={() => setActiveIndex(null)}>
        <svg
          viewBox={`0 0 ${width} ${height}`}
          className="revenue-svg"
          role="group"
          aria-label={`Daily revenue bar chart for the last ${chronological.length} days, oldest on the left`}
        >
          <line
            x1={padLeft}
            y1={padTop + plotHeight}
            x2={width - padRight}
            y2={padTop + plotHeight}
            className="chart-axis"
          />

          {chronological.map((entry, idx) => {
            const xSlot = padLeft + idx * slotWidth
            const xBar = xSlot + (slotWidth - barWidth) / 2
            const ratio = maxRevenue > 0 ? entry.numbers.revenue / maxRevenue : 0
            const barHeight = entry.numbers.revenue > 0 ? Math.max(3, ratio * plotHeight) : 2
            const yBar = padTop + plotHeight - barHeight
            const isActive = activeIndex === idx
            const label = `${formatDay(entry.day)}: ${formatMoney(entry.numbers.revenue)}, ${entry.numbers.orders} ${entry.numbers.orders === 1 ? 'order' : 'orders'}`

            return (
              <g
                key={entry.day}
                ref={(el) => {
                  barRefs.current[idx] = el
                }}
                role="button"
                // one stop for the Tab key, the arrows go from day to day
                tabIndex={idx === (activeIndex ?? chronological.length - 1) ? 0 : -1}
                aria-label={label}
                aria-pressed={isActive}
                className={`chart-bar-group ${isActive ? 'is-active' : ''}`}
                onMouseEnter={() => setActiveIndex(idx)}
                onFocus={() => setActiveIndex(idx)}
                onClick={() => setActiveIndex(idx)}
                onKeyDown={(e) => {
                  if (e.key === 'ArrowRight') {
                    e.preventDefault()
                    focusBar(idx + 1)
                  } else if (e.key === 'ArrowLeft') {
                    e.preventDefault()
                    focusBar(idx - 1)
                  } else if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault()
                    setActiveIndex(idx)
                  } else if (e.key === 'Escape') {
                    setActiveIndex(null)
                  }
                }}
              >
                <rect
                  x={xSlot}
                  y={padTop}
                  width={slotWidth}
                  height={plotHeight}
                  className="chart-hit-area"
                />
                <rect
                  x={xBar}
                  y={yBar}
                  width={barWidth}
                  height={barHeight}
                  rx={barWidth > 5 ? 3 : 1}
                  className={entry.numbers.revenue > 0 ? 'chart-bar' : 'chart-bar chart-bar-zero'}
                />
              </g>
            )
          })}

        </svg>
        {/* not in the picture, or a phone makes them too small to read */}
        <div className="chart-days muted small" aria-hidden="true">
          <span>{formatShortDay(chronological[0].day)}</span>
          {chronological.length > 2 && <span>{formatShortDay(chronological[midIndex].day)}</span>}
          <span>{formatShortDay(chronological[chronological.length - 1].day)}</span>
        </div>
      </div>

      <details className="report-details">
        <summary>Daily numbers table ({days.length} days)</summary>
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">
              Daily orders, revenue, and delivery times for the last {days.length} days
            </caption>
            <thead>
              <tr>
                <th scope="col">Day</th>
                <th scope="col" className="num">Orders</th>
                <th scope="col" className="num">Delivered</th>
                <th scope="col" className="num">Cancelled</th>
                <th scope="col" className="num">Declined</th>
                <th scope="col" className="num">Revenue</th>
                <th scope="col" className="num">Avg time</th>
              </tr>
            </thead>
            <tbody>
              {days.map((entry) => (
                <tr key={entry.day}>
                  <td>{formatDay(entry.day)}</td>
                  <td className="num">{entry.numbers.orders}</td>
                  <td className="num">{entry.numbers.delivered}</td>
                  <td className="num">{entry.numbers.cancelled}</td>
                  <td className="num">{entry.numbers.declined}</td>
                  <td className="num">{formatMoney(entry.numbers.revenue)}</td>
                  <td className="num">{formatMinutes(entry.numbers.averageMinutes)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  )
}

function ReportsSection() {
  const [range, setRange] = useState<ReportRange>(30)

  const [days, setDays] = useState<DayReport[] | null>(null)
  const [daysLoading, setDaysLoading] = useState(true)
  const [daysError, setDaysError] = useState<string | null>(null)

  const [restaurants, setRestaurants] = useState<RestaurantReport[] | null>(null)
  const [restaurantsLoading, setRestaurantsLoading] = useState(true)
  const [restaurantsError, setRestaurantsError] = useState<string | null>(null)

  const [month, setMonth] = useState(lastMonths()[0])

  const headingId = useId()
  const rangeId = useId()

  const ratings = useRatings(restaurants?.map((r) => r.restaurantId) ?? [], restaurants)

  const loadDays = useCallback(
    async (signal?: AbortSignal) => {
      setDaysLoading(true)
      setDaysError(null)
      try {
        setDays(await api.getReportDays(range, undefined, signal))
      } catch (err) {
        if (err instanceof DOMException && err.name === 'AbortError') return
        setDaysError(err instanceof Error ? err.message : 'Could not load daily report.')
      } finally {
        // another range was chosen meanwhile, and it is still loading
        if (!signal?.aborted) setDaysLoading(false)
      }
    },
    [range],
  )

  const loadRestaurants = useCallback(
    async (signal?: AbortSignal) => {
      setRestaurantsLoading(true)
      setRestaurantsError(null)
      try {
        setRestaurants(await api.getReportRestaurants(range, undefined, signal))
      } catch (err) {
        if (err instanceof DOMException && err.name === 'AbortError') return
        setRestaurantsError(
          err instanceof Error ? err.message : 'Could not load restaurant report.',
        )
      } finally {
        if (!signal?.aborted) setRestaurantsLoading(false)
      }
    },
    [range],
  )

  useEffect(() => {
    const controller = new AbortController()
    void loadDays(controller.signal)
    void loadRestaurants(controller.signal)
    return () => controller.abort()
  }, [loadDays, loadRestaurants])

  return (
    <section className="office-section" aria-labelledby={headingId}>
      <div className="section-header-row">
        <h2 id={headingId}>Reports</h2>

        <fieldset className="range-switch">
          <legend className="visually-hidden">Report period</legend>
          {REPORT_RANGES.map((option) => (
            <label key={option} className={`range-option ${range === option ? 'is-selected' : ''}`}>
              <input
                type="radio"
                name={rangeId}
                value={option}
                checked={range === option}
                onChange={() => setRange(option)}
              />
              <span>{option} days</span>
            </label>
          ))}
        </fieldset>
      </div>

      {daysLoading && <LoadingView label={`Loading ${range}-day chart…`} />}
      {!daysLoading && daysError && <ErrorView message={daysError} onRetry={() => void loadDays()} />}
      {!daysLoading && !daysError && days && <RevenueChart days={days} />}

      <div className="office-subsection">
        <div className="section-header-row">
          <h3>Restaurants ({range} days)</h3>
          <MonthSelect month={month} onChange={setMonth} />
        </div>

        {restaurantsLoading && <LoadingView label="Loading restaurant numbers…" />}

        {!restaurantsLoading && restaurantsError && (
          <ErrorView message={restaurantsError} onRetry={() => void loadRestaurants()} />
        )}

        {!restaurantsLoading && !restaurantsError && restaurants && restaurants.length === 0 && (
          <EmptyView
            title="No restaurant activity"
            message={`No orders were placed in the last ${range} days.`}
          />
        )}

        {!restaurantsLoading && !restaurantsError && restaurants && restaurants.length > 0 && (
          <div className="card table-card">
            <div className="table-wrap">
              <table className="data-table">
                <caption className="visually-hidden">
                  Restaurant performance for the last {range} days
                </caption>
                <thead>
                  <tr>
                    <th scope="col">Restaurant</th>
                    <th scope="col">Stars</th>
                    <th scope="col" className="num">Orders</th>
                    <th scope="col" className="num">Revenue</th>
                    <th scope="col" className="num">Cancelled</th>
                    <th scope="col" className="num">Avg time</th>
                    <th scope="col">Statement</th>
                  </tr>
                </thead>
                <tbody>
                  {restaurants.map((row) => (
                    <tr key={row.restaurantId}>
                      <th scope="row">{row.name}</th>
                      <td>
                        <RatingBadge rating={ratings.get(row.restaurantId)} />
                      </td>
                      <td className="num">{row.numbers.orders}</td>
                      <td className="num">{formatMoney(row.numbers.revenue)}</td>
                      <td className="num">{row.numbers.cancelled}</td>
                      <td className="num">{formatMinutes(row.numbers.averageMinutes)}</td>
                      <td>
                        <StatementLink restaurantId={row.restaurantId} name={row.name} month={month} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </div>

      <CourierReport days={range} />
    </section>
  )
}

export function OfficeView() {
  return (
    <section className="page-section office-page">
      <div className="page-header">
        <div>
          <h1 id="main-heading" tabIndex={-1}>
            Office
          </h1>
          <p className="muted">Problems, today’s numbers, open orders, and reports.</p>
        </div>
      </div>

      <ProblemsSection />
      <TodaySection />
      <OpenOrdersSection />
      <ReportsSection />
      <StatementMails />
    </section>
  )
}
