import { expect, test } from '@playwright/test'
import {
  claimDeliveryForOrder,
  ensureCourierOnDuty,
  expectFitsScreenWidth,
  openAs,
  openRestaurant,
  placeOrder,
  uniqueName,
  waitForLatestMail,
} from './helpers'

test('1. The way of an order: live updates without reload, then review', async ({ browser }) => {
  const restaurantName = uniqueName('Pasta House')
  const reviewText = `Warm and fresh ${Date.now().toString(36)}`

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Penne', '14.00')

  const alice = await openAs(browser, 'alice')
  const carl = await openAs(browser, 'carl')
  const visitor = await browser.newContext()

  try {
    await ensureCourierOnDuty(carl.page)

    const orderId = await placeOrder(alice.page, restaurantName, 'Penne')
    const orderTag = `Order #${orderId}`

    await expect(alice.page.getByText('Payment confirmed').first()).toBeVisible()

    const newCol = rita.page.getByRole('region', { name: 'New orders' })
    const newCard = newCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(newCard).toBeVisible()
    await newCard.getByRole('button', { name: 'Accept' }).click()

    await expect(alice.page.getByText('Restaurant accepted').first()).toBeVisible()

    const acceptedCol = rita.page.getByRole('region', { name: 'Accepted orders' })
    const acceptedCard = acceptedCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(acceptedCard).toBeVisible()
    await acceptedCard.getByRole('button', { name: 'Start cooking' }).click()

    await expect(alice.page.getByText('Kitchen is cooking').first()).toBeVisible()

    const kitchenCol = rita.page.getByRole('region', { name: 'Orders in the kitchen' })
    const cookingCard = kitchenCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(cookingCard).toBeVisible()
    await cookingCard.getByRole('button', { name: 'Food is ready' }).click()

    await expect(alice.page.getByText('Food is ready').first()).toBeVisible()

    await claimDeliveryForOrder(carl.page, orderId)
    const delivery = carl.page.getByRole('region', { name: 'Current delivery' })
    const pickedUpButton = delivery.getByRole('button', { name: 'Picked up' })
    await expect(pickedUpButton).toBeEnabled()
    await pickedUpButton.click()

    await expect(alice.page.getByRole('heading', { level: 1, name: 'On the way' })).toBeVisible()

    const deliveredButton = delivery.getByRole('button', { name: 'Delivered' })
    await expect(deliveredButton).toBeVisible()
    await deliveredButton.click()

    await expect(alice.page.getByRole('heading', { level: 1, name: 'Delivered' })).toBeVisible()

    await expect(
      alice.page.getByRole('heading', { name: `How was ${restaurantName}?` }),
    ).toBeVisible()
    const fiveStars = alice.page.getByRole('radio', { name: /5 stars/ })
    await fiveStars.locator('..').click()
    await expect(fiveStars).toBeChecked()
    await alice.page.getByLabel(/Do you want to say more/i).fill(reviewText)
    await alice.page.getByRole('button', { name: 'Send review' }).click()
    await expect(
      alice.page.getByRole('heading', { name: 'Thank you for your review' }),
    ).toBeVisible()

    const guestPage = await visitor.newPage()
    await guestPage.goto('/')
    const card = guestPage
      .getByRole('listitem')
      .filter({ has: guestPage.getByRole('heading', { name: restaurantName, exact: true }) })
    await expect(card).toBeVisible()
    await card.getByRole('link', { name: 'See menu' }).click()

    await expect(guestPage.getByRole('heading', { name: 'What others say' })).toBeVisible()
    await expect(guestPage.getByText(reviewText)).toBeVisible()
  } finally {
    await visitor.close()
    await carl.context.close()
    await alice.context.close()
    await rita.context.close()
  }
})

test('2. The bank asks: 3-D Secure yes pays, no declines', async ({ browser }) => {
  const restaurantName = uniqueName('Bank Bistro')

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Risotto', '16.00')
  const alice = await openAs(browser, 'alice')

  try {
    await placeOrder(alice.page, restaurantName, 'Risotto', { cardLabel: /3-D Secure/i })
    const bankLink = alice.page.getByRole('link', { name: 'Go to my bank' })
    await expect(bankLink).toBeVisible()
    await bankLink.click()

    await expect(alice.page.getByRole('heading', { name: 'Fake bank' })).toBeVisible()
    await alice.page.getByRole('link', { name: 'Yes, it is me' }).click()
    await expect(alice.page.getByText('Payment confirmed').first()).toBeVisible()

    await placeOrder(alice.page, restaurantName, 'Risotto', { cardLabel: /3-D Secure/i })
    const secondBankLink = alice.page.getByRole('link', { name: 'Go to my bank' })
    await expect(secondBankLink).toBeVisible()
    await secondBankLink.click()

    await expect(alice.page.getByRole('heading', { name: 'Fake bank' })).toBeVisible()
    await alice.page.getByRole('link', { name: 'No', exact: true }).click()
    await expect(
      alice.page.getByRole('heading', { level: 1, name: 'Payment declined' }),
    ).toBeVisible()
  } finally {
    await alice.context.close()
    await rita.context.close()
  }
})

