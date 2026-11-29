import { useEffect, useState } from 'react'
import { ApiError, connectionError, sampleSize, type ExperimentPlan, type PlanParameters, type SampleSize } from './api'

const labels = {
  purchaseWindowHours: 'Срок на покупку, ч',
  trafficBPct: 'Доля B, %',
  baselinePct: 'Базовая конверсия, %',
  mdePp: 'Минимальный прирост (MDE), п.п.',
  alphaPct: 'Уровень значимости (α), %',
  powerPct: 'Мощность, %',
} satisfies Record<keyof PlanParameters, string>

const keys = Object.keys(labels) as (keyof PlanParameters)[]
export type ParameterInputs = Record<keyof PlanParameters, string>

export function parameterInputs(plan: ExperimentPlan | null): ParameterInputs {
  return {
    purchaseWindowHours: String(plan?.purchaseWindowHours ?? ''), trafficBPct: String(plan?.trafficBPct ?? 50),
    baselinePct: String(plan?.baselinePct ?? ''), mdePp: String(plan?.mdePp ?? ''),
    alphaPct: String(plan?.alphaPct ?? ''), powerPct: String(plan?.powerPct ?? ''),
  }
}

export function parameterValues(inputs: ParameterInputs): PlanParameters {
  const optional = (s: string) => s === '' ? null : Number(s)
  return {
    purchaseWindowHours: optional(inputs.purchaseWindowHours), trafficBPct: Number(inputs.trafficBPct),
    baselinePct: optional(inputs.baselinePct), mdePp: optional(inputs.mdePp),
    alphaPct: optional(inputs.alphaPct), powerPct: optional(inputs.powerPct),
  }
}

function fieldError(field: keyof PlanParameters, inputs: ParameterInputs) {
  if (inputs[field] === '') return field === 'trafficBPct' ? 'Укажите долю B.' : ''
  const value = Number(inputs[field])
  if (!Number.isFinite(value) || value <= 0) return 'Введите положительное число.'
  if (field !== 'purchaseWindowHours' && value >= 100) return 'Значение должно быть меньше 100.'
  if (field === 'mdePp' && value + Number(inputs.baselinePct) > 100) {
    return 'Базовая конверсия вместе с приростом превышает 100%.'
  }
  return ''
}

export function validParameters(inputs: ParameterInputs) {
  return keys.every(key => !fieldError(key, inputs))
}

function targets(size: SampleSize) {
  return `Группа A: ${size.targetNA} · Группа B: ${size.targetNB} · Всего: ${size.targetNA! + size.targetNB!}`
}

function LiveSampleSize({ query, onSignedOut }: { query: string; onSignedOut: () => void }) {
  const [message, setMessage] = useState('Рассчитываем выборку…')
  useEffect(() => {
    const controller = new AbortController()
    const timer = window.setTimeout(() => {
      sampleSize(query, controller.signal).then(size => {
        if (controller.signal.aborted) return
        if (size === null) onSignedOut()
        else setMessage(targets(size))
      }).catch(error => {
        if (!controller.signal.aborted) setMessage(error instanceof ApiError ? error.message : connectionError)
      })
    }, 200)
    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
  }, [query, onSignedOut])
  return <p role="status">{message}</p>
}

export function PlanParametersForm({ inputs, plan, readOnly, onChange, onSignedOut }: {
  inputs: ParameterInputs; plan: ExperimentPlan | null; readOnly: boolean
  onChange: (values: ParameterInputs) => void; onSignedOut: () => void
}) {
  const calculationKeys = keys.filter(key => key !== 'purchaseWindowHours')
  const complete = calculationKeys.every(key => inputs[key] !== '' && !fieldError(key, inputs))
  const query = new URLSearchParams(calculationKeys.map(key => [key, inputs[key]])).toString()
  const savedTargets = plan && plan.targetNA !== null && plan.targetNB !== null &&
    calculationKeys.every(key => Number(inputs[key]) === plan[key])
  const shareA = fieldError('trafficBPct', inputs) ? '—' : `${Number((100 - Number(inputs.trafficBPct)).toPrecision(15))}%`

  return <section className="plan-parameters">
    <h2>Параметры эксперимента</h2>
    <div className="draft-fields">
      {keys.map(key => {
        const error = fieldError(key, inputs)
        return <div key={key}>
          <label htmlFor={`draft-${key}`}>{labels[key]}</label>
          <input id={`draft-${key}`} name={key} type="number" step="any" value={inputs[key]} readOnly={readOnly}
            required={key === 'trafficBPct'} aria-invalid={!!error}
            aria-describedby={error ? `error-${key}` : undefined}
            onChange={event => onChange({ ...inputs, [key]: event.target.value })} />
          {error && <p className="error" id={`error-${key}`}>{error}</p>}
          {key === 'trafficBPct' && <small>Доля A: {shareA}</small>}
        </div>
      })}
    </div>
    <h2>Необходимое число участников</h2>
    {savedTargets ? <p>{targets(plan)}</p> : complete && !readOnly
      ? <LiveSampleSize key={query} query={query} onSignedOut={onSignedOut} />
      : <p>Для расчёта укажите долю B, базовую конверсию, прирост, уровень значимости и мощность.</p>}
  </section>
}
