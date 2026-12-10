import { useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, ArrowUpRight, Download, Layers3, Plus, Search } from 'lucide-react'
import { date, examples, label, request, statuses, types, type Artifact, type Attempt, type Page, type Task } from './api'
import { Failure, Heading, Loading } from './app'
import { Pager } from './operations'

export function Badge({ value }: { value: string }) {
  return <span className={'badge badge-' + value.toLowerCase()}><i />{label(value)}</span>
}
export function TaskTable({ tasks, deadLetter = false }: { tasks: Task[]; deadLetter?: boolean }) {
  if (!tasks.length) return <div className="empty"><Layers3 size={27} /><strong>{deadLetter ? 'No dead-lettered tasks' : 'No tasks found'}</strong><span>{deadLetter ? 'Exhausted tasks will appear here.' : 'Submit a task or adjust the filters.'}</span></div>
  return <div className="table-scroll"><table><thead><tr><th>Task</th><th>Type</th><th>Priority</th><th>Status</th><th>Attempts</th><th>{deadLetter ? 'Failed at' : 'Created'}</th>{deadLetter && <th>Failure reason</th>}</tr></thead>
    <tbody>{tasks.map(task => <tr key={task.id}><td><Link className="table-link" to={'/tasks/' + task.id}>{task.name}<ArrowUpRight size={13} /></Link><small className="mono table-subtitle">{task.id.slice(0, 8)}</small></td>
      <td>{label(task.task_type)}</td><td>{label(task.priority)}</td><td><Badge value={task.status} /></td><td>{task.attempt_count}</td>
      <td>{date(deadLetter ? task.completed_at : task.created_at)}</td>{deadLetter && <td>{task.error_message || '—'}</td>}</tr>)}</tbody></table></div>
}

export function Tasks({ token, canWrite, deadLetter = false }: { token: string; canWrite: boolean; deadLetter?: boolean }) {
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('')
  const [priority, setPriority] = useState('')
  const [type, setType] = useState('')
  const [ascending, setAscending] = useState(false)
  const [page, setPage] = useState(0)
  const params = new URLSearchParams({ search, page: String(page), ascending: String(ascending) })
  if (status) params.set('status', status)
  if (priority) params.set('priority', priority)
  if (type) params.set('type', type)
  const path = deadLetter ? '/dead-letter?page=' + page : '/tasks?' + params
  const query = useQuery({ queryKey: ['tasks', path], queryFn: () => request<Page<Task>>(path, token), refetchInterval: 4000 })
  return <>
    <div className="section-head"><Heading title={deadLetter ? 'Dead Letter Queue' : 'Task Explorer'} description={deadLetter ? 'Inspect tasks that exhausted their attempts and request controlled replay.' : 'Find, schedule, and manage background tasks.'} />
      {!deadLetter && canWrite && <Link className="button primary" to="/tasks/new"><Plus size={17} />Create task</Link>}
    </div>
    <section className="panel">
      {!deadLetter && <div className="filters">
        <label className="search"><Search size={17} /><input aria-label="Search tasks" placeholder="Search name or task ID" maxLength={150} value={search} onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>
        <select aria-label="Status filter" value={status} onChange={event => { setStatus(event.target.value); setPage(0) }}><option value="">All statuses</option>{statuses.map(value => <option value={value} key={value}>{label(value)}</option>)}</select>
        <select aria-label="Priority filter" value={priority} onChange={event => { setPriority(event.target.value); setPage(0) }}><option value="">All priorities</option>{['HIGH', 'NORMAL', 'LOW'].map(value => <option value={value} key={value}>{label(value)}</option>)}</select>
        <select aria-label="Task type filter" value={type} onChange={event => { setType(event.target.value); setPage(0) }}><option value="">All types</option>{types.map(value => <option value={value} key={value}>{label(value)}</option>)}</select>
        <select aria-label="Sort by creation date" value={String(ascending)} onChange={event => { setAscending(event.target.value === 'true'); setPage(0) }}><option value="false">Newest first</option><option value="true">Oldest first</option></select>
      </div>}
      {query.isPending ? <Loading /> : query.error ? <Failure error={query.error} /> : <><TaskTable tasks={query.data.items} deadLetter={deadLetter} /><Pager page={page} next={(page + 1) * query.data.size < query.data.total} onPage={setPage} /></>}
    </section>
  </>
}

