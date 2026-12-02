import { useQuery } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import type {
  ApiPensionHolding,
  ApiPensionQuarterly,
  Status,
} from '@renderer/generated/api-pension-quarterly'
import { pensionApi } from '@renderer/data/api/pension'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { AppModal } from '@renderer/layout/AppModal'
import {
  formatDecimal,
  formatMoney,
  formatPercentFromRatio,
  signOf,
} from '@renderer/shared/format/decimal'

type Filter = 'ALL' | Exclude<Status, 'UNCHANGED' | 'UNKNOWN'>

const FILTERS: ReadonlyArray<{ readonly id: Filter; readonly label: string }> = [
  { id: 'ALL', label: '전체' },
  { id: 'NEW', label: '신규 편입' },
  { id: 'INCREASED', label: '추가 매수' },
  { id: 'DECREASED', label: '일부 매도' },
  { id: 'SOLD_OUT', label: '전량 매도' },
]
const STATUS_LABEL: Record<Status, string> = {
  NEW: '신규',
  INCREASED: '추가 매수',
  DECREASED: '일부 매도',
  UNCHANGED: '변동 없음',
  SOLD_OUT: '전량 매도',
  UNKNOWN: '—',
}
/** 아직 만들지 않은 탭. 자리만 보이고 누를 수 없음. */
const UPCOMING_TABS = ['연간 전체', '전년 대비 변화', '내 종목'] as const
const FOOT_NOTE =
  '출처 SEC EDGAR 13F-HR · 분기 말 기준이며 분기가 끝나고 45일 안에 공개되는 지난 시점의 자료입니다 · 미국 상장분만 담깁니다 · 정보 표시일 뿐 자동 주문에 쓰이지 않습니다'

/**
 * 연기금종목 모달(F13): 국민연금의 가장 최근 분기 13F 보유와 전분기 대비.
 * 데몬이 저장해 둔 자료만 읽고 SEC를 직접 부르지 않음.
 */
export function PensionModal() {
  const quarterly = useQuery({
    queryKey: ['pension', 'quarterly'] as const,
    queryFn: () => pensionApi(localClient).quarterly(),
    retry: false,
    staleTime: 10 * 60_000,
  })
  const subtitle =
    quarterly.data === undefined
      ? undefined
      : `${quarterly.data.dataset.asOf} 기준${quarterly.data.dataset.isAmendment ? ' · 정정 보고서' : ''}`
  return (
    <AppModal kind="pension" title="🏛️ 국민연금 해외주식 투자 현황" subtitle={subtitle}>
      {quarterly.isPending && <p className="placeholder">보유 자료를 읽고 있습니다</p>}
      {quarterly.isError && <LoadFailure error={quarterly.error} />}
      {quarterly.data !== undefined && <Quarterly report={quarterly.data} />}
      <p className="small pension-foot">{FOOT_NOTE}</p>
    </AppModal>
  )
}

function LoadFailure({ error }: { readonly error: unknown }) {
  const isEmpty = error instanceof ApiError && error.status === 404
  return (
    <p className="warn">
      {isEmpty
        ? '아직 받은 자료가 없습니다. admin이 회원 관리 · 공유 키에서 SEC 연락처 이메일을 등록하면 하루 안에 받아 옵니다'
        : '보유 자료를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'}
    </p>
  )
}

