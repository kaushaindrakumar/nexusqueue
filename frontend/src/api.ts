export type Role = 'ADMIN' | 'DEVELOPER' | 'VIEWER'
export type User = { id: string; name: string; email: string; role: Role }
export type Session = { accessToken: string; expiresIn: number; user: User }
export type Page<T> = { items: T[]; total: number; page: number; size: number }
export type Task = {
  id: string; name: string; task_type: string; priority: string; status: string
  created_at: string; updated_at: string; scheduled_at: string; started_at?: string
  completed_at?: string; next_attempt_at: string; attempt_count: number; max_attempts: number
  timeout_seconds: number; replay_count: number; correlation_id: string; error_message?: string
  payload?: unknown; result?: unknown
}
export type Attempt = {
  id: string; attempt_number: number; worker_id: string; status: string
  started_at: string; duration_ms?: number; error_message?: string
}
export type Artifact = { id: string; filename: string; size_bytes: number }
export type Worker = {
  id: string; instance_name: string; status: string; concurrency: number
  last_heartbeat_at: string; active_tasks: number; completed_tasks: number; failed_tasks: number
}
export type Summary = {
  total: number; completed: number; pending: number; running: number; failed: number
  retrying: number; cancelled: number; active_workers: number; average_duration_ms: number
}
export type Throughput = { hour: string; completed: number; failed: number }

export async function request<T>(path: string, token?: string, init?: RequestInit, binary = false): Promise<T> {
  const headers = new Headers(init?.headers)
  if (token) headers.set('Authorization', 'Bearer ' + token)
  if (init?.body) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api/v1' + path, { ...init, headers })
  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    if (response.status === 401 && token) window.dispatchEvent(new Event('nexus-session-expired'))
    throw new Error(body.detail || body.title || 'Request failed (' + response.status + ')')
  }
  if (response.status === 204) return undefined as T
  return binary ? await response.blob() as T : await response.json() as T
}

export const date = (value?: string) => value ? new Date(value).toLocaleString() : '—'
export const label = (value: string) => value.toLowerCase().replaceAll('_', ' ').replace(/^./, letter => letter.toUpperCase())
export const types = ['CHECKSUM', 'CSV', 'REPORT', 'DEMO_FAILURE']
export const statuses = ['PENDING', 'SCHEDULED', 'QUEUED', 'RUNNING', 'RETRYING', 'COMPLETED', 'FAILED', 'CANCELLED', 'DEAD_LETTERED']
export const examples: Record<string, object> = {
  CHECKSUM: { content: 'NexusQueue' },
  CSV: { csv: 'name,amount\nHardware,42\nSoftware,120\nServices,' },
  REPORT: { data: [{ item: 'Queue processing', count: 12 }] },
  DEMO_FAILURE: { failures: 1 },
}
