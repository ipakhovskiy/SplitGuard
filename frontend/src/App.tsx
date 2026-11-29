import { useCallback, useEffect, useState } from 'react'
import { connectionError, currentEmployee, type Employee } from './api'
import { LoginForm } from './LoginForm'
import { Workspace } from './Workspace'

type Session = { state: 'checking' | 'offline' | 'anonymous' }
  | { state: 'authenticated'; employee: Employee }

export function App() {
  const [session, setSession] = useState<Session>({ state: 'checking' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    currentEmployee(controller.signal)
      .then(employee => {
        if (!controller.signal.aborted) {
          setSession(employee ? { state: 'authenticated', employee } : { state: 'anonymous' })
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) setSession({ state: 'offline' })
      })
    return () => controller.abort()
  }, [attempt])

  function checkSession() {
    setSession({ state: 'checking' })
    setAttempt(value => value + 1)
  }

  const signedOut = useCallback(() => setSession({ state: 'anonymous' }), [])

  if (session.state === 'anonymous') return <LoginForm onLogin={checkSession} />
  if (session.state === 'authenticated') {
    return <Workspace employee={session.employee} onSignedOut={signedOut} />
  }
  return (
    <main className="centered">
      <section className="panel login-card">
        <div className="brand">SplitGuard</div>
        {session.state === 'offline' ? (
          <>
            <p className="error" role="alert">{connectionError}</p>
            <button onClick={checkSession}>Повторить</button>
          </>
        ) : <p role="status">Проверяем сессию…</p>}
      </section>
    </main>
  )
}