export function CreateTask({ token }: { token: string }) {
  const [type, setType] = useState('CHECKSUM')
  const [payload, setPayload] = useState(JSON.stringify(examples.CHECKSUM, null, 2))
  const [error, setError] = useState('')
  const lastRequest = useRef({ body: '', key: '' })
  const navigate = useNavigate()
  const client = useQueryClient()
  const submit = useMutation({
    mutationFn: (body: string) => {
      if (lastRequest.current.body !== body) lastRequest.current = { body, key: crypto.randomUUID() }
      return request<{ id: string }>('/tasks', token, { method: 'POST', headers: { 'Idempotency-Key': lastRequest.current.key }, body })
    },
    onSuccess: async task => { await client.invalidateQueries(); navigate('/tasks/' + task.id) },
  })
  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setError('')
    submit.reset()
    try {
      const json = JSON.parse(payload)
      if (!json || typeof json !== 'object' || Array.isArray(json)) throw new Error('Payload must be a JSON object.')
      if (new TextEncoder().encode(JSON.stringify(json)).length > 65536) throw new Error('Payload must fit within 64 KiB.')
      const scheduledAt = String(form.get('scheduledAt') || '')
      submit.mutate(JSON.stringify({
        name: String(form.get('name')).trim(), type, payload: json, priority: form.get('priority'),
        scheduledAt: scheduledAt ? new Date(scheduledAt).toISOString() : null,
        maxAttempts: Number(form.get('maxAttempts')), timeoutSeconds: Number(form.get('timeoutSeconds')),
      }))
    } catch (cause) { setError((cause as Error).message) }
  }
  return <><Link className="back" to="/tasks"><ArrowLeft size={16} />Task Explorer</Link><Heading title="Create task" description="Submit a job immediately or schedule it for later." />
    <form onSubmit={create} className="panel padded task-form">
      <div className="form-grid">
        <label>Task name<input name="name" required maxLength={150} placeholder="Generate a report" /></label>
        <label>Handler<select value={type} onChange={event => { setType(event.target.value); setPayload(JSON.stringify(examples[event.target.value], null, 2)) }}>
          {types.map(value => <option value={value} key={value}>{value === 'DEMO_FAILURE' ? 'Failure simulation (development only)' : label(value)}</option>)}</select></label>
        <label>Priority<select name="priority" defaultValue="NORMAL"><option value="HIGH">High</option><option value="NORMAL">Normal</option><option value="LOW">Low</option></select></label>
        <label>Execution time (local)<input name="scheduledAt" type="datetime-local" /><small>Leave blank for immediate execution.</small></label>
        <label>Maximum attempts<input name="maxAttempts" type="number" min={1} max={10} defaultValue={3} required /></label>
        <label>Timeout (seconds)<input name="timeoutSeconds" type="number" min={1} max={300} defaultValue={30} required /></label>
      </div>
      <label>JSON payload<textarea value={payload} onChange={event => setPayload(event.target.value)} rows={9} spellCheck={false} required /></label>
      {(error || submit.error) && <p role="alert" className="error">{error || submit.error?.message}</p>}
      <div className="actions"><button className="button primary" disabled={submit.isPending}>{submit.isPending ? 'Submitting…' : 'Submit task'}</button><Link className="button" to="/tasks">Cancel</Link></div>
    </form>
  </>
}

