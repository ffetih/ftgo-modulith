import { useEffect, useId, useState, type FormEvent } from 'react'
import { api, ApiError } from '../api'
import { formatDate } from '../format'
import type { Rating, Review } from '../types'
import { ErrorView, InlineAlert } from './StateViews'

const STARS = [1, 2, 3, 4, 5]
const MEANING = ['', 'Bad', 'Not so good', 'All right', 'Good', 'Excellent']

/**
 * The ratings of these restaurants. It is only an extra, so a page works without them.
 * They load again when "list" is another one, also with the same restaurants in it.
 */
export function useRatings(restaurantIds: number[], list?: unknown): Map<number, Rating> {
  const [ratings, setRatings] = useState<Map<number, Rating>>(new Map())
  const key = restaurantIds.join()
  useEffect(() => {
    const controller = new AbortController()
    api
      .getRatings(key ? key.split(',').map(Number) : [], controller.signal)
      .then((found) => setRatings(new Map(found.map((it) => [it.restaurantId, it]))))
      .catch(() => {})
    return () => controller.abort()
  }, [key, list])
  return ratings
}

export function RatingBadge({ rating }: { rating: Rating | undefined }) {
  if (!rating) return <span className="rating muted small">No reviews yet</span>
  return (
    <span className="rating small">
      <span className="star" aria-hidden="true">★</span>
      <span className="visually-hidden">Rating: </span>
      <strong>{rating.average.toFixed(1)}</strong>
      <span className="muted">
        ({rating.count} {rating.count === 1 ? 'review' : 'reviews'})
      </span>
    </span>
  )
}

function Stars({ stars }: { stars: number }) {
  return (
    <span className="stars" role="img" aria-label={`${stars} of 5 stars`}>
      <span className="star">{'★'.repeat(stars)}</span>
      <span className="star-empty">{'★'.repeat(5 - stars)}</span>
    </span>
  )
}

export function ReviewList({ restaurantId }: { restaurantId: number }) {
  const [reviews, setReviews] = useState<Review[]>([])
  useEffect(() => {
    const controller = new AbortController()
    api.getReviews(restaurantId, controller.signal).then(setReviews).catch(() => {})
    return () => controller.abort()
  }, [restaurantId])

  if (reviews.length === 0) return null
  return (
    <section className="review-list">
      <h2>What others say</h2>
      <ul role="list">
        {reviews.map((review) => (
          <li key={review.at} className="card review">
            <div className="review-top">
              <Stars stars={review.stars} />
              <time className="muted small" dateTime={review.at}>{formatDate(review.at)}</time>
            </div>
            {review.comment && <p>{review.comment}</p>}
          </li>
        ))}
      </ul>
    </section>
  )
}

/** For an order that has arrived: the form, or what I have already said. */
export function MyReview({ orderId, restaurantName }: { orderId: number; restaurantName: string }) {
  const [review, setReview] = useState<Review | null>(null)
  const [state, setState] = useState<'loading' | 'failed' | 'open' | 'sending' | 'done'>('loading')
  const [attempt, setAttempt] = useState(0)
  const [stars, setStars] = useState(0)
  const [comment, setComment] = useState('')
  const [error, setError] = useState<string | null>(null)
  const id = useId()

  useEffect(() => {
    const controller = new AbortController()
    api
      .getMyReview(orderId, controller.signal)
      .then((mine) => {
        setReview(mine)
        setState('done')
      })
      .catch((err) => {
        if (controller.signal.aborted) return
        setState(err instanceof ApiError && err.status === 404 ? 'open' : 'failed')
      })
    return () => controller.abort()
  }, [orderId, attempt])

  const send = async (event: FormEvent) => {
    event.preventDefault()
    if (stars === 0) {
      setError('Choose a number of stars first.')
      return
    }
    setState('sending')
    setError(null)
    try {
      setReview(await api.createReview({ orderId, stars, comment }))
      setState('done')
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not send your review.')
      setState('open')
    }
  }

  if (state === 'loading') return null
  if (state === 'failed') {
    return <ErrorView message="Could not load your review." onRetry={() => setAttempt((n) => n + 1)} />
  }
  if (review) {
    return (
      <section className="card review" aria-label="Your review">
        <h2>Thank you for your review</h2>
        <Stars stars={review.stars} />
        {review.comment && <p>{review.comment}</p>}
      </section>
    )
  }
  return (
    <section className="card review" aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`}>How was {restaurantName}?</h2>
      {error && <InlineAlert message={error} />}
      <form className="stack-form" onSubmit={send}>
        <fieldset className="star-choice" disabled={state === 'sending'}>
          <legend className="visually-hidden">Stars</legend>
          <div className="star-row">
            {STARS.map((value) => (
              <label key={value} className={value <= stars ? 'star' : 'star-empty'}>
                <input
                  type="radio"
                  name={`${id}-stars`}
                  className="star-input"
                  checked={stars === value}
                  onChange={() => setStars(value)}
                />
                <span aria-hidden="true">★</span>
                <span className="visually-hidden">{`${value} ${value === 1 ? 'star' : 'stars'}, ${MEANING[value]}`}</span>
              </label>
            ))}
            <span className="muted small" aria-hidden="true">{MEANING[stars]}</span>
          </div>
        </fieldset>
        <div className="field">
          <label htmlFor={`${id}-comment`}>Do you want to say more? (optional)</label>
          <textarea
            id={`${id}-comment`}
            rows={3}
            maxLength={500}
            value={comment}
            disabled={state === 'sending'}
            onChange={(e) => setComment(e.target.value)}
          />
          <p className="muted small">Everybody can read it, but your name is not shown.</p>
        </div>
        <button type="submit" className="btn btn-primary" disabled={state === 'sending'}>
          {state === 'sending' ? 'Sending…' : 'Send review'}
        </button>
      </form>
    </section>
  )
}
