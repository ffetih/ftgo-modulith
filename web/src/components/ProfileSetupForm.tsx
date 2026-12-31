import { useId, useState, type FormEvent } from 'react'
import { InlineAlert } from './StateViews'

interface ProfileSetupFormProps {
  title: string
  description: string
  submitLabel: string
  onSubmit: (firstName: string, lastName: string) => Promise<void>
}

export function ProfileSetupForm({
  title,
  description,
  submitLabel,
  onSubmit,
}: ProfileSetupFormProps) {
  const [firstName, setFirstName] = useState('')
  const [lastName, setLastName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const baseId = useId()

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault()
    const first = firstName.trim()
    const last = lastName.trim()
    if (!first || !last) {
      setError('Please enter both your first and last name.')
      return
    }

    setSubmitting(true)
    setError(null)
    try {
      await onSubmit(first, last)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save your name.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="card narrow-card" aria-labelledby={`${baseId}-heading`}>
      <h2 id={`${baseId}-heading`}>{title}</h2>
      <p className="muted">{description}</p>

      {error && <InlineAlert message={error} />}

      <form onSubmit={handleSubmit} className="stack-form">
        <div className="field">
          <label htmlFor={`${baseId}-first`}>
            First name <span aria-hidden="true">*</span>
          </label>
          <input
            id={`${baseId}-first`}
            name="firstName"
            type="text"
            autoComplete="given-name"
            enterKeyHint="next"
            required
            value={firstName}
            onChange={(e) => setFirstName(e.target.value)}
            disabled={submitting}
          />
        </div>

        <div className="field">
          <label htmlFor={`${baseId}-last`}>
            Last name <span aria-hidden="true">*</span>
          </label>
          <input
            id={`${baseId}-last`}
            name="lastName"
            type="text"
            autoComplete="family-name"
            enterKeyHint="done"
            required
            value={lastName}
            onChange={(e) => setLastName(e.target.value)}
            disabled={submitting}
          />
        </div>

        <button type="submit" className="btn btn-primary" disabled={submitting}>
          {submitting ? 'Saving…' : submitLabel}
        </button>
      </form>
    </section>
  )
}
