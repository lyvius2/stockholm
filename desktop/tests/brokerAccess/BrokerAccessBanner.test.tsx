import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { localClient } from '@renderer/data/client/LocalClient'
import { useBrokerAccessStore } from '@renderer/data/store/brokerAccess'
import { useSessionStore } from '@renderer/data/store/session'
import { BrokerAccessBanner } from '@renderer/features/brokerAccess/BrokerAccessBanner'
import { installBridge, ok, status } from '../support/bridge'

const DENIED = {
  code: 'BrokerAccessDeniedException',
  message: '토스가 접속을 거부했습니다. 허용 IP 등록을 확인하세요(ip-not-allowed)',
}

function Chart() {
  const chart = useQuery({
    queryKey: ['chart'],
    queryFn: () => localClient.request<{ bars: number }>('GET', '/market/chart'),
    retry: false,
  })
  return <p>{chart.isSuccess ? `봉 ${chart.data.bars}개` : '차트 없음'}</p>
}

function renderWithBanner() {
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <BrokerAccessBanner />
      <Chart />
    </QueryClientProvider>,
  )
}

describe('토스 접속 거부 배너', () => {
  let isAllowed: boolean

  beforeEach(() => {
    isAllowed = false
    useBrokerAccessStore.getState().reset()
    installBridge(({ path }) => {
      if (path === '/market/chart') return isAllowed ? ok({ bars: 3 }) : status(503, DENIED)
      return status(503, { code: 'MarketDataUnavailableException', message: '시세가 없습니다' })
    })
  })

  it('토스가 접속을 거부하면 데몬이 준 사유를 배너로 알림', async () => {
    renderWithBanner()
    expect((await screen.findByRole('alert')).textContent).toContain(DENIED.message)
  })

  it('다른 이유의 실패에는 배너를 띄우지 않음', async () => {
    await expect(localClient.request('GET', '/market/movers')).rejects.toThrow('시세가 없습니다')
    expect(useBrokerAccessStore.getState().denialMessage).toBeNull()
  })

  it('다시 확인을 누르면 실패한 조회를 다시 보내고, 성공하면 배너가 사라짐', async () => {
    renderWithBanner()
    await screen.findByRole('alert')
    isAllowed = true
    fireEvent.click(screen.getByRole('button', { name: '다시 확인' }))
    expect(await screen.findByText('봉 3개')).toBeDefined()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('다시 확인을 눌러도 여전히 거부되면 배너가 다시 뜸', async () => {
    renderWithBanner()
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: '다시 확인' }))
    await waitFor(() => expect(screen.getByRole('alert')).toBeDefined())
  })

  it('거부됐던 경로가 다시 성공하면 누르지 않아도 배너가 사라짐', async () => {
    await expect(localClient.request('GET', '/market/chart')).rejects.toThrow()
    isAllowed = true
    await localClient.request('GET', '/market/chart')
    expect(useBrokerAccessStore.getState().denialMessage).toBeNull()
  })

  it('사용자가 바뀌면 앞 사용자의 거부 안내를 지움', async () => {
    await expect(localClient.request('GET', '/market/chart')).rejects.toThrow()
    useSessionStore.getState().signOut()
    expect(useBrokerAccessStore.getState().denialMessage).toBeNull()
  })
})
