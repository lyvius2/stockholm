/** ISO-8601 UTC 순간을 한국 시간 표기로. 계산 없이 표시만 함. */

export function dateLabel(iso: string): string {
  return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium' }).format(
    new Date(iso),
  )
}

/** `10/13 09:12` 꼴. 조회 시각처럼 짧게 보일 때 씀. 로케일 구두점에 기대지 않고 부분을 직접 이음. */
export function shortDateTimeLabel(iso: string): string {
  const parts = new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).formatToParts(new Date(iso))
  const part = (type: Intl.DateTimeFormatPartTypes) =>
    parts.find((p) => p.type === type)?.value ?? '--'
  return `${part('month')}/${part('day')} ${part('hour')}:${part('minute')}`
}
