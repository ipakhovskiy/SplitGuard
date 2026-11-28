import { useRef, useState, type FormEvent } from 'react'
import { connectionError, login } from './api'

export function LoginForm({ onLogin }: { onLogin: () => void }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const passwordInput = useRef<HTMLInputElement>(null)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    setError('')
    setBusy(true)
    try {
      if (await login(username, password)) {
        onLogin()
      } else {
        setError('Неверный логин или пароль')
        setPassword('')
        passwordInput.current?.focus()
      }
    } catch {
      setError(connectionError)
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="centered">
      <section className="panel login-card" aria-labelledby="login-title">
        <div className="brand">SplitGuard</div>
        <h1 id="login-title">Вход</h1>
        <p className="subtitle">Войдите в рабочую учётную запись.</p>
        {error && <p className="error" role="alert">{error}</p>}
        <form method="post" onSubmit={submit}>
          <label>
            Логин
            <input name="username" autoComplete="username" required placeholder="Введите логин"
              value={username} onChange={event => setUsername(event.target.value)} />
          </label>
          <label>
            Пароль
            <input ref={passwordInput} type="password" name="password" autoComplete="current-password"
              required placeholder="Введите пароль" value={password}
              onChange={event => setPassword(event.target.value)} />
          </label>
          <button type="submit" disabled={busy}>{busy ? 'Входим…' : 'Войти'}</button>
        </form>
      </section>
    </main>
  )
}
