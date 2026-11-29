import { useState, useSyncExternalStore } from 'react'
import { connectionError, logout, type Employee } from './api'
import { ExperimentPage } from './ExperimentPage'
import { Registry } from './Registry'

function subscribeToHash(change: () => void) {
  window.addEventListener('hashchange', change)
  return () => window.removeEventListener('hashchange', change)
}

export function Workspace({ employee, onSignedOut }: { employee: Employee; onSignedOut: () => void }) {
  const hash = useSyncExternalStore(subscribeToHash, () => window.location.hash)
  const id = /^#\/experiments\/([1-9]\d*)$/.exec(hash)?.[1]
  const creating = hash === '#/experiments/new' && employee.role === 'PM'
  const [signingOut, setSigningOut] = useState(false)
  const [logoutError, setLogoutError] = useState('')

  async function signOut() {
    setSigningOut(true)
    setLogoutError('')
    try {
      await logout()
      window.location.hash = '/experiments'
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
        {logoutError && <p className="error" role="alert">{logoutError}</p>}
      </header>
      {creating || id
        ? <ExperimentPage key={hash} id={id} employee={employee} onSignedOut={onSignedOut} />
        : <Registry employee={employee} onSignedOut={onSignedOut} />}
    </>
  )
}
