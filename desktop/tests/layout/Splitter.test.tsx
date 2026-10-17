import { fireEvent, render, screen } from '@testing-library/react'
import { Splitter } from '@renderer/layout/Splitter'

describe('Splitter', () => {
  it('끄는 동안은 미리보기와 배지, 놓으면 한 번 저장하고, 범위 밖은 잘리며, 더블클릭은 복원', () => {
    const onPreview = vi.fn()
    const onCommit = vi.fn()
    const onReset = vi.fn()
    render(
      <div style={{ width: 1000 }}>
        <Splitter
          orientation="vertical"
          label="좌우 구분선"
          value={60}
          min={25}
          max={75}
          defaultValue={60}
          onPreview={onPreview}
          onCommit={onCommit}
          onReset={onReset}
        />
      </div>,
    )
    const handle = screen.getByRole('separator', { name: '좌우 구분선' })
    const parent = handle.parentElement as HTMLElement
    parent.getBoundingClientRect = () => ({ left: 0, top: 0, width: 1000, height: 500 }) as DOMRect
    handle.setPointerCapture = () => undefined
    expect(handle.getAttribute('aria-valuenow')).toBe('60')

    fireEvent.pointerDown(handle, { pointerId: 1, clientX: 600 })
    fireEvent.pointerMove(handle, { clientX: 700 })
    expect(onPreview).toHaveBeenLastCalledWith(70)
    expect(handle.textContent).toContain('70% : 30%')
    fireEvent.pointerMove(handle, { clientX: 950 })
    expect(onPreview).toHaveBeenLastCalledWith(75)
    fireEvent.pointerUp(handle)
    expect(onCommit).toHaveBeenCalledTimes(1)
    expect(onCommit).toHaveBeenCalledWith(75)
    expect(handle.textContent).toBe('')

    fireEvent.doubleClick(handle)
    expect(onReset).toHaveBeenCalledTimes(1)
  })

  it('잠긴 구분선은 끌거나 더블클릭해도 아무것도 하지 않고 이유를 보임', () => {
    const onPreview = vi.fn()
    const onReset = vi.fn()
    render(
      <div>
        <Splitter
          orientation="horizontal"
          label="차트·주문 구분선"
          value={70}
          min={25}
          max={75}
          defaultValue={70}
          onPreview={onPreview}
          onCommit={vi.fn()}
          onReset={onReset}
          disabledReason="배치 설정을 읽는 중"
        />
      </div>,
    )
    const handle = screen.getByRole('separator', { name: '차트·주문 구분선' })
    expect(handle.getAttribute('aria-disabled')).toBe('true')
    expect(handle.getAttribute('title')).toBe('배치 설정을 읽는 중')
    fireEvent.pointerDown(handle, { pointerId: 1, clientY: 100 })
    fireEvent.pointerMove(handle, { clientY: 200 })
    fireEvent.doubleClick(handle)
    expect(onPreview).not.toHaveBeenCalled()
    expect(onReset).not.toHaveBeenCalled()
  })
})
