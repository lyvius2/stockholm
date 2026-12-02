import { withAlpha } from '@renderer/features/chart/PriceChart'

describe('withAlpha', () => {
  it('토큰 색에 투명도를 입힐 때 차트 라이브러리가 읽을 수 있는 rgba()로 만듦', () => {
    expect(withAlpha('#5c9cff', 55)).toBe('rgba(92, 156, 255, 0.55)')
    expect(withAlpha(' #CFD6DD ', 60)).toBe('rgba(207, 214, 221, 0.6)')
    // 라이브러리는 color-mix()를 해석하지 못해 크기 재배치 도중 예외를 던짐
    expect(withAlpha('#2b6fd6', 55)).not.toContain('color-mix')
  })

  it('여섯 자리 16진수가 아닌 색은 손대지 않고 그대로 돌려줌', () => {
    expect(withAlpha('rgb(1, 2, 3)', 55)).toBe('rgb(1, 2, 3)')
    expect(withAlpha('', 55)).toBe('')
  })
})
