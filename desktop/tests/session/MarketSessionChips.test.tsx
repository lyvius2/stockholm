import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MarketSessionChips } from '@renderer/features/session/MarketSessionChips'
import { installBridge, ok, status } from '../support/bridge'

function renderChips() {
  const client = new QueryClient()
  return render(
    <QueryClientProvider client={client}>
      <MarketSessionChips isActive />
    </QueryClientProvider>,
  )
}

describe('MarketSessionChips', () => {
  it('시장별 세션 이름을 보이고, 달력을 모르는 시장은 휴장이 아니라 "—"로 둠', async () => {
    installBridge((request) =>
      request.path === '/market/sessions'
        ? ok({
            sessions: [
              { market: 'KR', session: 'REGULAR', isKnown: true },
              { market: 'US', session: 'CLOSED', isKnown: false },
            ],
          })
        : status(404),
    )
    renderChips()

    expect(await screen.findByText('KR 정규장')).toBeTruthy()
    expect(screen.getByText('US —')).toBeTruthy()
  })

  it('조회에 실패하면 두 칩 모두 "—"로 남음', async () => {
    installBridge(() => status(503))
    renderChips()

    expect(await screen.findByText('KR —')).toBeTruthy()
    expect(screen.getByText('US —')).toBeTruthy()
  })
})
