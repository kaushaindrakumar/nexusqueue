import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { ReactNode } from 'react'
import { App, Login } from './app'
import { CreateTask, TaskTable, Tasks } from './tasks'

function renderConsole(node: ReactNode, path = '/') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}>{node}</MemoryRouter></QueryClientProvider>)
}
afterEach(() => { cleanup(); vi.unstubAllGlobals() })

describe('NexusQueue console', () => {
  it('requires sign-in before rendering a protected route', () => {
    renderConsole(<App />, '/tasks')
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeTruthy()
    expect(screen.queryByRole('heading', { name: 'Task Explorer' })).toBeNull()
  })

  it('submits login credentials and displays the server error', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ detail: 'Invalid email or password' }), { status: 401 }))
    vi.stubGlobal('fetch', fetch)
    renderConsole(<Login onSession={vi.fn()} />)
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'developer@example.invalid' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'bad-password' } })
    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }))
    expect((await screen.findByRole('alert')).textContent).toContain('Invalid email or password')
    expect(fetch.mock.calls[0][0]).toBe('/api/v1/auth/login')
  })

  it('validates task JSON before sending the request', async () => {
    const fetch = vi.fn()
    vi.stubGlobal('fetch', fetch)
    renderConsole(<CreateTask token="test" />)
    fireEvent.change(screen.getByLabelText('Task name'), { target: { value: 'Invalid payload' } })
    fireEvent.change(screen.getByLabelText('JSON payload'), { target: { value: '[]' } })
    fireEvent.click(screen.getByRole('button', { name: 'Submit task' }))
    expect((await screen.findByRole('alert')).textContent).toContain('Payload must be a JSON object')
    expect(fetch).not.toHaveBeenCalled()
  })

  it('uses server-side status filters', async () => {
    const fetch = vi.fn().mockImplementation(() => Promise.resolve(new Response(JSON.stringify({ items: [], total: 0, size: 25 }))))
    vi.stubGlobal('fetch', fetch)
    renderConsole(<Tasks token="test" canWrite />)
    await screen.findByText('No tasks found')
    fireEvent.change(screen.getByLabelText('Status filter'), { target: { value: 'COMPLETED' } })
    await waitFor(() => expect(fetch.mock.calls.at(-1)?.[0]).toContain('status=COMPLETED'))
  })

  it('renders a meaningful dead-letter empty state', () => {
    renderConsole(<TaskTable tasks={[]} deadLetter />)
    expect(screen.getByText('No dead-lettered tasks')).toBeTruthy()
  })
})
