import { useEffect, useRef } from 'react'
import { onUnauthorized } from '../api'

export function useVisibilityPolling(callback: () => void, intervalMs: number, enabled: boolean) {
  const savedCallback = useRef(callback)

  useEffect(() => {
    savedCallback.current = callback
  }, [callback])

  useEffect(() => {
    if (!enabled) return

    let timerId: number | null = null
    let loggedOut = false

    const start = () => {
      if (timerId !== null || loggedOut) return
      timerId = window.setInterval(() => {
        if (document.visibilityState !== 'hidden') {
          savedCallback.current()
        }
      }, intervalMs)
    }

    const stop = () => {
      if (timerId !== null) {
        window.clearInterval(timerId)
        timerId = null
      }
    }

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'hidden') {
        stop()
      } else if (!loggedOut) {
        savedCallback.current()
        start()
      }
    }

    if (document.visibilityState !== 'hidden') {
      start()
    }

    // the login loads the page again, so nobody has to start it later
    const forget = onUnauthorized(() => {
      loggedOut = true
      stop()
    })

    document.addEventListener('visibilitychange', handleVisibilityChange)
    return () => {
      forget()
      stop()
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
  }, [intervalMs, enabled])
}
