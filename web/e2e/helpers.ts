import { expect, type Browser, type BrowserContext, type Page } from '@playwright/test'

export type Person = 'alice' | 'rita' | 'carl' | 'amy'

export type Session = {
  context: BrowserContext
  page: Page
}

export type MailMessage = {
  ID: string
  Subject: string
  Text: string
  HTML: string
  To: { Address: string }[]
  Attachments?: { FileName: string; ContentType: string }[]
}

const mailboxBaseUrl = process.env.E2E_MAILBOX_URL ?? 'http://localhost:8096'

let sequence = 0

export function uniqueName(prefix: string): string {
  sequence += 1
  return `${prefix} ${Date.now().toString(36)}-${sequence}`
}

export async function openAs(
  browser: Browser,
  person: Person,
  options?: Parameters<Browser['newContext']>[0],
): Promise<Session> {
  const context = await browser.newContext(options)
  const page = await context.newPage()

  await page.goto('/')
  await page.getByRole('link', { name: 'Log in' }).first().click()
  await page.getByRole('heading', { name: 'Who are you?' }).waitFor()
  await page.getByRole('link', { name: person, exact: true }).click()
  await page.getByRole('button', { name: 'Log out' }).waitFor()

  if (person === 'alice') {
    const setupHeading = page.getByRole('heading', { name: 'What is your name?' })
    const restaurantsHeading = page.getByRole('heading', { level: 1, name: 'Restaurants' })
    await setupHeading.or(restaurantsHeading).waitFor()
    if (await setupHeading.isVisible()) {
      await page.getByLabel(/First name/i).fill('Alice')
      await page.getByLabel(/Last name/i).fill('Ng')
      await page.getByRole('button', { name: 'Continue' }).click()
      await restaurantsHeading.waitFor()
    }
  } else if (person === 'carl') {
    const setupHeading = page.getByRole('heading', { name: 'Set up your courier profile' })
    const shiftButton = page
      .getByRole('button', { name: 'Start work' })
      .or(page.getByRole('button', { name: 'Stop work' }))
    await setupHeading.or(shiftButton).waitFor()
    if (await setupHeading.isVisible()) {
      await page.getByLabel(/First name/i).fill('Carl')
      await page.getByLabel(/Last name/i).fill('Li')
      await page.getByRole('button', { name: 'Save name' }).click()
      await shiftButton.waitFor()
    }
  } else if (person === 'rita') {
    const firstForm = page.getByRole('heading', { name: 'Open your first restaurant' })
    const addButton = page.getByRole('button', { name: 'Open another restaurant' })
    await firstForm.or(addButton).waitFor()
  }

  return { context, page }
}

export async function openRestaurant(
  page: Page,
  name: string,
  dishName: string,
  price: string,
): Promise<void> {
  const addAnother = page.getByRole('button', { name: 'Open another restaurant' })
  if (await addAnother.isVisible()) {
    await addAnother.click()
  }

  await page.getByLabel(/Restaurant name/i).fill(name)
  await page.getByLabel(/Street address/i).fill('12 Market Street')
  await page.getByLabel(/City/i).fill('Boston')
  await page.getByLabel(/ZIP code/i).fill('02110')
  await page.getByLabel(/Dish name/i).fill(dishName)
  await page.getByLabel(/Price \(USD\)/i).fill(price)
  await page.getByRole('button', { name: 'Open restaurant' }).click()

  await expect(page.getByRole('heading', { level: 1, name: 'Kitchen' })).toBeVisible()
  await expect(page.getByText(name).first()).toBeVisible()
}