test('3. The card is refused: alice sees it and rita never sees the order', async ({ browser }) => {
  const restaurantName = uniqueName('Decline Diner')

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Burger', '13.00')
  const alice = await openAs(browser, 'alice')

  try {
    const orderId = await placeOrder(alice.page, restaurantName, 'Burger', {
      cardLabel: /Card that the bank declines/i,
    })

    await expect(
      alice.page.getByRole('heading', { level: 1, name: 'Payment declined' }),
    ).toBeVisible()
    await expect(
      alice.page.getByText('Your bank declined this card, so nothing was charged.'),
    ).toBeVisible()

    await rita.page.reload()
    await expect(rita.page.getByRole('heading', { level: 1, name: 'Kitchen' })).toBeVisible()
    await expect(rita.page.getByRole('button', { name: 'Open another restaurant' })).toBeVisible()
    const picker = rita.page.getByLabel('Restaurant')
    if (await picker.isVisible()) {
      await picker.selectOption({ label: restaurantName })
    }
    await expect(rita.page.locator('#main-heading + p')).toContainText(restaurantName)
    await expect(rita.page.getByText('No active kitchen orders')).toBeVisible()
    await expect(rita.page.getByText(`Order #${orderId}`)).toHaveCount(0)
  } finally {
    await alice.context.close()
    await rita.context.close()
  }
})

test('4. Cancel: alice cancels before rita accepts and gets a refund', async ({ browser }) => {
  const restaurantName = uniqueName('Cancel Cafe')

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Salad', '11.00')
  const alice = await openAs(browser, 'alice')

  try {
    await placeOrder(alice.page, restaurantName, 'Salad')
    await expect(alice.page.getByText('Payment confirmed').first()).toBeVisible()

    await alice.page.getByRole('button', { name: 'Cancel order' }).click()
    await expect(alice.page.getByRole('heading', { name: 'Cancel this order?' })).toBeVisible()
    await alice.page.getByRole('button', { name: 'Yes, cancel order' }).click()

    await expect(alice.page.getByText('Order cancelled').first()).toBeVisible()
    await expect(alice.page.getByText('Refund sent').first()).toBeVisible()
  } finally {
    await alice.context.close()
    await rita.context.close()
  }
})

test('5. Mail address: save, wrong code, confirm from mailbox, and send statement', async ({
  browser,
}) => {
  const restaurantName = uniqueName('Mail Kitchen')
  const email = `rita-${Date.now().toString(36)}@example.test`

  const rita = await openAs(browser, 'rita')

  try {
    await openRestaurant(rita.page, restaurantName, 'Soup', '9.00')
    await rita.page.getByRole('link', { name: 'Menu' }).click()

    const statement = rita.page.getByRole('region', { name: 'Monthly statement' })
    await expect(statement).toBeVisible()

    const emailField = statement.getByLabel('Send it every month to')
    await emailField.fill(email)
    await statement.getByRole('button', { name: 'Save' }).click()
    await expect(statement.getByText(`We have sent a code to ${email}.`)).toBeVisible()

    const codeMail = await waitForLatestMail(email)
    const codeMatch = /\b(\d{8})\b/.exec(codeMail.Text || codeMail.HTML)
    expect(codeMatch, 'Confirmation mail must contain an 8-digit code').not.toBeNull()
    const realCode = codeMatch![1]
    const wrongCode = realCode === '00000000' ? '11111111' : '00000000'

    const codeField = statement.getByLabel('The code from the mail')
    await codeField.fill(wrongCode)
    await statement.getByRole('button', { name: 'Confirm' }).click()
    await expect(statement.getByRole('alert')).toBeVisible()

    await codeField.fill(realCode)
    await statement.getByRole('button', { name: 'Confirm' }).click()
    await expect(
      statement.getByText(`We send the statement of each month to ${email}.`),
    ).toBeVisible()

    await statement.getByRole('button', { name: 'Send by mail' }).click()
    await expect(statement.getByText(new RegExp(`is on its way to ${email}`))).toBeVisible()

    const statementMail = await waitForLatestMail(email, codeMail.ID)
    expect(statementMail.Subject.toLowerCase()).toContain('statement')
  } finally {
    await rita.context.close()
  }
})

