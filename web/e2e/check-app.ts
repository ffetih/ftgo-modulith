const baseURL = process.env.E2E_BASE_URL ?? 'http://localhost:8094'

/** Checks that FTGO is already running before any browser starts. */
export default async function checkApp(): Promise<void> {
  const healthUrl = `${baseURL.replace(/\/$/, '')}/actuator/health/readiness`
  try {
    const response = await fetch(healthUrl, { signal: AbortSignal.timeout(3_000) })
    if (response.ok) return
  } catch {
    // Handled below with one clear line.
  }

  console.error(
    `FTGO is not running at ${baseURL}. Start it first with "mvn spring-boot:test-run".`,
  )
  process.exit(1)
}
