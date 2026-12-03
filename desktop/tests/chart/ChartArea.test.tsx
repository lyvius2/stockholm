import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import { useChartViewStore } from '@renderer/data/store/chartView'
import { useStockStore } from '@renderer/data/store/stock'
import { useStreamStore } from '@renderer/data/stream/store'
import { ChartArea } from '@renderer/features/chart/ChartArea'
import { installBridge, ok, status } from '../support/bridge'

// vi.mock은 파일 맨 위로 끌어올려지므로 가짜 모듈도 함께 끌어올려 같은 인스턴스를 공유함
const { createdCharts, fakeLightweightCharts } = await vi.hoisted(
  () => import('../support/fakeLightweightCharts'),
)
vi.mock('lightweight-charts', () => fakeLightweightCharts())

const samsung = { market: 'KR', code: '005930' } as const
const money = (amount: string) => ({ amount, currency: 'KRW' as const })

function bar(openTime: string, close: string) {
  return {
    openTime,
    open: money(close),
    high: money(close),
    low: money(close),
    close: money(close),
    volume: '10',
  }
}

// 더 받을 과거가 있을 때 응답이 알려 주는 위치. null이면 과거가 더 없음
let olderCursor: string | null = null

function chartBody(resolution: string, bars: ReturnType<typeof bar>[]) {
  return {
    symbol: samsung,
    resolution,
    bars,
    closeAverages: { '5': bars.map(() => null), '20': [], '60': [], '120': [] },
    volumeAverage: bars.map(() => null),
    nextBefore: olderCursor,
    isDelayed: false,
  }
}

