import { useState } from 'react'

interface SplitterProps {
  readonly orientation: 'vertical' | 'horizontal'
  readonly label: string
  /** 앞쪽(왼쪽 또는 위쪽) 영역의 비율(%). */
  readonly value: number
  readonly min: number
  readonly max: number
  readonly defaultValue: number
  /** 끄는 동안 매 움직임마다. 화면은 이것으로 미리 그림. */
  readonly onPreview: (percent: number) => void
  /** 놓을 때 한 번. 여기서 저장됨. */
  readonly onCommit: (percent: number) => void
  readonly onReset: () => void
  /** 설정을 읽기 전이거나 읽기 실패면 잠김. 잠긴 이유는 [disabledReason] 으로 보임. */
  readonly disabledReason?: string | undefined
}

/**
 * 네 영역 구분선(11.3): 보이는 선 1px, 잡히는 폭은 양쪽 4px, 올리면 강조색, 끄는 동안 비율 배지.
 * 비율은 부모(열 또는 네 영역 전체)의 크기에 대한 앞쪽 영역의 %임. 더블클릭은 기본값.
 */
export function Splitter({
  orientation,
  label,
  value,
  min,
  max,
  defaultValue,
  onPreview,
  onCommit,
  onReset,
  disabledReason,
}: SplitterProps) {
  const [dragging, setDragging] = useState<number | null>(null)
  const isLocked = disabledReason !== undefined

  function percentAt(e: PointerEvent | React.PointerEvent, parent: HTMLElement): number | null {
    const rect = parent.getBoundingClientRect()
    const size = orientation === 'vertical' ? rect.width : rect.height
    if (size === 0) return null
    const offset = orientation === 'vertical' ? e.clientX - rect.left : e.clientY - rect.top
    return Math.min(max, Math.max(min, Math.round((offset / size) * 100)))
  }

  function startDrag(e: React.PointerEvent<HTMLDivElement>) {
    if (isLocked) return
    const parent = e.currentTarget.parentElement
    if (parent === null) return
    const handle = e.currentTarget
    handle.setPointerCapture(e.pointerId)
    let latest = value
    setDragging(value)
    const onMove = (move: PointerEvent) => {
      const percent = percentAt(move, parent)
      if (percent === null) return
      latest = percent
      setDragging(percent)
      onPreview(percent)
    }
    const onUp = () => {
      handle.removeEventListener('pointermove', onMove)
      handle.removeEventListener('pointerup', onUp)
      handle.removeEventListener('pointercancel', onUp)
      setDragging(null)
      onCommit(latest)
    }
    handle.addEventListener('pointermove', onMove)
    handle.addEventListener('pointerup', onUp)
    handle.addEventListener('pointercancel', onUp)
  }

  return (
    <div
      className={`area-splitter ${orientation}${dragging === null ? '' : ' dragging'}${isLocked ? ' locked' : ''}`}
      role="separator"
      aria-orientation={orientation}
      aria-label={label}
      aria-valuenow={value}
      aria-valuemin={min}
      aria-valuemax={max}
      aria-disabled={isLocked}
      title={disabledReason ?? `드래그로 비율 조절 · 더블클릭으로 ${defaultValue}% 복원`}
      onPointerDown={startDrag}
      onDoubleClick={() => {
        if (!isLocked) onReset()
      }}
    >
      {dragging !== null && (
        <span className="splitter-badge" aria-hidden="true">
          {dragging}% : {100 - dragging}%
        </span>
      )}
    </div>
  )
}
