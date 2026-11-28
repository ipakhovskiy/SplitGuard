import { useEffect, useState } from 'react'
import { connectionError, experiments, logout, type Employee, type Experiment } from './api'

const statuses: Record<Experiment['status'], string> = {
  DRAFT: 'Черновик',
  IN_REVIEW: 'На согласовании',
  RUNNING: 'Идёт',
  COMPLETED: 'Завершён',
}

type RegistryData = { state: 'loading' | 'error' } | { state: 'ready'; rows: Experiment[] }

export function Registry({ employee, onSignedOut }: { employee: Employee; onSignedOut: () => void }) {
  const [data, setData] = useState<RegistryData>({ state: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const [signingOut, setSigningOut] = useState(false)
  const [logoutError, setLogoutError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    experiments(controller.signal)
      .then(rows => {
        if (controller.signal.aborted) return
        if (rows === null) onSignedOut()
        else setData({ state: 'ready', rows })
      })
      .catch(() => {
        if (!controller.signal.aborted) setData({ state: 'error' })
      })
    return () => controller.abort()
  }, [attempt, onSignedOut])

  async function signOut() {
    setSigningOut(true)
    setLogoutError('')
    try {
      await logout()
      onSignedOut()
    } catch {
      setLogoutError(connectionError)
      setSigningOut(false)
    }
  }

  return (
    <>
      <header>
        <div className="bar">
          <span className="brand">SplitGuard</span>
          <span>{employee.login}</span>
          <span className="role">{employee.role} · {employee.role === 'PM' ? 'Менеджер продукта' : 'Аналитик'}</span>
          <button className="secondary" onClick={signOut} disabled={signingOut}>Выйти</button>
        </div>
      </header>
      <main className="registry">
        <h1>Реестр экспериментов</h1>
        <p className="subtitle">Планирование, набор участников и итоги A/B-экспериментов</p>
        {logoutError && <p className="error" role="alert">{logoutError}</p>}
        <section className="panel list" aria-label="Эксперименты">
          {data.state === 'loading' && <p role="status">Загружаем эксперименты…</p>}
          {data.state === 'error' && (
            <>
              <p role="alert">{connectionError}</p>
              <button className="secondary" onClick={() => {
                setData({ state: 'loading' })
                setAttempt(value => value + 1)
              }}>Повторить</button>
            </>
          )}
          {data.state === 'ready' && (data.rows.length === 0 ? <p>Экспериментов пока нет</p> : (
            <table>
              <thead><tr><th>Эксперимент</th><th>Ключ</th><th>Статус</th></tr></thead>
              <tbody>{data.rows.map(row => (
                <tr key={row.id}><td>{row.title}</td><td>{row.experimentKey}</td><td>{statuses[row.status]}</td></tr>
              ))}</tbody>
            </table>
          ))}
        </section>
      </main>
    </>
  )
}
