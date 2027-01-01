import type { Address, OrderState, Step } from './types'

const usdFormatter = new Intl.NumberFormat('en-US', {
  style: 'currency',
  currency: 'USD',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})

const timeFormatter = new Intl.DateTimeFormat(undefined, {
  hour: 'numeric',
  minute: '2-digit',
})

const dateTimeFormatter = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
})

export function formatMoney(amount: number): string {
  return usdFormatter.format(amount)
}

export function formatTime(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return timeFormatter.format(date)
}

export function formatDateTime(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return dateTimeFormatter.format(date)
}

const dateFormatter = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short', year: 'numeric' })

export function formatDate(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : dateFormatter.format(date)
}

export function formatAddress(address: Address): string {
  const parts = [address.street1]
  if (address.street2) parts.push(address.street2)
  const cityLine = [address.city, address.state, address.zip].filter(Boolean).join(', ')
  if (cityLine) parts.push(cityLine)
  return parts.join(', ')
}

export const ORDER_STATE_LABEL: Record<OrderState, string> = {
  AWAITING_PAYMENT: 'Awaiting payment',
  PAYMENT_DECLINED: 'Payment declined',
  PLACED: 'Order placed',
  ACCEPTED: 'Accepted',
  PREPARING: 'Preparing',
  READY: 'Ready for pickup',
  CANCELLED: 'Cancelled',
}

export const STEP_LABEL: Record<Step, string> = {
  RECEIVED: 'Order received',
  CONFIRMATION_NEEDED: 'Bank confirmation needed',
  PAID: 'Payment confirmed',
  PAYMENT_DECLINED: 'Payment declined',
  ACCEPTED: 'Restaurant accepted',
  COURIER_FOUND: 'Courier assigned',
  PREPARING: 'Kitchen is cooking',
  READY: 'Food is ready',
  ON_THE_WAY: 'On the way',
  DELIVERED: 'Delivered',
  CANCELLED: 'Order cancelled',
  NOTHING_PAID: 'Nothing was charged',
  MONEY_BACK: 'Refund sent',
  MONEY_NOT_BACK: 'Your refund needs a person. We look into it',
}

export function formatStepDetail(step: Step, detail: string | null): string | null {
  if (!detail) return null
  if (step === 'RECEIVED') return detail
  if (step === 'ACCEPTED') {
    const parsed = new Date(detail)
    if (!Number.isNaN(parsed.getTime())) {
      return `Ready by ${timeFormatter.format(parsed)}`
    }
    return `Ready by ${detail}`
  }
  if (step === 'COURIER_FOUND') return `${detail} will bring your order`
  return detail
}

export function isHttpUrl(url: string | null | undefined): url is string {
  if (!url) return false
  return /^https?:\/\//i.test(url)
}