export async function placeOrder(
  page: Page,
  restaurantName: string,
  dishName: string,
  options?: {
    cardLabel?: RegExp
    onStep?: (step: string) => Promise<void>
  },
): Promise<number> {
  const restaurantsLink = page.getByRole('link', { name: 'Restaurants', exact: true })
  if (await restaurantsLink.isVisible()) {
    await restaurantsLink.click()
  }
  await expect(page.getByRole('heading', { level: 1, name: 'Restaurants' })).toBeVisible()
  await options?.onStep?.('restaurants')

  const card = page
    .getByRole('listitem')
    .filter({ has: page.getByRole('heading', { name: restaurantName, exact: true }) })
  await expect(card).toBeVisible()
  await card.getByRole('link', { name: 'See menu' }).click()

  await expect(page.getByRole('heading', { level: 1, name: restaurantName })).toBeVisible()
  await page.getByRole('button', { name: `Add ${dishName}` }).click()
  await page.getByLabel(/Street address/i).fill('45 Oak Avenue')
  await page.getByLabel(/City/i).fill('Boston')
  await page.getByLabel(/ZIP code/i).fill('02114')

  if (options?.cardLabel) {
    await page.getByLabel(options.cardLabel).click()
  }
  await options?.onStep?.('checkout')

  await page.getByRole('button', { name: /Order and pay/i }).click()
  await expect(page).toHaveURL(/#\/orders\/\d+$/)
  await options?.onStep?.('order')

  const match = /#\/orders\/(\d+)$/.exec(page.url())
  if (!match) {
    throw new Error(`Expected order URL, got: ${page.url()}`)
  }
  return Number(match[1])
}

export async function ensureCourierOnDuty(page: Page): Promise<void> {
  const startButton = page.getByRole('button', { name: 'Start work' })
  if (await startButton.isVisible()) {
    await startButton.click()
  }
  await expect(page.getByRole('button', { name: 'Stop work' })).toBeVisible()
}

/** Finishes any earlier ready delivery in the queue so carl can pick up orderId. */
export async function claimDeliveryForOrder(carlPage: Page, orderId: number): Promise<void> {
  const targetTag = `Order #${orderId}`
  const delivery = carlPage.getByRole('region', { name: 'Current delivery' })
  await expect(delivery).toBeVisible()

  for (let attempt = 0; attempt < 10; attempt += 1) {
    const text = (await delivery.textContent()) ?? ''
    if (text.includes(targetTag)) return

    const pickedUp = delivery.getByRole('button', { name: 'Picked up' })
    const delivered = delivery.getByRole('button', { name: 'Delivered' })
    if (await pickedUp.isVisible()) {
      await expect(pickedUp).toBeEnabled()
      await pickedUp.click()
      await expect(delivered).toBeVisible()
      await delivered.click()
    } else if (await delivered.isVisible()) {
      await delivered.click()
    } else {
      break
    }

    await expect(delivery).not.toContainText(
      /Order #\d+/.exec(text)?.[0] ?? 'Order #0',
    )
  }

  await expect(delivery).toContainText(targetTag)
}

export async function waitForLatestMail(
  recipient: string,
  previousId?: string,
): Promise<MailMessage> {
  let latest: MailMessage | null = null

  await expect
    .poll(
      async () => {
        const res = await fetch(`${mailboxBaseUrl}/api/v1/message/latest`)
        if (!res.ok) return false
        const msg = (await res.json()) as MailMessage
        const matchesRecipient = msg.To?.some(
          (entry) => entry.Address.toLowerCase() === recipient.toLowerCase(),
        )
        if (!matchesRecipient) return false
        if (previousId && msg.ID === previousId) return false
        latest = msg
        return true
      },
      {
        message: `Waiting for mail to ${recipient}`,
        timeout: 20_000,
        intervals: [300, 500, 1_000],
      },
    )
    .toBe(true)

  return latest!
}

export async function expectFitsScreenWidth(page: Page, screenName: string): Promise<void> {
  const sizes = await page.evaluate(() => ({
    scrollWidth: document.documentElement.scrollWidth,
    clientWidth: document.documentElement.clientWidth,
  }))
  expect(
    sizes.scrollWidth,
    `${screenName} is wider than the screen (${sizes.scrollWidth}px > ${sizes.clientWidth}px)`,
  ).toBeLessThanOrEqual(sizes.clientWidth)
}
