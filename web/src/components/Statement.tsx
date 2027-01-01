import { useId, useState } from 'react'
import { browserTimeZone } from '../api'

/** This month and the eleven before it, as the server wants them: 2026-12. */
export function lastMonths(now = new Date()): string[] {
  return Array.from({ length: 12 }, (_, back) => {
    const month = new Date(now.getFullYear(), now.getMonth() - back, 1)
    return `${month.getFullYear()}-${String(month.getMonth() + 1).padStart(2, '0')}`
  })
}

const monthFormatter = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric' })

function nameOf(month: string): string {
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

/** For the restaurant itself. */
export function StatementCard({ restaurantId, name }: { restaurantId: number; name: string }) {
  const [month, setMonth] = useState(lastMonths()[0])
  return (
    <section className="card statement-card" aria-label="Monthly statement">
      <div>
        <h2>Monthly statement</h2>
        <p className="muted small">All orders that are paid and not cancelled.</p>
      </div>
      <div className="toolbar-controls">
        <MonthSelect month={month} onChange={setMonth} />
        <StatementLink restaurantId={restaurantId} name={name} month={month} />
      </div>
    </section>
  )
}
