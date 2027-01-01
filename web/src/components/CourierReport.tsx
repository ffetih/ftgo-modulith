import { useCallback, useEffect, useState } from 'react'
import { api } from '../api'
import { formatMinutes } from '../format'
import type { CourierNumbers } from '../types'
import { EmptyView, ErrorView, LoadingView } from './StateViews'

/** For the office: who brings how much, and how long the food waits for it. */
export function CourierReport({ days }: { days: number }) {
  const [couriers, setCouriers] = useState<CourierNumbers[] | null>(null)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(
    async (signal?: AbortSignal) => {
      setCouriers(null)
      setError(null)
      try {
        setCouriers(await api.getReportCouriers(days, undefined, signal))
      } catch (err) {
        if (!signal?.aborted) setError(err instanceof Error ? err.message : 'Could not load the couriers.')
      }
    },
    [days],
  )

  useEffect(() => {
    const controller = new AbortController()
    void load(controller.signal)
    return () => controller.abort()
  }, [load])

  return (
    <div className="office-subsection">
      <h3>Couriers ({days} days)</h3>
      {error && <ErrorView message={error} onRetry={() => void load()} />}
      {!error && !couriers && <LoadingView label="Loading the couriers…" />}
      {couriers?.length === 0 && (
        <EmptyView title="No deliveries" message={`Nothing was delivered in the last ${days} days.`} />
      )}
      {couriers && couriers.length > 0 && (
        <div className="card table-card">
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">The couriers of the last {days} days</caption>
              <thead>
                <tr>
                  <th scope="col">Courier</th>
                  <th scope="col" className="num">Delivered</th>
                  <th scope="col" className="num">Food waited</th>
                  <th scope="col" className="num">On the way</th>
                </tr>
              </thead>
              <tbody>
                {couriers.map((it) => (
                  <tr key={it.courierId}>
                    <th scope="row">{it.name} <span className="muted small">#{it.courierId}</span></th>
                    <td className="num">{it.delivered}</td>
                    <td className="num">{formatMinutes(it.foodWaitedMinutes)}</td>
                    <td className="num">{formatMinutes(it.onTheWayMinutes)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  )
}
