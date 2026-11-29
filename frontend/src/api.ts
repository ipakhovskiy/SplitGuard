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

export const statusLabels: Record<Experiment['status'], string> = {
  DRAFT: 'Черновик',
  IN_REVIEW: 'На согласовании',
  RUNNING: 'Идёт',
  COMPLETED: 'Завершён',
}

export interface PlanParameters {
  purchaseWindowHours: number | null
  trafficBPct: number
  baselinePct: number | null
  mdePp: number | null
  alphaPct: number | null
  powerPct: number | null
}

export interface SampleSize {
  targetNA: number | null
  targetNB: number | null
}

export type ReviewCommand = 'submit' | 'return' | 'approve'

export interface ReviewEntry {
  id: number
  action: 'SUBMITTED' | 'RETURNED' | 'APPROVED'
  actor: string
  actedAt: string
  comment: string | null
}

export interface ExperimentPlan extends Experiment, PlanParameters, SampleSize {
  authorId: number
  hypothesis: string | null
  variantA: string | null
  variantB: string | null
  reviewHistory: ReviewEntry[]
}

export type DraftFields = Pick<ExperimentPlan, 'experimentKey' | 'title' | 'hypothesis' | 'variantA' | 'variantB'> & PlanParameters

interface CsrfToken {
  headerName: string
  token: string
}

export const connectionError = 'Не удалось подключиться к серверу'

export class ApiError extends Error {
  constructor(readonly status: number, detail: string) {
    super(detail)
  }
}

async function readJson<T>(response: Response): Promise<T | null> {
  if (response.status === 401) return null
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    const detail = typeof problem?.detail === 'string' ? problem.detail : `Ошибка запроса (${response.status})`
    throw new ApiError(response.status, detail)
  }
  return response.json()
}

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T | null> {
  const response = await fetch(path, { signal, credentials: 'same-origin' })
  return readJson<T>(response)
}

export function currentEmployee(signal: AbortSignal) {
  return getJson<Employee>('/api/auth/me', signal)
}

export function experiments(signal: AbortSignal) {
  return getJson<Experiment[]>('/api/experiments', signal)
}

export function experimentPlan(id: string, signal?: AbortSignal) {
  return getJson<ExperimentPlan>(`/api/experiments/${id}`, signal)
}

export function sampleSize(query: string, signal: AbortSignal) {
  return getJson<SampleSize>(`/api/experiments/sample-size?${query}`, signal)
}

async function sessionRequest(path: string, init: RequestInit) {
  // Spring rotates the token after login and logout. Obtain it for the current session.
  const tokenResponse = await fetch('/api/auth/csrf', { credentials: 'same-origin' })
  if (!tokenResponse.ok) return tokenResponse
  const csrf: CsrfToken = await tokenResponse.json()
  const headers = new Headers(init.headers)
  headers.set(csrf.headerName, csrf.token)
  return fetch(path, {
    ...init,
    credentials: 'same-origin',
    headers,
  })
}

function writePlan(path: string, method: 'POST' | 'PATCH', fields: Partial<DraftFields>) {
  return sessionRequest(path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(fields),
  }).then(readJson<ExperimentPlan>)
}

export function createDraft(fields: DraftFields) {
  return writePlan('/api/experiments', 'POST', fields)
}

export function updateDraft(id: number, changes: Partial<DraftFields>) {
  return writePlan(`/api/experiments/${id}`, 'PATCH', changes)
}

export function reviewPlan(plan: ExperimentPlan, command: ReviewCommand, comment?: string) {
  const latest = plan.reviewHistory[0]?.id ?? 0
  return sessionRequest(`/api/experiments/${plan.id}/${command}?expectedReviewId=${latest}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: command === 'return' ? JSON.stringify({ comment }) : undefined,
  }).then(readJson<ExperimentPlan>)
}

export async function login(username: string, password: string): Promise<boolean> {
  const response = await sessionRequest('/api/auth/login', { method: 'POST', body: new URLSearchParams({ username, password }) })
  if (response.status === 401) return false
  if (response.status !== 204) throw new Error(connectionError)
  return true
}

export async function logout() {
  const response = await sessionRequest('/api/auth/logout', { method: 'POST' })
  if (response.status !== 204 && response.status !== 401) throw new Error(connectionError)
}