export function TaskDetails({ token, canWrite }: { token: string; canWrite: boolean }) {
  const { id } = useParams()
  const client = useQueryClient()
  const base = '/tasks/' + id
  const task = useQuery({ queryKey: ['task', id], queryFn: () => request<Task>(base, token), refetchInterval: 2000 })
  const attempts = useQuery({ queryKey: ['attempts', id], queryFn: () => request<Attempt[]>(base + '/attempts', token), refetchInterval: 2000 })
  const artifacts = useQuery({ queryKey: ['artifacts', id], queryFn: () => request<Artifact[]>(base + '/artifacts', token), refetchInterval: 4000 })
  const action = useMutation({
    mutationFn: (path: string) => request(path, token, { method: 'POST' }),
    onSuccess: () => client.invalidateQueries(),
  })
  const download = useMutation({ mutationFn: async (artifact: Artifact) => {
    const blob = await request<Blob>(base + '/artifacts/' + artifact.id, token, undefined, true)
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = artifact.filename
    anchor.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } })
  if (task.isPending) return <Loading />
  if (task.error) return <Failure error={task.error} />
  const item = task.data
  const cancellable = ['PENDING', 'SCHEDULED', 'QUEUED', 'RETRYING'].includes(item.status)
  return <><Link className="back" to="/tasks"><ArrowLeft size={16} />Task Explorer</Link>
    <div className="section-head"><Heading title={item.name} description={item.id} /><div className="actions"><Badge value={item.status} />
      {canWrite && cancellable && <button className="button" disabled={action.isPending} onClick={() => action.mutate(base + '/cancel')}>Cancel task</button>}
      {canWrite && item.replay_count < 3 && item.status === 'FAILED' && <button className="button" disabled={action.isPending} onClick={() => action.mutate(base + '/retry')}>Retry</button>}
      {canWrite && item.replay_count < 3 && item.status === 'DEAD_LETTERED' && <button className="button" disabled={action.isPending} onClick={() => action.mutate('/dead-letter/' + id + '/replay')}>Replay task</button>}
    </div></div>
    {action.error && <Failure error={action.error} />}
    <section className="panel padded"><h2>Execution details</h2><dl className="details">
      <div><dt>Handler</dt><dd>{label(item.task_type)}</dd></div><div><dt>Priority</dt><dd>{label(item.priority)}</dd></div>
      <div><dt>Total attempts</dt><dd>{item.attempt_count}</dd></div><div><dt>Attempt limit per cycle</dt><dd>{item.max_attempts}</dd></div>
      <div><dt>Timeout</dt><dd>{item.timeout_seconds} s</dd></div><div><dt>Correlation ID</dt><dd className="mono">{item.correlation_id}</dd></div>
    </dl>{item.error_message && <p className="error">{item.error_message}</p>}</section>
    <section className="panel padded"><h2>Lifecycle</h2><ol className="timeline">{[
      ['Submitted', item.created_at], ['Scheduled for', item.scheduled_at], ['Started', item.started_at],
      [item.status === 'RETRYING' ? 'Next retry' : 'Finished', item.status === 'RETRYING' ? item.next_attempt_at : item.completed_at],
    ].filter(([, timestamp]) => timestamp).map(([name, timestamp]) => <li key={name}><strong>{name}</strong><span>{date(timestamp)}</span></li>)}</ol></section>
    <div className="split"><section className="panel padded"><h2>Payload</h2><pre>{JSON.stringify(item.payload, null, 2)}</pre></section>
      <section className="panel padded"><h2>Result</h2>{item.result == null ? <p>No result available.</p> : <pre>{JSON.stringify(item.result, null, 2)}</pre>}</section></div>
    <section className="panel"><div className="panel-head"><h2>Attempt history</h2></div>
      {attempts.isPending ? <Loading /> : attempts.error ? <Failure error={attempts.error} /> : attempts.data.length ?
        <div className="table-scroll"><table><thead><tr><th>Attempt</th><th>Status</th><th>Started</th><th>Duration</th><th>Worker</th><th>Error</th></tr></thead>
          <tbody>{attempts.data.map(attempt => <tr key={attempt.id}><td>{attempt.attempt_number}</td><td><Badge value={attempt.status} /></td>
            <td>{date(attempt.started_at)}</td><td>{attempt.duration_ms == null ? '—' : attempt.duration_ms + ' ms'}</td><td className="mono">{attempt.worker_id}</td><td>{attempt.error_message || '—'}</td></tr>)}</tbody></table></div> : <p className="empty">No attempts recorded.</p>}
    </section>
    <section className="panel padded"><h2>Artifacts</h2>
      {download.error && <Failure error={download.error} />}
      {artifacts.isPending ? <Loading /> : artifacts.error ? <Failure error={artifacts.error} /> : artifacts.data.length ?
        <div className="actions">{artifacts.data.map(artifact => <button key={artifact.id} className="button" disabled={download.isPending} onClick={() => download.mutate(artifact)}><Download size={16} />{artifact.filename} · {artifact.size_bytes} B</button>)}</div> : <p>No downloadable artifacts.</p>}
    </section>
  </>
}