test('6. Rights: alice has no kitchen or office link, guest can browse but not order', async ({
  browser,
}) => {
  const restaurantName = uniqueName('Public Place')

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Taco', '10.00')
  const alice = await openAs(browser, 'alice')
  const guest = await browser.newContext()

  try {
    await expect(alice.page.getByRole('link', { name: 'Restaurants' })).toBeVisible()
    await expect(alice.page.getByRole('link', { name: 'Orders' })).toBeVisible()
    await expect(alice.page.getByRole('link', { name: 'Kitchen' })).toHaveCount(0)
    await expect(alice.page.getByRole('link', { name: 'Office' })).toHaveCount(0)

    await alice.page.goto('/#/office')
    await expect(alice.page.getByRole('heading', { level: 1, name: 'Restaurants' })).toBeVisible()

    const guestPage = await guest.newPage()
    await guestPage.goto('/')
    const card = guestPage
      .getByRole('listitem')
      .filter({ has: guestPage.getByRole('heading', { name: restaurantName, exact: true }) })
    await expect(card).toBeVisible()
    await card.getByRole('link', { name: 'See menu' }).click()

    await expect(guestPage.getByRole('heading', { level: 1, name: restaurantName })).toBeVisible()
    await expect(guestPage.getByText('Taco')).toBeVisible()
    await expect(guestPage.getByText('$10.00')).toBeVisible()
    await expect(guestPage.getByRole('button', { name: 'Add Taco' })).toHaveCount(0)
    await expect(guestPage.getByRole('button', { name: /Order and pay/i })).toHaveCount(0)
  } finally {
    await guest.close()
    await alice.context.close()
    await rita.context.close()
  }
})

test('7. On a phone: full order flow for alice at 390 x 844 without overflow', async ({
  browser,
}) => {
  const restaurantName = uniqueName('Mobile Meals')
  const reviewText = `Great on phone ${Date.now().toString(36)}`

  const rita = await openAs(browser, 'rita')
  await openRestaurant(rita.page, restaurantName, 'Ramen', '15.00')
  const alice = await openAs(browser, 'alice', { viewport: { width: 390, height: 844 } })
  const carl = await openAs(browser, 'carl')

  try {
    await ensureCourierOnDuty(carl.page)

    const orderId = await placeOrder(alice.page, restaurantName, 'Ramen', {
      onStep: async (step) => {
        await expectFitsScreenWidth(alice.page, step)
      },
    })
    const orderTag = `Order #${orderId}`

    await expect(alice.page.getByText('Payment confirmed').first()).toBeVisible()
    await expectFitsScreenWidth(alice.page, 'live order after payment')

    const newCol = rita.page.getByRole('region', { name: 'New orders' })
    const newCard = newCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(newCard).toBeVisible()
    await newCard.getByRole('button', { name: 'Accept' }).click()
    await expect(alice.page.getByText('Restaurant accepted').first()).toBeVisible()

    const acceptedCol = rita.page.getByRole('region', { name: 'Accepted orders' })
    const acceptedCard = acceptedCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(acceptedCard).toBeVisible()
    await acceptedCard.getByRole('button', { name: 'Start cooking' }).click()
    await expect(alice.page.getByText('Kitchen is cooking').first()).toBeVisible()

    const kitchenCol = rita.page.getByRole('region', { name: 'Orders in the kitchen' })
    const cookingCard = kitchenCol.getByRole('listitem').filter({ hasText: orderTag })
    await expect(cookingCard).toBeVisible()
    await cookingCard.getByRole('button', { name: 'Food is ready' }).click()
    await expect(alice.page.getByText('Food is ready').first()).toBeVisible()

    await claimDeliveryForOrder(carl.page, orderId)
    const delivery = carl.page.getByRole('region', { name: 'Current delivery' })
    const pickedUpButton = delivery.getByRole('button', { name: 'Picked up' })
    await expect(pickedUpButton).toBeEnabled()
    await pickedUpButton.click()
    await expect(alice.page.getByRole('heading', { level: 1, name: 'On the way' })).toBeVisible()

    await delivery.getByRole('button', { name: 'Delivered' }).click()
    await expect(alice.page.getByRole('heading', { level: 1, name: 'Delivered' })).toBeVisible()
    await expectFitsScreenWidth(alice.page, 'delivered order and review form')

    const fourStars = alice.page.getByRole('radio', { name: /4 stars/ })
    await fourStars.locator('..').click()
    await expect(fourStars).toBeChecked()
    await alice.page.getByLabel(/Do you want to say more/i).fill(reviewText)
    await alice.page.getByRole('button', { name: 'Send review' }).click()
    await expect(
      alice.page.getByRole('heading', { name: 'Thank you for your review' }),
    ).toBeVisible()
    await expectFitsScreenWidth(alice.page, 'submitted review')

    await alice.page.getByRole('link', { name: 'Orders', exact: true }).click()
    await expect(alice.page.getByRole('heading', { level: 1, name: 'Your orders' })).toBeVisible()
    await expectFitsScreenWidth(alice.page, 'orders list')
  } finally {
    await carl.context.close()
    await alice.context.close()
    await rita.context.close()
  }
})
