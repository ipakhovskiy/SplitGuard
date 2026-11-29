import { useState } from 'react'
import { type Employee, type ExperimentPlan, type ReviewCommand, type ReviewEntry } from './api'

const actionLabels: Record<ReviewEntry['action'], string> = {
  SUBMITTED: 'План отправлен на согласование',
  RETURNED: 'План возвращён на доработку',
  APPROVED: 'План одобрен, эксперимент запущен',
}

export function PlanReviewPanel({ plan, role, dirty, busy, onReview }: {
  plan: ExperimentPlan; role: Employee['role']; dirty: boolean; busy: boolean
  onReview: (command: ReviewCommand, comment?: string) => void
}) {
  const [comment, setComment] = useState('')
  const latest = plan.reviewHistory[0]
  return <section className="panel draft-form" aria-label="Согласование плана">
    <h2>Согласование плана</h2>
    {role === 'PM' && plan.status === 'DRAFT' && <>
      {latest?.action === 'RETURNED' && <p><strong>Комментарий для доработки:</strong> {latest.comment}</p>}
      {dirty && <p>Сначала сохраните изменения.</p>}
      <button type="button" disabled={busy || dirty} onClick={() => onReview('submit')}>Отправить на согласование</button>
    </>}
    {plan.status === 'IN_REVIEW' && (role === 'ANALYST' ? <>
      <label htmlFor="review-comment">Комментарий для возврата</label>
      <textarea id="review-comment" value={comment} readOnly={busy} onChange={event => setComment(event.target.value)} />
      <div className="review-actions">
        <button className="secondary" disabled={busy || !comment.trim()} onClick={() => onReview('return', comment)}>
          Вернуть на доработку
        </button>
        <button disabled={busy} onClick={() => onReview('approve')}>Одобрить и запустить</button>
      </div>
    </> : <p>План ожидает решения аналитика.</p>)}
    {plan.status === 'RUNNING' && <p>Эксперимент запущен. Параметры плана зафиксированы.</p>}
    <h3>История согласования</h3>
    {latest ? <ol className="review-history">{plan.reviewHistory.map(entry => <li key={entry.id}>
      <strong>{actionLabels[entry.action]}</strong> · {entry.actor} ·{' '}
      <time dateTime={entry.actedAt}>{new Date(entry.actedAt).toLocaleString('ru-RU')}</time>
      {entry.comment && <div>{entry.comment}</div>}
    </li>)}</ol> : <p>План ещё не отправляли на согласование.</p>}
  </section>
}
