import { useCallback, useEffect, useId, useState } from 'react'
import { api, ApiError } from '../api'
import { formatDateTime } from '../format'
import { useInOrder } from '../hooks/useInOrder'
import { useVisibilityPolling } from '../hooks/usePolling'
import type { StatementMail } from '../types'
import { nameOf } from './Statement'
import { ErrorView, InlineAlert, OFFLINE_MESSAGE } from './StateViews'

const STATE = {
  WAITING: { text: 'On its way', badge: 'badge-neutral' },
  SENT: { text: 'Sent', badge: 'badge-live' },
  REFUSED: { text: '! Wrong address', badge: 'badge-danger' },
  NO_ADDRESS: { text: '! No address', badge: 'badge-warning' },
} as const

/** For the office: has every restaurant got its statement? Nothing to see before the first one. */
export function StatementMails() {
  const [mails, setMails] = useState<StatementMail[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [notice, setNotice] = useState<{ kind: 'info' | 'error'; message: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const headingId = useId()

  const ask = useInOrder()

  const load = useCallback(async (options?: { silent?: boolean; signal?: AbortSignal }) => {
    const isNew = ask()
    try {
      const list = await api.getStatementMails(options?.signal)
      if (!isNew()) return
      setMails(list)
      setError(null)
      setOffline(false)
    } catch (err) {
      if (options?.signal?.aborted || !isNew()) return
      if (!options?.silent) setError(err instanceof Error ? err.message : 'Could not load the mails.')
      else if (!(err instanceof ApiError && err.status === 401)) setOffline(true)
    }
  }, [ask])

  useEffect(() => {
    const controller = new AbortController()
    void load({ signal: controller.signal })
    return () => controller.abort()
  }, [load])

  useVisibilityPolling(() => void load({ silent: true }), 10_000, mails !== null)

  const sendAgain = async (mail: StatementMail) => {
    setBusy(true)
    setNotice(null)
    try {
      await api.sendStatement(mail.restaurantId, mail.month, mail.zone)
      setNotice({ kind: 'info', message: `We try it again for ${mail.restaurantName}.` })
      await load({ silent: true })
    } catch (err) {
      setNotice({ kind: 'error', message: err instanceof Error ? err.message : 'This did not work.' })
    } finally {
      setBusy(false)
    }
  }

  if (!error && !mails?.length) return null
  return (
    <section className="office-section" aria-labelledby={headingId}>
      <div className="section-header-row">
        <h2 id={headingId}>Statements by mail</h2>
      </div>
      {offline && <InlineAlert kind="warning" message={OFFLINE_MESSAGE} />}
      {notice && <InlineAlert kind={notice.kind} message={notice.message} onDismiss={() => setNotice(null)} />}
      {error && <ErrorView message={error} onRetry={() => void load()} />}
      {!error && mails && (
        <div className="card table-card">
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">The newest statements that went out by mail</caption>
              <thead>
                <tr>
                  <th scope="col">Restaurant</th>
                  <th scope="col">Month</th>
                  <th scope="col">To</th>
                  <th scope="col">State</th>
                  <th scope="col">Time</th>
                  <th scope="col">Action</th>
                </tr>
              </thead>
              <tbody>
                {mails.map((mail) => (
                  <tr key={mail.id}>
                    <th scope="row">{mail.restaurantName}</th>
                    <td>{nameOf(mail.month)}</td>
                    <td>{mail.recipient ?? '—'}</td>
                    <td><span className={`badge ${STATE[mail.state].badge}`}>{STATE[mail.state].text}</span></td>
                    <td>{formatDateTime(mail.sentAt ?? mail.createdAt)}</td>
                    <td>
                      {(mail.state === 'REFUSED' || mail.state === 'NO_ADDRESS') && (
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          disabled={busy}
                          onClick={() => void sendAgain(mail)}
                        >
                          Try again
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </section>
  )
}
