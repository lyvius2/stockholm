import type { InputHTMLAttributes } from 'react'

interface FieldProps extends InputHTMLAttributes<HTMLInputElement> {
  readonly label: string
  readonly hint?: string
}

/** 라벨 + 입력 한 줄. 비밀 입력은 `type="password"` 로 넘김. */
export function Field({ label, hint, id, ...input }: FieldProps) {
  const inputId = id ?? `field-${label}`
  return (
    <label className="field" htmlFor={inputId}>
      <span className="field-label">{label}</span>
      {/* 힌트가 label 안에 있어 접근 가능한 이름이 길어지므로 라벨 문구를 이름으로 고정함 */}
      <input id={inputId} aria-label={label} {...input} />
      {hint !== undefined && <span className="field-hint">{hint}</span>}
    </label>
  )
}
