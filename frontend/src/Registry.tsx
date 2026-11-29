import { useEffect, useState } from 'react'
import { connectionError, experiments, statusLabels, type Employee, type Experiment } from './api'

type RegistryData = { state: 'loading' | 'error' } | { state: 'ready'; rows: Experiment[] }

export function Registry({ employee, onSignedOut }: { employee: Employee; onSignedOut: () => void }) {
  const [data, setData] = useState<RegistryData>({ state: 'loading' })
  const [attempt, setAttempt] = useState(0)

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

  return (
    <main className="registry">
      <div className="registry-heading">
        <div>
          <h1>Реестр экспериментов</h1>
          <p className="subtitle">Планирование, набор участников и итоги A/B-экспериментов</p>
        </div>
        {employee.role === 'PM' && <a className="button-link" href="#/experiments/new">Новый эксперимент</a>}
      </div>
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
              <tr key={row.id}>
                <td><a href={`#/experiments/${row.id}`}>{row.title}</a></td>
                <td>{row.experimentKey}</td><td>{statusLabels[row.status]}</td>
              </tr>
            ))}</tbody>
          </table>
        ))}
      </section>
    </main>
  )
}
