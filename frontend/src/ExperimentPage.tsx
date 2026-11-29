import { useEffect, useRef, useState, type ChangeEvent, type FormEvent } from 'react'
import {
  ApiError, connectionError, createDraft, experimentPlan, reviewPlan, statusLabels, updateDraft,
  type DraftFields, type Employee, type ExperimentPlan, type ReviewCommand,
} from './api'
import { parameterInputs, parameterValues, PlanParametersForm, validParameters } from './PlanParametersForm'
import { PlanReviewPanel } from './PlanReviewPanel'

const inputs = [
  { name: 'title', label: 'Название эксперимента' },
  { name: 'experimentKey', label: 'Ключ эксперимента' },
  { name: 'hypothesis', label: 'Гипотеза' },
  { name: 'variantA', label: 'Вариант A · контроль' },
  { name: 'variantB', label: 'Вариант B · тест' },
] as const

type PageProps = { id?: string; employee: Employee; onSignedOut: () => void }

export function ExperimentPage({ id, employee, onSignedOut }: PageProps) {
  const [plan, setPlan] = useState<ExperimentPlan | null>(null)
  const [loadError, setLoadError] = useState('')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    if (!id) return
    const controller = new AbortController()
    experimentPlan(id, controller.signal)
      .then(record => {
        if (controller.signal.aborted) return
        if (record === null) onSignedOut()
        else setPlan(record)
      })
      .catch(error => {
        if (!controller.signal.aborted) setLoadError(error instanceof ApiError ? error.message : connectionError)
      })
    return () => controller.abort()
  }, [id, attempt, onSignedOut])

  return (
    <main className="registry">
      <a href="#/experiments">← В реестр экспериментов</a>
      <h1>{id ? 'План эксперимента' : 'Создание плана эксперимента'}</h1>
      {loadError && <div className="panel list">
        <p role="alert">{loadError}</p>
        <button className="secondary" onClick={() => {
          setLoadError('')
          setAttempt(value => value + 1)
        }}>Повторить</button>
      </div>}
      {id && !plan && !loadError && <p role="status">Загружаем план…</p>}
      {(!id || plan) && <DraftForm plan={plan} employee={employee} onSignedOut={onSignedOut}
        onSaved={record => {
          if (id) setPlan(record)
          else window.location.replace(`#/experiments/${record.id}`)
        }} />}
    </main>
  )
}

function formFields(plan: ExperimentPlan | null) {
  return {
    title: plan?.title ?? '', experimentKey: plan?.experimentKey ?? '',
    hypothesis: plan?.hypothesis ?? null, variantA: plan?.variantA ?? null, variantB: plan?.variantB ?? null,
  }
}

function DraftForm({ plan, employee, onSignedOut, onSaved }: {
  plan: ExperimentPlan | null; employee: Employee; onSignedOut: () => void; onSaved: (plan: ExperimentPlan) => void
}) {
  const [fields, setFields] = useState(() => formFields(plan))
  const [parameters, setParameters] = useState(() => parameterInputs(plan))
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState('')
  const [keyError, setKeyError] = useState('')
  const [saved, setSaved] = useState(false)
  const [reviewing, setReviewing] = useState(false)
  const [reviewError, setReviewError] = useState('')
  const active = useRef(true)
  const editable = employee.role === 'PM' && (!plan || plan.status === 'DRAFT')
  const busy = saving || reviewing
  const values: DraftFields = {
    ...parameterValues(parameters),
    title: fields.title.trim(), experimentKey: fields.experimentKey.trim(),
    hypothesis: fields.hypothesis?.trim() || null,
    variantA: fields.variantA?.trim() || null, variantB: fields.variantB?.trim() || null,
  }
  const changes = Object.fromEntries(Object.entries(values)
    .filter(([name, value]) => value !== plan?.[name as keyof DraftFields]))
  const dirty = Object.keys(changes).length > 0 || !validParameters(parameters)

  useEffect(() => {
    active.current = true
    return () => { active.current = false }
  }, [])

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || !editable || !validParameters(parameters)) return
    setSaving(true)
    setSaved(false)
    setKeyError('')
    setSaveError('')
    setReviewError('')
    try {
      const record = plan ? await updateDraft(plan.id, changes) : await createDraft(values)
      if (!active.current) return
      if (record === null) {
        onSignedOut()
        return
      }
      setFields(formFields(record))
      setParameters(parameterInputs(record))
      setSaved(true)
      onSaved(record)
    } catch (error) {
      if (!active.current) return
      if (error instanceof ApiError && error.status === 409 && error.message === 'Эксперимент с таким ключом уже существует') {
        setKeyError(error.message)
      } else {
        setSaveError(error instanceof ApiError ? error.message : connectionError)
      }
    } finally {
      if (active.current) setSaving(false)
    }
  }

  async function review(command: ReviewCommand, comment?: string) {
    if (!plan || busy || dirty) return
    setReviewing(true)
    setReviewError('')
    setSaved(false)
    try {
      const updated = await reviewPlan(plan, command, comment)
      if (!active.current) return
      if (!updated) {
        onSignedOut()
        return
      }
      setFields(formFields(updated))
      setParameters(parameterInputs(updated))
      onSaved(updated)
    } catch (error) {
      if (active.current) setReviewError(error instanceof ApiError ? error.message : connectionError)
    } finally {
      if (active.current) setReviewing(false)
    }
  }

  return (
    <>
      <p className="subtitle">{plan ? `Статус: ${statusLabels[plan.status]}` : 'Для черновика достаточно названия и ключа.'}
        {!editable && ' · Параметры только для чтения'}
      </p>
      <form className="panel draft-form" onSubmit={save}>
        <h2>Гипотеза и варианты</h2>
        <div className="draft-fields">
          {inputs.map(({ name, label }) => {
            const required = name === 'title' || name === 'experimentKey'
            const props = {
               id: `draft-${name}`, name, value: fields[name] ?? '', readOnly: !editable || busy,
              onChange: (event: ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => {
                setFields({ ...fields, [name]: event.target.value })
                setSaved(false)
                if (name === 'experimentKey') setKeyError('')
              },
            }
            return (
              <div key={name} className={name === 'hypothesis' ? 'full-width' : undefined}>
                <label htmlFor={props.id}>{label}</label>
                {required
                  ? <input {...props} required pattern={'.*\\S.*'}
                      aria-invalid={name === 'experimentKey' && keyError ? true : undefined}
                      aria-describedby={name === 'experimentKey' && keyError ? 'key-error' : undefined} />
                  : <textarea {...props} rows={3} />}
                {name === 'experimentKey' && keyError && <p id="key-error" className="error" role="alert">{keyError}</p>}
              </div>
            )
          })}
        </div>
        <PlanParametersForm inputs={parameters} plan={plan} readOnly={!editable || busy} onSignedOut={onSignedOut}
          onChange={values => {
            setParameters(values)
            setSaveError('')
            setSaved(false)
          }} />
        {saveError && <p className="error" role="alert">{saveError}</p>}
        {saved && <p role="status">Черновик сохранён</p>}
        {editable && <button type="submit" disabled={busy || !validParameters(parameters)}>
          {saving ? 'Сохраняем…' : 'Сохранить черновик'}
        </button>}
      </form>
      {plan && <PlanReviewPanel key={plan.reviewHistory[0]?.id ?? 0} plan={plan} role={employee.role}
        dirty={dirty} busy={busy} onReview={review} />}
      {reviewError && <div role="alert" className="error">
        <p>{reviewError}</p>
        <button className="secondary" onClick={() => window.location.reload()}>Обновить карточку</button>
      </div>}
    </>
  )
}
