import type { Category, Disclosure } from '@renderer/generated/api-disclosures'
import { openExternal } from '@renderer/shared/openExternal'

const CATEGORY_LABEL: Record<Category, string> = {
  BAD: '악재',
  GOOD: '호재',
  FINANCIAL: '재무',
  OWNERSHIP: '지분',
  NOTICE: '안내',
  UNCLASSIFIED: '기타',
}

/**
 * 종목의 공시 목록. 최근 접수순이며 행을 누르면 원문(DART·SEC)을 외부 브라우저에서 엶.
 * 분류 칩은 데몬이 규칙 표로 가른 값을 그대로 보임.
 * 국내 공시는 데몬이 감지한 시각을, 미국 서류는 SEC가 접수한 시각을 한국 시간으로 보임.
 */
export function DisclosureList({ disclosures }: { readonly disclosures: readonly Disclosure[] }) {
  if (disclosures.length === 0)
    return <p className="placeholder small">수집된 공시가 아직 없습니다</p>
  return (
    <ol className="disclosure-rows" aria-label="공시 목록">
      {disclosures.map((disclosure) => (
        <DisclosureRow key={disclosure.receiptNo} disclosure={disclosure} />
      ))}
    </ol>
  )
}

function DisclosureRow({ disclosure }: { readonly disclosure: Disclosure }) {
  const title = `${disclosure.isCorrection ? '[정정] ' : ''}${disclosure.title}`
  const isReplaced = disclosure.correctedBy !== null
  return (
    <li className={`disclosure-row${isReplaced ? ' replaced' : ''}`}>
      <span className={`chip disclosure-chip ${disclosure.category.toLowerCase()}`}>
        {CATEGORY_LABEL[disclosure.category]}
      </span>
      <button
        type="button"
        className="disclosure-open"
        aria-label={`${title} 원문 열기`}
        onClick={() => openExternal(disclosure.url)}
      >
        <span className="disclosure-title">{title}</span>
        <span className="disclosure-meta small">
          접수 {disclosure.receivedOn}
          {disclosure.firstSeenAt !== null && ` · 감지 ${timeLabel(disclosure.firstSeenAt)}`}
          {disclosure.acceptedAt !== null && ` · 접수 시각 ${timeLabel(disclosure.acceptedAt)}`}
          {disclosure.correctedBy !== null && ` · 정정됨 → ${disclosure.correctedBy.receivedOn}`}
        </span>
      </button>
    </li>
  )
}

function timeLabel(iso: string): string {
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso))
}
