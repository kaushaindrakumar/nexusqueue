import { useEffect, useState, type FormEvent } from 'react'
import { Navigate, NavLink, Route, Routes, Link, useLocation } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { Activity, ArrowRight, BookOpen, Boxes, CircleHelp, Gauge, Layers3, LogOut, Menu, Moon, Plus, Server, Settings, Shield, Sun, TriangleAlert, X } from 'lucide-react'
import { request, type Session } from './api'
import { Dashboard, Monitoring, Workers, Administration } from './operations'
import { CreateTask, TaskDetails, Tasks } from './tasks'

const product = 'NexusQueue'

export function Login({ onSession }: { onSession: (session: Session) => void }) {
  const [register, setRegister] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = Object.fromEntries(new FormData(event.currentTarget))
    setBusy(true)
    setError('')
    try {
      onSession(await request<Session>(register ? '/auth/register' : '/auth/login', undefined, {
        method: 'POST', body: JSON.stringify(fields),
      }))
    } catch (cause) { setError((cause as Error).message) }
    finally { setBusy(false) }
  }
  return <main className="auth-layout">
    <section className="auth-brand">
      <div className="brand"><img src="/nexus.svg" alt="" />{product}</div>
      <div><div className="auth-icon"><Boxes size={45} strokeWidth={1.4} /></div>
        <h1>Reliable Background Processing.<br /><span>Built for Scale.</span></h1>
        <p>Schedule jobs, track execution, and recover from failures in one developer console.</p>
      </div>
      <div className="auth-footer">Distributed Task Scheduling &amp; Event Processing Platform</div>
    </section>
    <section className="auth-panel"><form className="auth-form" onSubmit={submit}>
      <h2>{register ? 'Create an account' : 'Sign in'}</h2>
      <p>{register ? 'Register to submit and monitor tasks.' : 'Access your NexusQueue console.'}</p>
      {register && <label>Name<input name="name" autoComplete="name" required maxLength={100} /></label>}
      <label>Email<input name="email" type="email" autoComplete="email" required /></label>
      <label>Password<input name="password" type="password" autoComplete={register ? 'new-password' : 'current-password'} required minLength={register ? 12 : undefined} maxLength={72} /></label>
      {error && <p role="alert" className="error">{error}</p>}
      <button className="button primary" disabled={busy}>{busy ? 'Please wait…' : register ? 'Create account' : 'Sign in'}<ArrowRight size={17} /></button>
      <button type="button" className="text-button" onClick={() => { setRegister(!register); setError('') }}>{register ? 'Already registered? Sign in' : 'New to NexusQueue? Create an account'}</button>
    </form></section>
  </main>
}

