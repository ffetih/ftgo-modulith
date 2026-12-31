import type { ReactNode } from 'react'

const PLACE = 'ftgo.place'

/** The login leaves this page and comes back to "/". So remember what was open. */
export function LoginLink({ className, children = 'Log in' }: { className: string; children?: ReactNode }) {
  return (
    <a href="/oauth2/authorization/ftgo" className={className} onClick={rememberPlace}>
      {children}
    </a>
  )
}

function rememberPlace() {
  try {
    sessionStorage.setItem(PLACE, window.location.hash)
  } catch {
    // without storage the start page opens after the login
  }
}

export function returnToPlace() {
  try {
    const place = sessionStorage.getItem(PLACE)
    sessionStorage.removeItem(PLACE)
    if (place && !window.location.hash) {
      window.history.replaceState(null, '', window.location.pathname + window.location.search + place)
    }
  } catch {
    // see above
  }
}