describe('ChartArea', () => {
  const requests: ApiRequest[] = []
  // 장 달력을 아는 경우의 응답. null이면 받지 못한 것(404)으로 둠
  let sessionsBody: unknown = null

  beforeEach(() => {
    requests.length = 0
    sessionsBody = null
    olderCursor = null
    createdCharts.length = 0
    useStockStore.getState().reset()
    useStreamStore.getState().reset()
    useChartViewStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/session/chart-view' && request.method === 'GET')
        return ok({ isDetailed: false, simpleRange: 'INTRADAY', detailedResolution: 'DAY' })
      if (request.path === '/session/chart-view' && request.method === 'PUT')
        return ok(request.body)
      if (request.path.startsWith('/market/chart')) {
        const params = new URL(`http://x${request.path}`).searchParams
        const resolution = params.get('resolution') ?? ''
        // 과거를 이어 받는 조회에는 더 옛 봉 하나를 주고 그 앞은 없다고 알림
        if (params.has('before'))
          return ok({
            ...chartBody(resolution, [bar('2026-10-02T00:00:00Z', '90')]),
            nextBefore: null,
          })
        const bars = [
          bar('2026-10-05T00:00:00Z', '100'),
          bar('2026-10-06T00:00:00Z', '110'),
          bar('2026-10-06T00:03:00Z', '105'),
        ]
        // 같은 조건을 다시 받으면 닫힌 봉이 하나 더 온 것으로 간주함(REST 보정)
        const isRefetch = requests.filter((r) => r.path === request.path).length > 1
        return ok(
          chartBody(resolution, isRefetch ? [...bars, bar('2026-10-06T00:06:00Z', '103')] : bars),
        )
      }
      if (request.path === '/market/sessions' && sessionsBody !== null) return ok(sessionsBody)
      return status(404)
    })
    act(() => {
      void useChartViewStore.getState().load()
      useStockStore.getState().select(samsung)
      useStreamStore.getState().setConnection('open')
      useStreamStore.getState().setWatched([samsung])
      useStreamStore
        .getState()
        .applyMessages([{ type: 'feedState', feedState: { isLive: true, unavailableSymbols: [] } }])
    })
  })

  function renderArea() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    const rendered = render(
      <QueryClientProvider client={client}>
        <ChartArea />
      </QueryClientProvider>,
    )
    return { ...rendered, client }
  }

  /** 보이는 구간을 다시 맞춘 횟수. 숨긴 과거 봉이 없으면 fitContent, 있으면 구간을 직접 지정함. */
  function refitCount() {
    const chart = createdCharts[0]
    return (
      (chart?.fitContent.mock.calls.length ?? 0) +
      (chart?.setVisibleLogicalRange.mock.calls.length ?? 0)
    )
  }

  function chartRequests() {
    return requests.filter((r) => r.path.startsWith('/market/chart')).map((r) => r.path)
  }

  it('간단 모드는 장중 탭의 3분봉을 선 하나로 그리고 처음 화면을 오늘 봉에 맞추며 실시간 칩을 보임', async () => {
    renderArea()
    await waitFor(() => expect(createdCharts[0]?.series[0]?.setData).toHaveBeenCalled())
    expect(chartRequests()[0]).toContain('resolution=MINUTE_3')
    expect(screen.getByRole('tab', { name: '장중' }).getAttribute('aria-selected')).toBe('true')
    expect(screen.getByText('실시간')).toBeDefined()
    expect(screen.getByLabelText('차트 라이브러리 귀속').textContent).toContain('TradingView')

    const line = createdCharts[0]?.series[0]
    expect(line?.kind).toBe('Line')
    const points = line?.setData.mock.calls[0]?.[0] as { value: number }[]
    // 어제 봉(100)도 그려 두되 처음 화면은 오늘의 첫 봉부터임(차트를 끌면 어제가 보임)
    expect(points.map((p) => p.value)).toEqual([100, 110, 105])
    expect(createdCharts[0]?.setVisibleLogicalRange).toHaveBeenLastCalledWith({
      from: 0.5,
      to: 3.5,
    })
    expect(line?.createPriceLine).toHaveBeenCalledWith(expect.objectContaining({ price: 105 }))
    expect(createdCharts[0]?.markers[0]).toHaveBeenLastCalledWith([
      expect.objectContaining({ text: '최고 110' }),
      expect.objectContaining({ text: '최저 105' }),
    ])
  })

  it('진행 봉이 오면 마지막 점만 update 하고 새 봉이면 구간을 다시 맞추며, 스트림이 끊기면 지연 칩', async () => {
    // 조회 시각을 봉 시각 근처로 고정해 그 뒤의 진행 분이 합쳐지게 함(타이머는 실제 타이머를 그대로 사용함)
    vi.useFakeTimers({ toFake: ['Date'], now: Date.parse('2026-10-06T00:03:20Z') })
    renderArea()
    await waitFor(() => expect(createdCharts[0]?.series[0]?.setData).toHaveBeenCalled())
    act(() =>
      useStreamStore.getState().applyMessages([
        {
          type: 'liveCandle',
          symbol: samsung,
          liveCandle: {
            openTime: '2026-10-06T00:03:30Z',
            open: money('105'),
            high: money('108'),
            low: money('104'),
            close: money('107'),
            volume: '3',
          },
        },
      ]),
    )
    const line = createdCharts[0]?.series[0]
    expect(line?.update).toHaveBeenCalledWith(expect.objectContaining({ value: 107 }))
    expect(line?.setData).toHaveBeenCalledTimes(1)
    // 같은 봉의 값만 바뀌었으면 구간을 다시 맞추지 않음
    expect(refitCount()).toBe(1)

    act(() =>
      useStreamStore.getState().applyMessages([
        {
          type: 'liveCandle',
          symbol: samsung,
          liveCandle: {
            openTime: '2026-10-06T00:06:00Z',
            open: money('107'),
            high: money('109'),
            low: money('107'),
            close: money('109'),
            volume: '1',
          },
        },
      ]),
    )
    // 새 봉이 붙었으므로 구간 전체를 다시 맞춰 지금 가격이 화면 안에 남음
    expect(line?.update).toHaveBeenLastCalledWith(expect.objectContaining({ value: 109 }))
    expect(refitCount()).toBe(2)

    act(() => useStreamStore.getState().setConnection('closed'))
    expect(screen.getByText('지연')).toBeDefined()
    vi.useRealTimers()
  })

  it('간단 모드는 끌어서 옮기기만 되고(휠·확대 없음), REST 를 다시 받으면 구간 전체를 다시 맞추되 사용자가 옮긴 뒤에는 그 자리를 지킴', async () => {
    const { client } = renderArea()
    await waitFor(() => expect(createdCharts[0]?.series[0]?.setData).toHaveBeenCalled())
    const chart = createdCharts[0]
    expect(refitCount()).toBe(1)

    await act(() => client.invalidateQueries({ queryKey: ['market', 'chart'] }))
    await waitFor(() => expect(chart?.series[0]?.setData).toHaveBeenCalledTimes(2))
    const points = chart?.series[0]?.setData.mock.calls[1]?.[0] as { value: number }[]
    expect(points.map((p) => p.value)).toEqual([100, 110, 105, 103])
    expect(refitCount()).toBe(2)
    expect(chart?.applyOptions).toHaveBeenCalledWith(
      expect.objectContaining({
        handleScroll: expect.objectContaining({ pressedMouseMove: true, mouseWheel: false }),
        handleScale: false,
      }),
    )

    // 끌어서 옮긴 뒤에는 다시 받아도 그 자리를 지키고, 두 번 누르면 전체 구간으로 돌아감
    const surface = screen.getByTestId('price-chart')
    fireEvent.pointerMove(surface, { buttons: 1 })
    act(() =>
      useStreamStore.getState().applyMessages([
        {
          type: 'liveCandle',
          symbol: samsung,
          liveCandle: {
            openTime: '2099-01-01T00:00:00Z',
            open: money('120'),
            high: money('120'),
            low: money('120'),
            close: money('120'),
            volume: '1',
          },
        },
      ]),
    )
    // 새 봉이 붙었지만 사용자가 옮긴 자리를 지킴
    expect(chart?.series[0]?.update).toHaveBeenCalledWith(expect.objectContaining({ value: 120 }))
    expect(refitCount()).toBe(2)
    fireEvent.doubleClick(surface)
    expect(refitCount()).toBe(3)
    expect(createdCharts).toHaveLength(1)
  })

  it('토글을 켜면 캔들·이동평균 4개·거래량으로 바뀌고 설정이 저장되며, 기간 탭은 모드별로 기억함', async () => {
    renderArea()
    await waitFor(() => expect(useChartViewStore.getState().isLoaded).toBe(true))
    fireEvent.click(screen.getByRole('tab', { name: '1년' }))
    // 1년 탭의 일봉 250개는 눌러서든 미리 받기로든 한 번은 받음
    await waitFor(() =>
      expect(chartRequests().some((path) => path.includes('resolution=DAY&count=250'))).toBe(true),
    )

    // 장중 → 1년은 같은 차트에 다시 그리고, 자세한 차트로 바꿀 때만(시리즈 구성이 달라짐) 새로 만듦
    expect(createdCharts).toHaveLength(1)
    fireEvent.click(screen.getByLabelText('자세한 차트'))
    await waitFor(() => expect(createdCharts).toHaveLength(2))
    const detailed = createdCharts.at(-1)
    expect(detailed?.series.map((s) => s.kind)).toEqual([
      'Candlestick',
      'Line',
      'Line',
      'Line',
      'Line',
      'Histogram',
      'Line',
    ])
    expect(screen.getByLabelText('이동평균선').textContent).toContain('120')
    expect(screen.getByRole('tab', { name: '일' }).getAttribute('aria-selected')).toBe('true')

    fireEvent.change(screen.getByLabelText('분봉'), { target: { value: 'MINUTE_10' } })
    await waitFor(() => expect(chartRequests().at(-1)).toContain('resolution=MINUTE_10'))

    const saves = requests.filter((r) => r.path === '/session/chart-view' && r.method === 'PUT')
    expect(saves.at(-1)?.body).toEqual({
      isDetailed: true,
      simpleRange: 'YEAR_1',
      detailedResolution: 'MINUTE_10',
    })

    fireEvent.click(screen.getByLabelText('자세한 차트'))
    expect(screen.getByRole('tab', { name: '1년' }).getAttribute('aria-selected')).toBe('true')
  })

  it('기간 탭을 바꾸면 차트를 새로 만들지 않고 같은 차트에 다시 그리며, 봉 단위가 같은 기간끼리도 보이는 구간을 다시 맞춤', async () => {
    renderArea()
    await waitFor(() => expect(useChartViewStore.getState().isLoaded).toBe(true))
    await waitFor(() => expect(refitCount()).toBe(1))
    const line = createdCharts[0]?.series[0]

    // 1년과 3달은 둘 다 일봉이지만 봉 수가 달라 구간을 다시 맞춰야 함
    fireEvent.click(screen.getByRole('tab', { name: '1년' }))
    await waitFor(() => expect(refitCount()).toBe(2))
    fireEvent.click(screen.getByRole('tab', { name: '3달' }))
    await waitFor(() =>
      expect(chartRequests().some((path) => path.includes('count=65'))).toBe(true),
    )
    await waitFor(() => expect(refitCount()).toBe(3))

    expect(createdCharts).toHaveLength(1)
    expect(createdCharts[0]?.remove).not.toHaveBeenCalled()
    // 새 봉이 오기 전에 빈 자료로 지우지 않아 직전 그림이 남아 있음
    expect(line?.setData.mock.calls.every(([points]) => (points as unknown[]).length > 0)).toBe(
      true,
    )
  })

  it('한 탭의 봉을 받으면 나머지 간단 모드 탭(5년·전체 제외)을 미리 받아, 그 탭을 눌러도 다시 받지 않음', async () => {
    renderArea()
    await waitFor(() => expect(chartRequests()).toHaveLength(5))
    expect(chartRequests().map((path) => new URL(`http://x${path}`).search)).toEqual([
      '?market=KR&code=005930&resolution=MINUTE_3&count=500',
      '?market=KR&code=005930&resolution=MINUTE_5&count=300',
      '?market=KR&code=005930&resolution=MINUTE_30&count=200',
      '?market=KR&code=005930&resolution=DAY&count=65',
      '?market=KR&code=005930&resolution=DAY&count=250',
    ])

    fireEvent.click(screen.getByRole('tab', { name: '1년' }))
    await waitFor(() => expect(refitCount()).toBe(2))
    fireEvent.click(screen.getByRole('tab', { name: '장중' }))
    await waitFor(() => expect(refitCount()).toBe(3))

    expect(chartRequests()).toHaveLength(5)
  })

  it('가격 눈금은 원화면 소수점 없이 천 단위로 끊어 적고 음수 눈금은 적지 않음', async () => {
    renderArea()
    const line = await waitFor(() => {
      const series = createdCharts[0]?.series[0]
      expect(series?.createPriceLine).toHaveBeenCalled()
      return series
    })
    const format = line?.applyOptions.mock.calls
      .map(
        ([options]) =>
          (options as { priceFormat?: { formatter: (n: number) => string } }).priceFormat,
      )
      .find((priceFormat) => priceFormat !== undefined)
    expect(format?.formatter(192000)).toBe('192,000')
    // 눈금 여백 때문에 0 아래로 내려간 자리는 글자를 비움
    expect(format?.formatter(-10000)).toBe('')
    expect(format?.formatter(0)).toBe('0')
  })

  it('장중 탭은 거래일 구간을 알면 가로축을 장 마감까지 미리 잡고 처음 화면을 그 구간에 맞추며, 다른 탭에서는 자리를 비움', async () => {
    // 거래일은 00:03Z에 열려 00:15Z에 닫힘: 그 앞의 봉 둘은 구간 밖이라 처음 화면에 없음
    sessionsBody = {
      sessions: [
        {
          market: 'KR',
          session: 'REGULAR',
          isKnown: true,
          dayOpensAt: '2026-10-06T00:03:00Z',
          dayClosesAt: '2026-10-06T00:15:00Z',
        },
      ],
    }
    renderArea()
    const frame = await waitFor(() => {
      const series = createdCharts[0]?.series[1]
      expect(series?.setData).toHaveBeenCalled()
      return series
    })
    const kst = (hour: number, minute: number) => Date.UTC(2026, 9, 6, hour, minute) / 1000
    // 3분 간격의 값 없는 점 넷(09:03 ~ 09:12 한국 시간)으로 축의 자리를 잡음
    expect(frame?.setData.mock.calls.at(-1)?.[0]).toEqual([
      { time: kst(9, 3) },
      { time: kst(9, 6) },
      { time: kst(9, 9) },
      { time: kst(9, 12) },
    ])
    const line = createdCharts[0]?.series[0]
    await waitFor(() => {
      const points = line?.update.mock.calls.length
        ? null
        : (line?.setData.mock.calls.at(-1)?.[0] as { value: number }[])
      expect(points?.map((p) => p.value)).toEqual([100, 110, 105])
    })
    // 구간보다 앞선 봉 둘은 왼쪽 밖에 두고, 잡아 둔 봉 넷의 가장자리까지가 보이는 구간이라 선은 왼쪽 1/4만 차지함
    expect(createdCharts[0]?.setVisibleLogicalRange).toHaveBeenLastCalledWith({
      from: 1.5,
      to: 5.5,
    })

    fireEvent.click(screen.getByRole('tab', { name: '1년' }))
    await waitFor(() => expect(frame?.setData.mock.calls.at(-1)?.[0]).toEqual([]))
  })

  it('차트를 끌어 받은 봉의 왼쪽 끝에 가까워지면 더 과거를 한 번에 한 쪽씩 이어 받아 앞에 붙이고, 보던 자리는 그대로 둠', async () => {
    olderCursor = '2026-10-05T00:00:00Z'
    renderArea()
    await waitFor(() => expect(refitCount()).toBe(1))
    const chart = createdCharts[0]
    const moveTo = (from: number) => act(() => chart?.rangeListeners[0]?.({ from, to: from + 100 }))

    // 사용자가 옮기기 전에는 왼쪽 끝에 닿아 있어도 받지 않음
    moveTo(0)
    expect(chartRequests().some((path) => path.includes('before='))).toBe(false)

    fireEvent.pointerMove(screen.getByTestId('price-chart'), { buttons: 1 })
    moveTo(100)
    expect(chartRequests().some((path) => path.includes('before='))).toBe(false)
    moveTo(10)
    await waitFor(() => {
      const points = chart?.series[0]?.setData.mock.calls.at(-1)?.[0] as { value: number }[]
      expect(points.map((p) => p.value)).toEqual([90, 100, 110, 105])
    })
    expect(
      chartRequests().filter((path) => path.includes('before=2026-10-05T00%3A00%3A00Z')),
    ).toHaveLength(1)
    expect(refitCount()).toBe(1)

    // 이어 받은 쪽이 더 과거가 없다고 했으므로 다시 닿아도 받지 않음
    moveTo(0)
    expect(chartRequests().filter((path) => path.includes('before='))).toHaveLength(1)
  })

  it('종목을 바꾸면 새 봉이 오기 전에 앞 종목의 그림을 비움', async () => {
    renderArea()
    await waitFor(() => expect(refitCount()).toBe(1))
    const line = createdCharts[0]?.series[0]

    act(() => useStockStore.getState().select({ market: 'KR', code: '000660' }))

    expect(line?.setData.mock.calls.at(-1)?.[0]).toEqual([])
    expect(createdCharts).toHaveLength(1)
    await waitFor(() => expect(refitCount()).toBe(2))
  })

  it('설정을 읽기 전의 변경은 저장하지 않아 옛 설정을 기본값으로 덮지 않음', async () => {
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/session/chart-view') return status(503)
      return status(404)
    })
    useChartViewStore.getState().reset()
    await act(() => useChartViewStore.getState().load())
    renderArea()
    fireEvent.click(screen.getByRole('tab', { name: '1주' }))
    await waitFor(() => expect(screen.getByText('차트 데이터를 불러오지 못했습니다')).toBeDefined())
    expect(requests.some((r) => r.method === 'PUT')).toBe(false)
  })
})
