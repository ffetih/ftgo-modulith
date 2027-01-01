import { useCallback, useRef } from 'react'

/**
 * For a view that asks the same question again and again. Two answers can overtake each other, and then the old one
 * would stay on the page. Call it before each request, and the result after it: false means that a newer answer is
 * already there.
 */
export function useInOrder(): () => () => boolean {
  const asked = useRef(0)
  const shown = useRef(0)

  return useCallback(() => {
    asked.current += 1
    const mine = asked.current
    return () => {
      if (mine < shown.current) return false
      shown.current = mine
      return true
    }
  }, [])
}
