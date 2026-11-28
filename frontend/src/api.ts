export interface Employee {
  login: string
  role: 'PM' | 'ANALYST'
}

export interface Experiment {
  id: number
  experimentKey: string
  title: string
  status: 'DRAFT' | 'IN_REVIEW' | 'RUNNING' | 'COMPLETED'
}

interface CsrfToken {
  headerName: string
  token: string
}

export const connectionError = 'Не удалось подключиться к серверу'

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T | null> {
  const response = await fetch(path, { signal, credentials: 'same-origin' })
  if (response.status === 401) return null
  if (!response.ok) throw new Error(connectionError)
  return response.json()
}

export function currentEmployee(signal: AbortSignal) {
  return getJson<Employee>('/api/auth/me', signal)
}

export function experiments(signal: AbortSignal) {
  return getJson<Experiment[]>('/api/experiments', signal)
}

async function sessionPost(path: string, body?: URLSearchParams) {
  // Spring rotates the token after login and logout. Obtain it for the current session.
  const csrf = await getJson<CsrfToken>('/api/auth/csrf')
  if (!csrf) throw new Error(connectionError)
  return fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { [csrf.headerName]: csrf.token },
    body,
  })
}

export async function login(username: string, password: string): Promise<boolean> {
  const response = await sessionPost('/api/auth/login', new URLSearchParams({ username, password }))
  if (response.status === 401) return false
  if (response.status !== 204) throw new Error(connectionError)
  return true
}

export async function logout() {
  const response = await sessionPost('/api/auth/logout')
  if (response.status !== 204 && response.status !== 401) throw new Error(connectionError)
}
