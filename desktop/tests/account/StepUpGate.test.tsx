import { act, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { STEP_UP_VALIDITY_MS, StepUpGate } from '@renderer/features/account/StepUpGate'
import { installBridge, status } from '../support/bridge'

function Host({ initialAt }: { readonly initialAt: number }) {
  const [at, setAt] = useState<number | null>(initialAt)
  return (
    <StepUpGate reason="테스트를 하려면" steppedUpAt={at} onSteppedUp={setAt}>
      <p>민감한 내용</p>
    </StepUpGate>
  )
}

describe('StepUpGate', () => {
  beforeEach(() => {
    installBridge(() => status(404))
    vi.useFakeTimers()
  })
  afterEach(() => vi.useRealTimers())

  it('5분이 지나면 저절로 TOTP 입력으로 돌아감', () => {
    render(<Host initialAt={Date.now()} />)
    expect(screen.getByText('민감한 내용')).toBeDefined()
    act(() => {
      vi.advanceTimersByTime(STEP_UP_VALIDITY_MS - 1000)
    })
    expect(screen.getByText('민감한 내용')).toBeDefined()
    act(() => {
      vi.advanceTimersByTime(2000)
    })
    expect(screen.queryByText('민감한 내용')).toBeNull()
    expect(screen.getByLabelText('TOTP 6자리')).toBeDefined()
  })
})