export function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [theme, setTheme] = useState(() => {
    try { return window.localStorage?.getItem('nexus-theme') === 'light' ? 'light' : 'dark' }
    catch { return 'dark' }
  })
  const [menu, setMenu] = useState(false)
  const client = useQueryClient()
  const location = useLocation()
  useEffect(() => {
    document.documentElement.dataset.theme = theme
    try { window.localStorage?.setItem('nexus-theme', theme) }
    catch { /* The current theme remains active when storage is unavailable. */ }
  }, [theme])
  useEffect(() => {
    function expire() { client.clear(); setSession(null) }
    window.addEventListener('nexus-session-expired', expire)
    return () => window.removeEventListener('nexus-session-expired', expire)
  }, [client])
  if (!session) return <Login onSession={setSession} />
  const { accessToken: token, user } = session
  const canWrite = user.role !== 'VIEWER'
  const admin = user.role === 'ADMIN'
  const sections = [
    { text: 'Overview', path: '/', icon: Gauge },
    { text: 'Task Explorer', path: '/tasks', icon: Layers3 },
    ...(admin ? [{ text: 'Workers', path: '/workers', icon: Server }] : []),
    { text: 'Dead Letter Queue', path: '/dead-letter', icon: TriangleAlert },
    { text: 'Monitoring', path: '/monitoring', icon: Activity },
    ...(admin ? [{ text: 'Administration', path: '/admin', icon: Shield }] : []),
    { text: 'Settings', path: '/settings', icon: Settings },
    { text: 'About', path: '/about', icon: CircleHelp },
  ]
  const title = sections.find(item => item.path === location.pathname)?.text ?? 'Tasks'
  const toggleTheme = () => setTheme(theme === 'dark' ? 'light' : 'dark')
  return <div className="workspace">
    {menu && <button className="scrim" aria-label="Close navigation" onClick={() => setMenu(false)} />}
    <aside className={'sidebar' + (menu ? ' open' : '')}>
      <Link className="brand" to="/" onClick={() => setMenu(false)}><img src="/nexus.svg" alt="" />{product}</Link>
      <div className="nav-label">Workspace</div>
      <nav aria-label="Main navigation">{sections.map(({ text, path, icon: Icon }) => <NavLink
        key={path} to={path} end={path === '/'} onClick={() => setMenu(false)}><Icon size={17} />{text}</NavLink>)}</nav>
      <div className="sidebar-footer"><a href="/swagger-ui/index.html" target="_blank" rel="noreferrer"><BookOpen size={17} />API documentation</a>
        <div className="profile"><span className="avatar">{user.name.slice(0, 1).toUpperCase()}</span><div><strong>{user.name}</strong><small>{user.role.toLowerCase()}</small></div>
          <button className="icon-button" title="Sign out" aria-label="Sign out" onClick={() => { client.clear(); setSession(null) }}><LogOut size={17} /></button>
        </div>
      </div>
    </aside>
    <div className="content">
      <header className="topbar">
        <button className="icon-button mobile-menu" aria-label={menu ? 'Close navigation' : 'Open navigation'} onClick={() => setMenu(!menu)}>{menu ? <X size={20} /> : <Menu size={20} />}</button>
        <span className="breadcrumb">Console <span>/</span> <strong>{title}</strong></span>
        <div className="actions"><button className="icon-button" aria-label="Toggle color theme" onClick={toggleTheme}>{theme === 'dark' ? <Sun size={18} /> : <Moon size={18} />}</button>
          {canWrite && <Link className="button primary small" to="/tasks/new"><Plus size={16} />New task</Link>}</div>
      </header>
      <main className="page"><Routes>
        <Route path="/" element={<Dashboard token={token} />} />
        <Route path="/tasks" element={<Tasks token={token} canWrite={canWrite} />} />
        <Route path="/tasks/new" element={canWrite ? <CreateTask token={token} /> : <Navigate to="/tasks" replace />} />
        <Route path="/tasks/:id" element={<TaskDetails token={token} canWrite={canWrite} />} />
        <Route path="/dead-letter" element={<Tasks token={token} canWrite={canWrite} deadLetter />} />
        <Route path="/workers" element={admin ? <Workers token={token} /> : <Navigate to="/" replace />} />
        <Route path="/admin" element={admin ? <Administration token={token} /> : <Navigate to="/" replace />} />
        <Route path="/monitoring" element={<Monitoring token={token} />} />
        <Route path="/settings" element={<><Heading title="Settings" description="Manage your console preferences." /><section className="panel padded"><h2>Profile</h2><p>{user.name} · {user.email} · {user.role}</p><button className="button" onClick={toggleTheme}>Switch to {theme === 'dark' ? 'light' : 'dark'} theme</button></section></>} />
        <Route path="/about" element={<><Heading title="About NexusQueue" description="Distributed Task Scheduling & Event Processing Platform" /><section className="panel padded"><h2>NexusQueue v1.0.0</h2><p>Project maintainer · Kaushaindra Kumar</p><div className="actions"><a className="button" href="https://github.com/kaushaindrakumar/nexusqueue">GitHub</a><a className="button" href="https://www.linkedin.com/in/kaushaindra-k-839601236">LinkedIn</a></div></section></>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes></main>
    </div>
  </div>
}

export function Heading({ title, description }: { title: string; description: string }) {
  return <div className="heading"><h1>{title}</h1><p>{description}</p></div>
}

export function Loading() { return <div className="skeleton" role="status" aria-label="Loading" /> }
export function Failure({ error }: { error: Error }) { return <p className="error" role="alert">{error.message}</p> }
