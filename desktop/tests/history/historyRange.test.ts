import { isValidRange, kstDate, quickRange } from '@renderer/features/history/historyRange'

describe('historyRange', () => {
  // 2026-10-13 23:30Z = 한국 시간 10월 14일 08:30
  const now = new Date('2026-10-13T23:30:00Z')

  it('빠른 선택은 한국 시간 오늘을 기준으로 하고, 달 단위는 날짜를 유지함', () => {
    expect(kstDate(now)).toBe('2026-10-14')
    expect(quickRange('TODAY', now)).toEqual({ fromDate: '2026-10-14', toDate: '2026-10-14' })
    expect(quickRange('WEEK', now)).toEqual({ fromDate: '2026-10-08', toDate: '2026-10-14' })
    expect(quickRange('QUARTER', now)).toEqual({ fromDate: '2026-07-14', toDate: '2026-10-14' })
    expect(quickRange('YEAR_TO_DATE', now)).toEqual({
      fromDate: '2026-01-01',
      toDate: '2026-10-14',
    })
    expect(quickRange('MONTH', new Date('2026-03-31T03:00:00Z'))).toEqual({
      fromDate: '2026-02-28',
      toDate: '2026-03-31',
    })
  })

  it('시작일이 종료일보다 늦거나 날짜 꼴이 아니면 유효하지 않음', () => {
    expect(isValidRange({ fromDate: '2026-09-01', toDate: '2026-09-30' })).toBe(true)
    expect(isValidRange({ fromDate: '2026-09-02', toDate: '2026-09-01' })).toBe(false)
    expect(isValidRange({ fromDate: '2026-9-1', toDate: '2026-09-01' })).toBe(false)
  })
})
