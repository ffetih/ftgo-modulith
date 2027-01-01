import { useEffect, useId, useState, type FormEvent } from 'react'
import { api, browserTimeZone } from '../api'
import type { Contact } from '../types'
import { InlineAlert } from './StateViews'

/** This month and the eleven before it, as the server wants them: 2026-12. */
export function lastMonths(now = new Date()): string[] {
  return Array.from({ length: 12 }, (_, back) => {
    const month = new Date(now.getFullYear(), now.getMonth() - back, 1)
    return `${month.getFullYear()}-${String(month.getMonth() + 1).padStart(2, '0')}`
  })
}

const monthFormatter = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric' })

export function nameOf(month: string): string {
  const [year, number] = month.split('-').map(Number)
  return monthFormatter.format(new Date(year, number - 1, 1))
}

export function MonthSelect({ month, onChange }: { month: string; onChange: (month: string) => void }) {
  const id = useId()
  return (
    <div className="inline-select">
      <label htmlFor={id}>Statement for</label>
      <select id={id} value={month} onChange={(event) => onChange(event.target.value)}>
        {lastMonths().map((it) => (
          <option key={it} value={it}>{nameOf(it)}</option>
        ))}
      </select>
    </div>
  )
}

/** A link and not a script: the browser sends its cookie and saves the file. */
export function StatementLink({ restaurantId, name, month }: { restaurantId: number; name: string; month: string }) {
  const query = `month=${month}&zone=${encodeURIComponent(browserTimeZone())}`
  return (
    <a
      className="btn btn-secondary btn-sm"
      href={`/reports/restaurants/${restaurantId}/statement?${query}`}
      download
      aria-label={`Download the statement of ${name} for ${nameOf(month)} as PDF`}
    >
      PDF
    </a>
  )
}

/** For the restaurant itself: get the file, or say where it should go every month. */
export function StatementCard({ restaurantId, name }: { restaurantId: number; name: string }) {
  const [month, setMonth] = useState(lastMonths()[0])
  const [saved, setSaved] = useState<Contact>({ email: null, confirmed: false })
  const [code, setCode] = useState('')
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(true)
  const [notice, setNotice] = useState<{ kind: 'info' | 'error'; message: string } | null>(null)
  const id = useId()

  useEffect(() => {
    const controller = new AbortController()
    api
      .getContact(restaurantId, controller.signal)
      .then((contact) => {
        setSaved(contact)
        setEmail(contact.email ?? '')
      })
      .catch((err) => {
        if (!controller.signal.aborted) setNotice({ kind: 'error', message: textOf(err) })
      })
      .finally(() => {
        if (!controller.signal.aborted) setBusy(false)
      })
    return () => controller.abort()
  }, [restaurantId])

  const run = async (action: () => Promise<string>) => {
    setBusy(true)
    setNotice(null)
    try {
      setNotice({ kind: 'info', message: await action() })
    } catch (err) {
      setNotice({ kind: 'error', message: textOf(err) })
    } finally {
      setBusy(false)
    }
  }

  const save = (event: FormEvent) => {
    event.preventDefault()
    void run(async () => {
      const contact = await api.changeContact(restaurantId, email.trim() || null)
      setSaved(contact)
      setCode('')
      if (!contact.email) return 'We send no more mails.'
      return contact.confirmed ? `${contact.email} is already confirmed.` : `We have sent a code to ${contact.email}.`
    })
  }

  const confirm = (event: FormEvent) => {
    event.preventDefault()
    void run(async () => {
      const contact = await api.confirmContact(restaurantId, code.replace(/\s/g, ''))
      setSaved(contact)
      return `We send the statement of each month to ${contact.email}.`
    })
  }

  const send = () =>
    void run(async () => {
      await api.sendStatement(restaurantId, month)
      return `The statement for ${nameOf(month)} is on its way to ${saved.email}.`
    })

  const same = email.trim() === (saved.email ?? '')

  return (
    <section className="card statement-card" aria-label="Monthly statement">
      <div>
        <h2>Monthly statement</h2>
        <p className="muted small">All orders that are paid and not cancelled.</p>
      </div>
      <div className="toolbar-controls">
        <MonthSelect month={month} onChange={setMonth} />
        <StatementLink restaurantId={restaurantId} name={name} month={month} />
        {saved.confirmed && (
          <button type="button" className="btn btn-secondary btn-sm" disabled={busy} onClick={send}>
            Send by mail
          </button>
        )}
      </div>
      <form className="statement-mail" onSubmit={save}>
        <div className="field">
          <label htmlFor={id}>Send it every month to</label>
          <input
            id={id}
            type="email"
            maxLength={320}
            placeholder="No mails"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
          />
        </div>
        <button type="submit" className="btn btn-secondary" disabled={busy || (same && (saved.confirmed || !saved.email))}>
          {same && saved.email && !saved.confirmed ? 'Send a new code' : 'Save'}
        </button>
      </form>
      {same && saved.email && !saved.confirmed && (
        <form className="statement-mail" onSubmit={confirm}>
          <div className="field">
            <label htmlFor={`${id}-code`}>The code from the mail</label>
            <input
              id={`${id}-code`}
              type="text"
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={12}
              placeholder="8 digits"
              value={code}
              onChange={(event) => setCode(event.target.value)}
            />
          </div>
          <button type="submit" className="btn btn-primary" disabled={busy || !/^\d{8}$/.test(code.replace(/\s/g, ''))}>
            Confirm
          </button>
        </form>
      )}
      {notice && <InlineAlert kind={notice.kind} message={notice.message} onDismiss={() => setNotice(null)} />}
    </section>
  )
}

function textOf(err: unknown): string {
  return err instanceof Error ? err.message : 'This did not work.'
}
