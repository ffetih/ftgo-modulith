import { useEffect, useRef } from 'react'

export function useVisibilityPolling(callback: () => void, intervalMs: number, enabled: boolean) {
  const savedCallback = useRef(callback)

  useEffect(() => {
    savedCallback.current = callback
  }, [callback])

  useEffect(() => {
    if (!enabled) return

    let timerId: number | null = null

    const start = () => {
      if (timerId !== null) return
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
      } else {
        savedCallback.current()
        start()
      }
    }

    if (document.visibilityState !== 'hidden') {
      start()
    }

    document.addEventListener('visibilitychange', handleVisibilityChange)
    return () => {
      stop()
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
  }, [intervalMs, enabled])
}
