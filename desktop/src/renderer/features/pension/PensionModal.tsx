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
  formatHundredMillions,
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
type Tab = 'quarterly' | 'annual'

/** 아직 만들지 않은 탭. 자리만 보이고 누를 수 없음. */
const UPCOMING_TABS = ['전년 대비 변화', '내 종목'] as const
const FOOT_NOTE: Record<Tab, string> = {
  quarterly:
    '출처 SEC EDGAR 13F-HR · 분기 말 기준이며 분기가 끝나고 45일 안에 공개되는 지난 시점의 자료입니다 · 미국 상장분만 담깁니다 · 정보 표시일 뿐 자동 주문에 쓰이지 않습니다',
  annual:
    '출처 공공데이터포털 국민연금공단 해외주식 투자정보 · 한 해에 한 번 공개되는 지난 시점의 자료입니다 · 평가액 10억 원 미만 종목은 빠져 있습니다 · 정보 표시일 뿐 자동 주문에 쓰이지 않습니다',
}

/**
 * 연기금종목 모달(F13): 국민연금의 분기 13F 보유(전분기 대비)와 연간 전 지역 보유.
 * 데몬이 저장해 둔 자료만 읽고 출처를 직접 부르지 않음.
 */
export function PensionModal() {
  const [tab, setTab] = useState<Tab>('quarterly')
  const report = useQuery({
    queryKey: ['pension', tab] as const,
    queryFn: () =>
      tab === 'quarterly' ? pensionApi(localClient).quarterly() : pensionApi(localClient).annual(),
    retry: false,
    staleTime: 10 * 60_000,
  })
  const subtitle =
    report.data === undefined
      ? undefined
      : `${report.data.dataset.asOf} 기준${report.data.dataset.isAmendment ? ' · 정정 보고서' : ''}`
  return (
    <AppModal kind="pension" title="🏛️ 국민연금 해외주식 투자 현황" subtitle={subtitle}>
      <div className="chips" role="tablist" aria-label="자료 종류">
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'quarterly'}
          onClick={() => setTab('quarterly')}
        >
          분기 13F
        </button>
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'annual'}
          onClick={() => setTab('annual')}
        >
          연간 전체
        </button>
        {UPCOMING_TABS.map((upcoming) => (
          <button
            key={upcoming}
            type="button"
            role="tab"
            className="chip"
            aria-selected={false}
            disabled
            title="준비 중입니다"
          >
            {upcoming}
          </button>
        ))}
      </div>
      {report.isPending && <p className="placeholder">보유 자료를 읽고 있습니다</p>}
      {report.isError && <LoadFailure error={report.error} tab={tab} />}
      {report.data !== undefined && tab === 'quarterly' && <Quarterly report={report.data} />}
      {report.data !== undefined && tab === 'annual' && <Annual report={report.data} />}
      <p className="small pension-foot">{FOOT_NOTE[tab]}</p>
    </AppModal>
  )
}

const EMPTY_GUIDE: Record<Tab, string> = {
  quarterly:
    '아직 받은 자료가 없습니다. admin이 회원 관리 · 공유 키에서 SEC 연락처 이메일을 등록하면 하루 안에 받아 옵니다',
  annual:
    '아직 받은 자료가 없습니다. admin이 회원 관리 · 공유 키에서 공공데이터포털 키를 등록하면 하루 안에 받아 옵니다',
}

function LoadFailure({ error, tab }: { readonly error: unknown; readonly tab: Tab }) {
  const isEmpty = error instanceof ApiError && error.status === 404
  return (
    <p className="warn">
      {isEmpty ? EMPTY_GUIDE[tab] : '보유 자료를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'}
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

/** 연간 전 지역 보유: 주식 수가 없어 평가액·비중·지분율만 보임. */
function Annual({ report }: { readonly report: ApiPensionQuarterly }) {
  const [keyword, setKeyword] = useState('')
  const rows = useMemo(() => {
    const needle = keyword.trim().toUpperCase()
    return needle === ''
      ? report.holdings
      : report.holdings.filter((holding) => holding.companyName.toUpperCase().includes(needle))
  }, [report, keyword])
  return (
    <>
      <dl className="summary-cells" aria-label="요약">
        <Cell label="기준일" value={report.dataset.asOf} />
        <Cell label="종목 수" value={`${formatDecimal(String(report.holdings.length))}개`} />
        <Cell
          label="총 평가액(억원)"
          value={
            report.totalValuation === null
              ? '—'
              : formatHundredMillions(report.totalValuation.amount)
          }
        />
        <Cell label="범위" value="전 지역" />
      </dl>
      <div className="pension-tools">
        <span className="small pension-compare">평가액이 큰 순입니다</span>
        <input
          type="search"
          aria-label="회사 이름 찾기"
          placeholder="회사 이름(영문)"
          value={keyword}
          onChange={(e) => setKeyword(e.target.value)}
        />
      </div>
      <div className="pension-table-scroll">
        <table className="order-table pension-table" aria-label="국민연금 연간 보유 종목">
          <thead>
            <tr>
              <th className="num">순위</th>
              <th>종목</th>
              <th className="num">평가액(억원)</th>
              <th className="num">비중</th>
              <th className="num">지분율</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((holding) => (
              <tr key={`${holding.rank}-${holding.companyName}`}>
                <td className="num">{holding.rank}</td>
                <td>{holding.companyName}</td>
                <td className="num">{formatHundredMillions(holding.valuation.amount)}</td>
                <td className="num">
                  {holding.weight === null ? '—' : formatPercentFromRatio(holding.weight)}
                </td>
                <td className="num">
                  {holding.stake === null ? '—' : formatPercentFromRatio(holding.stake)}
                </td>
              </tr>
            ))}
            {rows.length === 0 && (
              <tr>
                <td className="placeholder" colSpan={5}>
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
