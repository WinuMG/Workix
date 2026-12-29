/** Where Workix runs, and the account the tests use. All of it comes from environment variables; see README.md. */
export const baseUrl = process.env.E2E_BASE_URL ?? 'https://localhost'

export function account(): { email: string; password: string } {
  const email = process.env.E2E_EMAIL
  const password = process.env.E2E_PASSWORD
  if (!email || !password) {
    throw new Error('Set E2E_EMAIL and E2E_PASSWORD; see frontend/e2e/README.md')
  }
  return { email, password }
}
