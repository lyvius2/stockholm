import type { PeriodUnit } from '@renderer/generated/api-panel-view'

/** 기간 줄의 빠른 선택. */
export type QuickRange = 'TODAY' | 'WEEK' | 'MONTH' | 'QUARTER' | 'YEAR_TO_DATE' | 'YEAR'

export const QUICK_RANGE_LABEL: Record<QuickRange, string> = {
  TODAY: '오늘',
  WEEK: '1주',
  MONTH: '1개월',
  QUARTER: '3개월',
  YEAR_TO_DATE: '올해',
  YEAR: '1년',
}

export const PERIOD_UNIT_LABEL: Record<PeriodUnit, string> = {
  DAY: '일별',
  MONTH: '월별',
  QUARTER: '분기별',
  CUSTOM: '직접',
}

/** 조회 구간. 날짜는 한국 시간 기준 YYYY-MM-DD이고 끝 날짜를 포함함. */
export interface DateRange {
  readonly fromDate: string
  readonly toDate: string
}

const KST_OFFSET_MS = 9 * 3_600_000

/** 한국 시간 날짜 문자열. */
export function kstDate(at: Date): string {
  return new Date(at.getTime() + KST_OFFSET_MS).toISOString().slice(0, 10)
}

function shiftDays(date: string, days: number): string {
  const epoch = Date.parse(`${date}T00:00:00Z`) + days * 86_400_000
  return new Date(epoch).toISOString().slice(0, 10)
}

function shiftMonths(date: string, months: number): string {
  const [year, month, day] = date.split('-').map(Number) as [number, number, number]
  const shifted = new Date(Date.UTC(year, month - 1 + months, 1))
  const lastDay = new Date(
    Date.UTC(shifted.getUTCFullYear(), shifted.getUTCMonth() + 1, 0),
  ).getUTCDate()
  shifted.setUTCDate(Math.min(day, lastDay))
  return shifted.toISOString().slice(0, 10)
}

/** 빠른 선택을 오늘(한국 시간) 기준 날짜 구간으로 바꿈. */
export function quickRange(kind: QuickRange, now: Date): DateRange {
  const today = kstDate(now)
  switch (kind) {
    case 'TODAY':
      return { fromDate: today, toDate: today }
    case 'WEEK':
      return { fromDate: shiftDays(today, -6), toDate: today }
    case 'MONTH':
      return { fromDate: shiftMonths(today, -1), toDate: today }
    case 'QUARTER':
      return { fromDate: shiftMonths(today, -3), toDate: today }
    case 'YEAR_TO_DATE':
      return { fromDate: `${today.slice(0, 4)}-01-01`, toDate: today }
    case 'YEAR':
      return { fromDate: shiftMonths(today, -12), toDate: today }
  }
}

export function isValidRange(range: DateRange): boolean {
  return (
    /^\d{4}-\d{2}-\d{2}$/.test(range.fromDate) &&
    /^\d{4}-\d{2}-\d{2}$/.test(range.toDate) &&
    range.fromDate <= range.toDate
  )
}
