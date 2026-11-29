import { act, render, screen } from '@testing-library/react'
import { usePollStore } from '@renderer/data/stream/pollStore'
import { useStreamStore } from '@renderer/data/stream/store'
import { useIsFeedDelayed } from '@renderer/data/stream/useMarketStream'
import { useLiveQuote } from '@renderer/data/stream/useLivePrices'

const samsung = { market: 'KR', code: '005930' } as const

function Host() {
  const live = useLiveQuote(samsung)
  const isDelayed = useIsFeedDelayed(samsung)
  return (
    <div>
      <span data-testid="price">{live.quote?.last.amount ?? '-'}</span>
      <span data-testid="flags">{`${isDelayed}/${live.isFresh}`}</span>
    </div>
  )
}

describe('useLiveQuote · useIsFeedDelayed', () => {
  beforeEach(() => {
    useStreamStore.getState().reset()
    usePollStore.getState().reset()
  })

  it('구독이 거절된 종목은 연결이 살아 있어도 지연이고, 폴링 값이 있으면 그 값이 신선한 값으로 보임', () => {
    render(<Host />)
    act(() => {
      useStreamStore.getState().setConnection('open')
      useStreamStore.getState().setWatched([samsung])
      useStreamStore.getState().applyMessages([
        { type: 'feedState', feedState: { isLive: true, unavailableSymbols: [] } },
        {
          type: 'quote',
          symbol: samsung,
          quote: { last: { amount: '74300', currency: 'KRW' }, asOf: '2026-10-07T00:00:00Z' },
        },
      ])
    })
    expect(screen.getByTestId('price').textContent).toBe('74300')
    expect(screen.getByTestId('flags').textContent).toBe('false/true')

    act(() =>
      useStreamStore
        .getState()
        .applyMessages([
          { type: 'feedState', feedState: { isLive: true, unavailableSymbols: [samsung] } },
        ]),
    )
    expect(screen.getByTestId('flags').textContent).toBe('true/false')

    act(() =>
      usePollStore.getState().setPolled('KR:005930', {
        quote: {
          symbol: samsung,
          last: { amount: '74500', currency: 'KRW' },
          asOf: '2026-10-07T00:00:05Z',
        },
        orderBook: null,
      }),
    )
    expect(screen.getByTestId('price').textContent).toBe('74500')
    expect(screen.getByTestId('flags').textContent).toBe('true/true')
  })

  it('스트림은 살아 있는데 체결이 아직 없으면(휴장) 한 번 받아 둔 값을 보이되 신선한 값으로 치지 않고, 체결이 오면 그 값으로 바뀜', () => {
    render(<Host />)
    act(() => {
      useStreamStore.getState().setConnection('open')
      useStreamStore.getState().setWatched([samsung])
      useStreamStore
        .getState()
        .applyMessages([{ type: 'feedState', feedState: { isLive: true, unavailableSymbols: [] } }])
    })
    expect(screen.getByTestId('price').textContent).toBe('-')

    act(() =>
      usePollStore.getState().setSeeded('KR:005930', {
        quote: {
          symbol: samsung,
          last: { amount: '179400', currency: 'KRW' },
          asOf: '2026-11-27T11:00:00Z',
        },
        orderBook: null,
      }),
    )
    expect(screen.getByTestId('price').textContent).toBe('179400')
    expect(screen.getByTestId('flags').textContent).toBe('false/false')

    act(() =>
      useStreamStore.getState().applyMessages([
        {
          type: 'quote',
          symbol: samsung,
          quote: { last: { amount: '180000', currency: 'KRW' }, asOf: '2026-11-30T00:00:01Z' },
        },
      ]),
    )
    expect(screen.getByTestId('price').textContent).toBe('180000')
    expect(screen.getByTestId('flags').textContent).toBe('false/true')
  })
})
