import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Activity, ArrowUpRight, CheckCircle2, Clock3, Gauge, Layers3, Server, Timer, TriangleAlert } from 'lucide-react'
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Link } from 'react-router-dom'
import { date, label, request, type Page, type Role, type Summary, type Task, type Throughput, type User, type Worker } from './api'
import { Failure, Heading, Loading } from './app'
import { Badge, TaskTable } from './tasks'

export function Dashboard({ token }: { token: string }) {
  const [hours, setHours] = useState(24)
  const summary = useQuery({ queryKey: ['summary', hours], queryFn: () => request<Summary>('/dashboard/summary?hours=' + hours, token), refetchInterval: 4000 })
  const throughput = useQuery({ queryKey: ['throughput', hours], queryFn: () => request<Throughput[]>('/dashboard/throughput?hours=' + hours, token), refetchInterval: 6000 })
  const recent = useQuery({ queryKey: ['recent'], queryFn: () => request<Page<Task>>('/tasks?size=6', token), refetchInterval: 4000 })
  const data = summary.data
  const terminal = (data?.completed ?? 0) + (data?.failed ?? 0)
  const metrics = data && [
    { label: 'Total tasks', value: data.total, icon: Layers3, color: 'purple' },
    { label: 'Completed', value: data.completed, icon: CheckCircle2, color: 'green' },
    { label: 'Pending', value: data.pending, icon: Clock3, color: 'amber' },
    { label: 'Running', value: data.running, icon: Activity, color: 'blue' },
    { label: 'Failed', value: data.failed, icon: TriangleAlert, color: 'red' },
    { label: 'Retrying', value: data.retrying, icon: Timer, color: 'amber' },
    { label: 'Active workers', value: data.active_workers, icon: Server, color: 'green' },
    { label: 'Average execution', value: Math.round(data.average_duration_ms) + ' ms', icon: Timer, color: 'blue' },
    { label: 'Success rate', value: terminal ? (data.completed / terminal * 100).toFixed(1) + '%' : '—', icon: Gauge, color: 'purple' },
  ]
  return <>
    <div className="section-head"><Heading title="Overview" description="Track queue activity, task outcomes, and worker availability." />
      <label className="range">Time range<select value={hours} onChange={event => setHours(Number(event.target.value))}><option value={6}>Last 6 hours</option><option value={24}>Last 24 hours</option><option value={168}>Last 7 days</option></select></label>
    </div>
    {summary.isPending ? <Loading /> : summary.error ? <Failure error={summary.error} /> :
      <section className="metrics" aria-label="Queue metrics">{metrics?.map(({ label, value, icon: Icon, color }) =>
        <article className="panel metric" key={label}><span className={'metric-icon ' + color}><Icon size={17} /></span><div><small>{label}</small><strong>{typeof value === 'number' ? value.toLocaleString() : value}</strong></div></article>)}</section>}
    <section className="panel chart-panel">
      <div className="panel-head"><div><h2>Processing throughput</h2><p>Completed and failed tasks per hour</p></div>
        <div className="legend"><span><i />Completed</span><span><i />Failed</span></div></div>
      {throughput.isPending ? <Loading /> : throughput.error ? <Failure error={throughput.error} /> :
        <div className="chart"><ResponsiveContainer width="100%" height="100%" minWidth={0}>
          <BarChart data={throughput.data} margin={{ top: 0, left: -20, right: 8, bottom: 0 }}>
            <CartesianGrid vertical={false} stroke="var(--line)" />
            <XAxis dataKey="hour" tickFormatter={value => new Date(value).toLocaleTimeString([], { hour: 'numeric' })} tick={{ fill: 'var(--muted)', fontSize: 11 }} axisLine={false} tickLine={false} minTickGap={25} />
            <YAxis allowDecimals={false} tick={{ fill: 'var(--muted)', fontSize: 11 }} axisLine={false} tickLine={false} />
            <Tooltip labelFormatter={value => date(String(value))} contentStyle={{ background: 'var(--panel)', border: '1px solid var(--line)', color: 'var(--text)' }} cursor={{ fill: 'var(--line)' }} />
            <Bar isAnimationActive={false} name="Completed" dataKey="completed" fill="#8675f8" radius={[3, 3, 0, 0]} maxBarSize={30} />
            <Bar isAnimationActive={false} name="Failed" dataKey="failed" fill="#ef8197" radius={[3, 3, 0, 0]} maxBarSize={30} />
          </BarChart>
        </ResponsiveContainer></div>}
    </section>
    <section className="panel"><div className="panel-head"><div><h2>Recent tasks</h2><p>Latest submissions and their current state</p></div>
      <Link className="button small" to="/tasks">View tasks <ArrowUpRight size={15} /></Link></div>
      {recent.isPending ? <Loading /> : recent.error ? <Failure error={recent.error} /> : <TaskTable tasks={recent.data.items} />}
    </section>
  </>
}