function Quarterly({ report }: { readonly report: ApiPensionQuarterly }) {
  const [filter, setFilter] = useState<Filter>('ALL')
  const [keyword, setKeyword] = useState('')
  const rows = useMemo(() => {
    const source =
      filter === 'SOLD_OUT'
        ? report.soldOut
        : filter === 'ALL'
          ? report.holdings
          : report.holdings.filter((holding) => holding.status === filter)
    const needle = keyword.trim().toUpperCase()
    return needle === ''
      ? source
      : source.filter((holding) => holding.companyName.toUpperCase().includes(needle))
  }, [report, filter, keyword])
  const countOf = (id: Filter) =>
    id === 'ALL'
      ? report.holdings.length
      : id === 'SOLD_OUT'
        ? report.soldOut.length
        : report.holdings.filter((holding) => holding.status === id).length
  return (
    <>
      <dl className="summary-cells" aria-label="요약">
        <Cell label="기준일" value={report.dataset.asOf} />
        <Cell label="SEC 제출일" value={report.dataset.publishedOn} />
        <Cell label="종목 수" value={`${formatDecimal(String(report.holdings.length))}개`} />
        <Cell
          label="미국 상장분 평가액"
          value={
            report.totalValuation === null
              ? '—'
              : formatMoney(
                  wholeUnits(report.totalValuation.amount),
                  report.totalValuation.currency,
                )
          }
        />
      </dl>
      <div className="chips" role="tablist" aria-label="자료 종류">
        <button type="button" role="tab" className="chip" aria-selected>
          분기 13F
        </button>
        {UPCOMING_TABS.map((tab) => (
          <button
            key={tab}
            type="button"
            role="tab"
            className="chip"
            aria-selected={false}
            disabled
            title="준비 중입니다"
          >
            {tab}
          </button>
        ))}
      </div>
      <div className="pension-tools">
        <div className="chips" role="group" aria-label="전분기 대비">
          {FILTERS.map(({ id, label }) => (
            <button
              key={id}
              type="button"
              className={`chip${filter === id ? ' selected' : ''}`}
              aria-pressed={filter === id}
              onClick={() => setFilter(id)}
            >
              {label} {countOf(id)}
            </button>
          ))}
        </div>
        <input
          type="search"
          aria-label="회사 이름 찾기"
          placeholder="회사 이름(영문)"
          value={keyword}
          onChange={(e) => setKeyword(e.target.value)}
        />
      </div>
      <p className="small pension-compare">
        {report.previousAsOf === null
          ? '견줄 앞 분기 자료가 없습니다'
          : `전분기 대비는 ${report.previousAsOf} 기준 보유와 견준 주식 수 변화입니다`}
      </p>
      <div className="pension-table-scroll">
        <table className="order-table pension-table" aria-label="국민연금 13F 보유 종목">
          <thead>
            <tr>
              <th className="num">순위</th>
              <th>종목</th>
              <th className="num">주식 수</th>
              <th className="num">평가액(USD)</th>
              <th className="num">전분기 대비</th>
              <th>비고</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((holding) => (
              <HoldingRow
                key={`${holding.status}-${holding.cusip ?? holding.companyName}`}
                holding={holding}
              />
            ))}
            {rows.length === 0 && (
              <tr>
                <td className="placeholder" colSpan={6}>
                  해당하는 종목이 없습니다
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </>
  )
}

function Cell({ label, value }: { readonly label: string; readonly value: string }) {
  return (
    <div className="summary-cell">
      <dt>{label}</dt>
      <dd className="num">{value}</dd>
    </div>
  )
}

function HoldingRow({ holding }: { readonly holding: ApiPensionHolding }) {
  const sign = holding.sharesChange === null ? 'flat' : signOf(holding.sharesChange)
  return (
    <tr>
      <td className="num">{holding.rank}</td>
      <td>
        {holding.companyName}
        {holding.cusip !== null && <span className="small pension-cusip"> {holding.cusip}</span>}
      </td>
      <td className="num">{holding.shares === null ? '—' : formatDecimal(holding.shares)}</td>
      <td className="num">{formatDecimal(wholeUnits(holding.valuation.amount))}</td>
      <td className={`num ${sign}`}>
        {holding.sharesChange === null
          ? '—'
          : `${sign === 'up' ? '+' : ''}${formatPercentFromRatio(holding.sharesChange)}`}
      </td>
      <td>{STATUS_LABEL[holding.status]}</td>
    </tr>
  )
}

/** 평가액은 달러 단위까지만 보임(센트는 표기에서만 뗌, 계산이 아님). */
function wholeUnits(amount: string): string {
  return amount.replace(/\.\d+$/, '')
}
