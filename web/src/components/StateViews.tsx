import { useRef, type ReactNode } from 'react'
import { getCsrfToken } from '../api'
import { LoginLink } from '../login'

/** While a list loads itself again. It goes away with the next answer. */
export const OFFLINE_MESSAGE = 'We cannot reach the server. This can be old, we keep trying.'

export function LoadingView({ label = 'Loading…' }: { label?: string }) {
  return (
    <div className="state-box" aria-busy="true">
      <div className="spinner" aria-hidden="true" />
      <p>{label}</p>
    </div>
  )
}

export function EmptyView({
  title,
  message,
  action,
}: {
  title: string
  message: string
  action?: ReactNode
}) {
  return (
    <div className="state-box state-empty">
      <h3>{title}</h3>
      <p>{message}</p>
      {action && <div className="state-action">{action}</div>}
    </div>
  )
}

export function ErrorView({
  message,
  onRetry,
}: {
  message: string
  onRetry?: () => void
}) {
  return (
    <div className="state-box state-error" role="alert">
      <p>{message}</p>
      {onRetry && (
        <div className="state-action">
          <button type="button" className="btn btn-secondary" onClick={onRetry}>
            Try again
          </button>
        </div>
      )}
    </div>
  )
}

export function InlineAlert({
  kind = 'error',
  message,
  onDismiss,
}: {
  kind?: 'error' | 'info' | 'warning'
  message: string
  onDismiss?: () => void
}) {
  return (
    <div className={`alert alert-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>
      <span>{message}</span>
      {onDismiss && (
        <button
          type="button"
          className="btn-link"
          onClick={onDismiss}
          aria-label="Dismiss message"
        >
          Dismiss
        </button>
      )}
    </div>
  )
}

export function SessionExpiredBanner() {
  return (
    <div className="session-banner" role="alert">
      <div className="session-banner-inner">
        <span>Your session has ended. Log in again to continue.</span>
        <LoginLink className="btn btn-primary btn-sm" />
      </div>
    </div>
  )
}

export function LogoutForm() {
  const csrfInputRef = useRef<HTMLInputElement>(null)

  const handleSubmit = () => {
    if (csrfInputRef.current) {
      csrfInputRef.current.value = getCsrfToken()
    }
  }

  return (
    <form method="post" action="/logout" onSubmit={handleSubmit} className="logout-form">
      <input ref={csrfInputRef} type="hidden" name="_csrf" defaultValue={getCsrfToken()} />
      <button type="submit" className="btn btn-ghost btn-sm">
        Log out
      </button>
    </form>
  )
}
