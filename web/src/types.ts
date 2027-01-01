export type Role = 'consumer' | 'restaurant' | 'courier' | 'admin'

export type Me = {
  name: string
  roles: Role[]
}

export type Address = {
  street1: string
  street2?: string | null
  city: string
  state?: string | null
  zip: string
}

export type MenuItem = {
  id: string
  name: string
  price: number
}

export type Restaurant = {
  id: number
  name: string
  address: Address
}

export type RestaurantWithMenu = Restaurant & {
  menu: MenuItem[]
}

export type Consumer = {
  id: number
  firstName: string
  lastName: string
  orderLimit: number
}

export type OrderState =
  | 'AWAITING_PAYMENT'
  | 'PAYMENT_DECLINED'
  | 'PLACED'
  | 'ACCEPTED'
  | 'PREPARING'
  | 'READY'
  | 'CANCELLED'

export type OrderLine = {
  menuItemId: string
  name: string
  price: number
  quantity: number
}

export type Order = {
  id: number
  consumerId: number
  restaurantId: number
  restaurantName: string
  state: OrderState
  deliveryAddress: Address
  lines: OrderLine[]
  total: number
  placedAt: string
  readyBy: string | null
}

export type Step =
  | 'RECEIVED'
  | 'CONFIRMATION_NEEDED'
  | 'PAID'
  | 'PAYMENT_DECLINED'
  | 'ACCEPTED'
  | 'COURIER_FOUND'
  | 'PREPARING'
  | 'READY'
  | 'ON_THE_WAY'
  | 'DELIVERED'
  | 'CANCELLED'
  | 'NOTHING_PAID'
  | 'MONEY_BACK'
  | 'MONEY_NOT_BACK'

export type TrackingStep = {
  step: Step
  detail: string | null
  at: string
}

export type Tracking = {
  orderId: number
  finished: boolean
  steps: TrackingStep[]
}

export type Payment = {
  reference: number
  state: string
  amount: number
  confirmationUrl: string | null
}

export type CourierState = 'OFF_DUTY' | 'FREE' | 'BUSY'

export type Courier = {
  id: number
  firstName: string
  lastName: string
  state: CourierState
}

export type DeliveryState = 'ASSIGNED' | 'PICKED_UP' | 'DELIVERED' | 'CANCELLED'

export type Delivery = {
  orderId: number
  state: DeliveryState
  courierId: number
  restaurantName: string
  pickupAddress: Address
  deliveryAddress: Address
  readyBy: string
  foodReady: boolean
}

/** Without a name, because everybody can read it. */
export type Review = {
  stars: number
  comment: string | null
  at: string
}

export type Rating = {
  restaurantId: number
  average: number
  count: number
}

export type ReportNumbers = {
  orders: number
  delivered: number
  cancelled: number
  declined: number
  revenue: number
  averageMinutes: number | null
}

export type DayReport = {
  day: string
  numbers: ReportNumbers
}

export type RestaurantReport = {
  restaurantId: number
  name: string
  numbers: ReportNumbers
}

export type WaitsFor = 'PAYMENT' | 'RESTAURANT' | 'KITCHEN' | 'COURIER' | 'DELIVERY'

export type OpenOrder = {
  orderId: number
  restaurantName: string
  total: number
  receivedAt: string
  waitsFor: WaitsFor
  since: string
  readyBy: string | null
  courierFound: boolean
  late: boolean
}

export type RefusedRefund = {
  orderId: number
  restaurantName: string
  total: number
  refusedAt: string
}

export type StuckEvent = {
  event: string
  listener: string
  since: string
  attempts: number
}

export type ProblemsReport = {
  refusedRefunds: RefusedRefund[]
  stuckEvents: StuckEvent[]
}

export type CardToken =
  | 'pm_card_visa'
  | 'pm_card_visa_chargeDeclined'
  | 'pm_card_threeDSecure2Required'

export type ProblemDetail = {
  title?: string
  status?: number
  detail?: string
}

/** Where a restaurant gets its statements, null for no mails. */
export type Contact = {
  email: string | null
  /** Only then statements go there. */
  confirmed: boolean
}

export type StatementMail = {
  id: string
  restaurantId: number
  restaurantName: string
  month: string
  zone: string
  recipient: string | null
  state: 'WAITING' | 'SENT' | 'REFUSED' | 'NO_ADDRESS'
  createdAt: string
  sentAt: string | null
  problem: string | null
}

export type CourierNumbers = {
  courierId: number
  name: string
  delivered: number
  foodWaitedMinutes: number | null
  onTheWayMinutes: number | null
}
