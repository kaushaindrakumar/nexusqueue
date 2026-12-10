import { test, expect } from '@playwright/test'
import { randomUUID } from 'node:crypto'

const credentials = () => ({
  name: 'Integration Developer',
  email: 'developer-' + randomUUID() + '@example.invalid',
  password: randomUUID(),
})

test('signs in, submits a checksum through the console, and reads the persisted result', async ({ page, request }) => {
  const user = credentials()
  const created = await request.post('/api/v1/auth/register', { data: user })
  expect(created.status()).toBe(201)
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto('/')
  if (process.env.NEXUS_CAPTURE_SCREENSHOTS) {
    await page.screenshot({ path: '../docs/screenshots/sign-in.png', animations: 'disabled' })
  }
  await page.getByLabel('Email').fill(user.email)
  await page.getByLabel('Password').fill(user.password)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Overview' })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Queue metrics' })).toBeVisible()
  await page.getByLabel('Time range').selectOption('6')
  await expect(page.getByLabel('Time range')).toHaveValue('6')
  await page.getByRole('link', { name: 'New task' }).click()
  await page.getByLabel('Task name').fill('End-to-end checksum')
  await page.getByLabel('JSON payload').fill('{"content":"abc"}')
  await page.getByRole('button', { name: 'Submit task' }).click()
  await expect(page.getByRole('heading', { name: 'End-to-end checksum' })).toBeVisible()
  await expect(page.getByText('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')).toBeVisible({ timeout: 30_000 })
  await expect(page.getByRole('heading', { name: 'Attempt history' })).toBeVisible()
  if (process.env.NEXUS_CAPTURE_SCREENSHOTS) {
    await expect(page.getByText('Completed', { exact: true }).first()).toBeVisible()
    await page.screenshot({ path: '../docs/screenshots/task-detail.png', animations: 'disabled', fullPage: true })
  }
  await page.getByRole('link', { name: 'Overview' }).click()
  await expect(page.getByRole('link', { name: 'End-to-end checksum' })).toBeVisible()
  if (process.env.NEXUS_CAPTURE_SCREENSHOTS) {
    await page.screenshot({ path: '../docs/screenshots/overview.png', animations: 'disabled', fullPage: true })
  }
  await page.getByRole('button', { name: 'Toggle color theme' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')
  await page.setViewportSize({ width: 400, height: 850 })
  if (process.env.NEXUS_CAPTURE_SCREENSHOTS) {
    await page.screenshot({ path: '../docs/screenshots/mobile-overview.png', animations: 'disabled', fullPage: true })
  }
  await page.getByRole('button', { name: 'Open navigation' }).click()
  await expect(page.getByRole('navigation')).toBeVisible()
  await page.getByRole('link', { name: 'Task Explorer' }).click()
  await expect(page.getByRole('heading', { name: 'Task Explorer' })).toBeVisible()
  await page.getByLabel('Search tasks').fill('End-to-end checksum')
  await page.getByLabel('Status filter').selectOption('COMPLETED')
  await page.getByLabel('Priority filter').selectOption('NORMAL')
  await page.getByLabel('Task type filter').selectOption('CHECKSUM')
  await page.getByLabel('Sort by creation date').selectOption('true')
  await expect(page.getByRole('link', { name: 'End-to-end checksum' })).toBeVisible()
  await page.getByLabel('Search tasks').fill('No matching task')
  await expect(page.getByText('No tasks found')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Previous' })).toBeDisabled()
  await expect(page.getByRole('button', { name: 'Next' })).toBeDisabled()
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.getByRole('link', { name: 'Dead Letter Queue' }).click()
  await expect(page.getByText('No dead-lettered tasks')).toBeVisible()
  await page.getByRole('link', { name: 'Monitoring' }).click()
  await expect(page.getByRole('heading', { name: 'Failures by handler' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Open Grafana' })).toHaveAttribute('href', /\/d\/nexusqueue/)
  await page.getByRole('link', { name: 'Settings' }).click()
  await expect(page.getByRole('heading', { name: 'Profile' })).toBeVisible()
  await page.getByRole('button', { name: 'Switch to dark theme' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')
  await page.getByRole('link', { name: 'About' }).click()
  await expect(page.getByText(/Kaushaindra Kumar/)).toBeVisible()
  await expect(page.getByRole('link', { name: 'LinkedIn' })).toHaveAttribute('href', /kaushaindra-k-839601236/)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible()
})

test('retries a controlled failure, rejects duplicate submission, and replays a dead letter', async ({ request }) => {
  const created = await request.post('/api/v1/auth/register', { data: credentials() })
  expect(created.status()).toBe(201)
  const { accessToken } = await created.json()
  const headers = { Authorization: 'Bearer ' + accessToken, 'Idempotency-Key': randomUUID() }
  const job = { name: 'Retry demo', type: 'DEMO_FAILURE', payload: { failures: 1, runMillis: 1200 }, priority: 'NORMAL', maxAttempts: 2, timeoutSeconds: 10 }
  const submitted = await request.post('/api/v1/tasks', { data: job, headers })
  expect(submitted.status()).toBe(202)
  const { id } = await submitted.json()
  const duplicate = await request.post('/api/v1/tasks', { data: job, headers })
  expect(await duplicate.json()).toMatchObject({ id })
  const state = async (taskId: string) => {
    const response = await request.get('/api/v1/tasks/' + taskId, { headers })
    expect(response.ok()).toBeTruthy()
    return (await response.json()).status
  }
  await expect.poll(() => state(id), { timeout: 15_000, intervals: [100, 200, 300] }).toBe('RUNNING')
  await expect.poll(() => state(id), { timeout: 10_000, intervals: [200, 500] }).toBe('RETRYING')
  await expect.poll(() => state(id), { timeout: 20_000 }).toBe('COMPLETED')
  const attempts = await request.get('/api/v1/tasks/' + id + '/attempts', { headers })
  expect((await attempts.json()).map((attempt: { status: string }) => attempt.status)).toEqual(['FAILED', 'COMPLETED'])

  const terminal = await request.post('/api/v1/tasks', {
    data: { ...job, maxAttempts: 1, payload: { failures: 1 } },
    headers: { ...headers, 'Idempotency-Key': randomUUID() },
  })
  expect(terminal.status()).toBe(202)
  const dead = (await terminal.json()).id
  await expect.poll(() => state(dead), { timeout: 15_000 }).toBe('DEAD_LETTERED')
  const replay = await request.post('/api/v1/dead-letter/' + dead + '/replay', { headers })
  expect(replay.status()).toBe(204)
  await expect.poll(async () => {
    const history = await request.get('/api/v1/tasks/' + dead + '/attempts', { headers })
    return (await history.json()).length
  }, { timeout: 15_000 }).toBe(2)
})

if (process.env.NEXUS_E2E_ADMIN_PASSWORD) {
  test('administrator views workers, changes an account role and sees its audit record', async ({ page, request }) => {
    const user = credentials()
    user.name = 'Role Audit Candidate'
    expect((await request.post('/api/v1/auth/register', { data: user })).status()).toBe(201)
    await page.goto('/')
    await page.getByLabel('Email').fill(process.env.NEXUS_E2E_ADMIN_EMAIL ?? 'admin@example.invalid')
    await page.getByLabel('Password').fill(process.env.NEXUS_E2E_ADMIN_PASSWORD!)
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    await page.getByRole('link', { name: 'Workers' }).click()
    await expect(page.getByRole('heading', { name: 'Workers' })).toBeVisible()
    await expect(page.getByRole('cell', { name: 'Online', exact: true }).first()).toBeVisible()
    await page.getByRole('link', { name: 'Administration' }).click()
    await expect(page.getByRole('heading', { name: 'Administration' })).toBeVisible()
    const row = page.getByRole('row').filter({ hasText: user.email })
    await row.getByLabel('Role for ' + user.name).selectOption('VIEWER')
    await expect(row.getByLabel('Role for ' + user.name)).toHaveValue('VIEWER')
    await expect(page.getByRole('cell', { name: 'Change role', exact: true }).first()).toBeVisible()
  })
}
test('registers in the console, cancels scheduled work and downloads a finished report', async ({ page }) => {
  const user = credentials()
  await page.goto('/')
  await page.getByRole('button', { name: /Create an account/ }).click()
  await page.getByLabel('Name', { exact: true }).fill(user.name)
  await page.getByLabel('Email').fill(user.email)
  await page.getByLabel('Password').fill(user.password)
  await page.getByRole('button', { name: 'Create account', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Overview' })).toBeVisible()
  const docs = page.getByRole('link', { name: 'API documentation' })
  await expect(docs).toHaveAttribute('href', '/swagger-ui/index.html')
  await page.getByRole('link', { name: 'New task' }).click()
  await page.getByLabel('Task name').fill('Cancel this scheduled checksum')
  const date = new Date(Date.now() + 3_600_000)
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000)
  await page.getByLabel('Execution time (local)').fill(local.toISOString().slice(0, 16))
  await page.getByRole('button', { name: 'Submit task' }).click()
  await page.getByRole('button', { name: 'Cancel task' }).click()
  await expect(page.getByText('Cancelled', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'New task' }).click()
  await page.getByLabel('Task name').fill('Generate a downloadable report')
  await page.getByLabel('Handler').selectOption('REPORT')
  await page.getByRole('button', { name: 'Submit task' }).click()
  const artifact = page.getByRole('button', { name: /report\.json/ })
  await expect(artifact).toBeVisible({ timeout: 30_000 })
  const [download] = await Promise.all([page.waitForEvent('download'), artifact.click()])
  expect(download.suggestedFilename()).toBe('report.json')
})