export function Workers({ token }: { token: string }) {
  const workers = useQuery({ queryKey: ['workers'], queryFn: () => request<Worker[]>('/workers', token), refetchInterval: 5000 })
  return <><Heading title="Workers" description="Monitor processing capacity and heartbeat freshness." />
    <section className="panel">{workers.isPending ? <Loading /> : workers.error ? <Failure error={workers.error} /> :
      !workers.data.length ? <p className="empty">No workers have registered.</p> : <div className="table-scroll"><table>
      <thead><tr><th>Worker</th><th>Status</th><th>Last heartbeat</th><th>Active / capacity</th><th>Completed</th><th>Failed</th></tr></thead>
      <tbody>{workers.data.map(item => <tr key={item.id}><td><strong>{item.instance_name}</strong><small className="mono table-subtitle">{item.id}</small></td><td><Badge value={item.status} /></td><td>{date(item.last_heartbeat_at)}</td><td>{item.active_tasks} / {item.concurrency}</td><td>{item.completed_tasks}</td><td>{item.failed_tasks}</td></tr>)}</tbody>
    </table></div>}</section></>
}

export function Monitoring({ token }: { token: string }) {
  const failures = useQuery({ queryKey: ['failures'], queryFn: () => request<{ task_type: string; count: number }[]>('/dashboard/failures', token), refetchInterval: 6000 })
  return <><Heading title="Monitoring" description="Inspect task failures and open infrastructure dashboards." />
    <section className="panel"><div className="panel-head"><div><h2>Failures by handler</h2><p>Terminal failures during the last 24 hours</p></div>
      <a className="button small" href={import.meta.env.VITE_GRAFANA_URL || 'http://localhost:3000/d/nexusqueue/'} target="_blank" rel="noreferrer">Open Grafana <ArrowUpRight size={15} /></a></div>
      {failures.isPending ? <Loading /> : failures.error ? <Failure error={failures.error} /> : failures.data.length ?
        <div className="table-scroll"><table><thead><tr><th>Handler</th><th>Failures</th></tr></thead><tbody>{failures.data.map(row => <tr key={row.task_type}><td>{label(row.task_type)}</td><td>{row.count}</td></tr>)}</tbody></table></div> : <p className="empty">No terminal failures in this time range.</p>}
    </section></>
}

type Audit = { id: string; action: string; resource_type: string; resource_id: string; created_at: string }

export function Administration({ token }: { token: string }) {
  const client = useQueryClient()
  const [page, setPage] = useState(0)
  const [auditPage, setAuditPage] = useState(0)
  const users = useQuery({ queryKey: ['users', page], queryFn: () => request<User[]>('/admin/users?page=' + page, token) })
  const audit = useQuery({ queryKey: ['audit', auditPage], queryFn: () => request<Audit[]>('/admin/audit-logs?page=' + auditPage, token) })
  const change = useMutation({
    mutationFn: ({ id, role }: { id: string; role: Role }) => request('/admin/users/' + id + '/role', token, { method: 'PATCH', body: JSON.stringify({ role }) }),
    onSuccess: async () => { await Promise.all([client.invalidateQueries({ queryKey: ['users'] }), client.invalidateQueries({ queryKey: ['audit'] })]) },
  })
  return <><Heading title="Administration" description="Manage account roles and inspect audited actions." />
    <section className="panel"><div className="panel-head"><h2>Users</h2></div>
      {change.error && <Failure error={change.error} />}
      {users.isPending ? <Loading /> : users.error ? <Failure error={users.error} /> : <><div className="table-scroll"><table>
        <thead><tr><th>Name</th><th>Email</th><th>Role</th></tr></thead><tbody>{users.data.map(user => <tr key={user.id}><td>{user.name}</td><td>{user.email}</td>
          <td><select aria-label={'Role for ' + user.name} value={user.role} disabled={change.isPending} onChange={event => change.mutate({ id: user.id, role: event.target.value as Role })}>
            {['ADMIN', 'DEVELOPER', 'VIEWER'].map(role => <option key={role}>{role}</option>)}</select></td></tr>)}</tbody>
      </table></div><Pager page={page} next={users.data.length === 50} onPage={setPage} /></>}
    </section>
    <section className="panel"><div className="panel-head"><h2>Audit log</h2></div>
      {audit.isPending ? <Loading /> : audit.error ? <Failure error={audit.error} /> : <><div className="table-scroll"><table>
        <thead><tr><th>Action</th><th>Resource</th><th>Timestamp</th></tr></thead><tbody>{audit.data.map(row => <tr key={row.id}><td>{label(row.action)}</td><td>{row.resource_type} · <span className="mono">{row.resource_id}</span></td><td>{date(row.created_at)}</td></tr>)}</tbody>
      </table></div><Pager page={auditPage} next={audit.data.length === 50} onPage={setAuditPage} /></>}
    </section></>
}

export function Pager({ page, next, onPage }: { page: number; next: boolean; onPage: (page: number) => void }) {
  return <div className="pagination"><button className="button small" disabled={!page} onClick={() => onPage(page - 1)}>Previous</button><span>Page {page + 1}</span><button className="button small" disabled={!next} onClick={() => onPage(page + 1)}>Next</button></div>
}
