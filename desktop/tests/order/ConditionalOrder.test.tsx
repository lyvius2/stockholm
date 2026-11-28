import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiConditionalOrderRequest } from '@renderer/generated/api-conditional-order-request'
import type { ApiConditionalOrders } from '@renderer/generated/api-conditional-orders'
import { useOrderUiStore } from '@renderer/data/store/orderUi'
import { useStreamStore } from '@renderer/data/stream/store'
import { OrderModal } from '@renderer/features/order/OrderModal'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
// 만료일 검증(오늘 이후)에 걸리지 않도록 픽스처는 항상 30일 뒤 날짜를 사용함
const FUTURE_EXPIRE_DATE = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000)
  .toISOString()
  .slice(0, 10)

const openOrders: ApiConditionalOrders = {
  conditionalOrders: [
    {
      conditionalOrderId: 'C-1',
      createdAt: '2026-10-17T00:00:00Z',
      expireDate: FUTURE_EXPIRE_DATE,
      kind: 'LIMIT',
      quantity: '2',
      status: 'WATCHING',
      symbol: samsung,
      type: 'OCO',
      first: {
        isPriceTrigger: true,
        status: 'WATCHING',
        triggeredOrderId: null,
        triggerPrice: { amount: '80000', currency: 'KRW' },
        orderPrice: { amount: '79900', currency: 'KRW' },
      },
      second: {
        isPriceTrigger: true,
        status: 'WATCHING',
        triggeredOrderId: null,
        triggerPrice: { amount: '70000', currency: 'KRW' },
        orderPrice: { amount: '69900', currency: 'KRW' },
      },
    },
  ],
  nextCursor: null,
}

const singleOrder: ApiConditionalOrders = {
  conditionalOrders: [
    {
      conditionalOrderId: 'S-1',
      createdAt: '2026-10-17T00:00:00Z',
      expireDate: FUTURE_EXPIRE_DATE,
      kind: 'LIMIT',
      quantity: '1',
      status: 'WATCHING',
      symbol: samsung,
      type: 'SINGLE',
      first: {
        isPriceTrigger: true,
        status: 'WATCHING',
        triggeredOrderId: null,
        triggerPrice: { amount: '72000', currency: 'KRW' },
        orderPrice: { amount: '72100', currency: 'KRW' },
      },
      second: null,
    },
  ],
  nextCursor: null,
}

describe('조건주문 탭', () => {
  const requests: ApiRequest[] = []
  let registerReply: (
    body: ApiConditionalOrderRequest,
  ) => ReturnType<typeof ok> | Promise<ReturnType<typeof ok>>
  let listReply: ApiConditionalOrders

  beforeEach(() => {
    requests.length = 0
    useOrderUiStore.getState().reset()
    useStreamStore.getState().reset()
    listReply = openOrders
    registerReply = () => ok({ clientOrderId: 'x', state: 'REGISTERED', conditionalOrderId: 'C-9' })
    installBridge((request) => {
      requests.push(request)
      if (request.method === 'GET' && request.path.startsWith('/conditional-orders'))
        return ok(listReply)
      if (request.method === 'POST' && request.path === '/conditional-orders')
        return registerReply(request.body as ApiConditionalOrderRequest)
      if (request.method === 'POST' && request.path === '/conditional-orders/C-1/cancel')
        return ok({ state: 'CANCELED' })
      if (request.method === 'POST' && request.path.endsWith('/amend'))
        return ok({ clientOrderId: 'y', state: 'REGISTERED', conditionalOrderId: 'C-2' })
      return status(404)
    })
    act(() => useStreamStore.getState().setConnection('open'))
  })

  function renderConditional() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <OrderModal
          symbol={samsung}
          side="SELL"
          ticket={null}
          onClose={() => undefined}
          onPlaced={() => undefined}
        />
      </QueryClientProvider>,
    )
    fireEvent.click(screen.getByRole('tab', { name: '조건주문' }))
  }

  function fillOco() {
    fireEvent.change(screen.getByLabelText('타입'), { target: { value: 'OCO' } })
    fireEvent.change(screen.getByLabelText('수량 (주)'), { target: { value: '2' } })
    fireEvent.change(screen.getByLabelText('첫 번째 조건 (익절) 감시가'), {
      target: { value: '80000' },
    })
    fireEvent.change(screen.getByLabelText('첫 번째 조건 (익절) 주문 가격'), {
      target: { value: '79900' },
    })
    fireEvent.change(screen.getByLabelText('두 번째 조건 (손절) 감시가'), {
      target: { value: '70000' },
    })
    fireEvent.change(screen.getByLabelText('두 번째 조건 (손절) 주문 가격'), {
      target: { value: '69900' },
    })
  }

  it('OCO 는 두 조건 모두 매도로 잠기고, 첫 감시가가 둘째보다 낮으면 막으며, 등록은 확인 창을 거쳐 멱등 키와 함께 보냄', async () => {
    renderConditional()
    expect(await screen.findByText('열린 조건주문 1')).toBeDefined()
    fillOco()
    expect(screen.getByLabelText('첫 번째 조건 (익절) 방향')).toHaveProperty('disabled', true)
    expect(screen.getByLabelText('두 번째 조건 (손절) 방향')).toHaveProperty('value', 'SELL')

    fireEvent.change(screen.getByLabelText('첫 번째 조건 (익절) 감시가'), {
      target: { value: '60000' },
    })
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    expect((await screen.findByRole('alert')).textContent).toContain('첫 번째 감시가(익절)')
    expect(requests.some((r) => r.method === 'POST')).toBe(false)

    fireEvent.change(screen.getByLabelText('첫 번째 조건 (익절) 감시가'), {
      target: { value: '80000' },
    })
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    const confirm = screen.getByRole('alertdialog', { name: '조건주문 확인' })
    expect(confirm.textContent).toContain('매도 · 감시가 80,000원 → 주문 가격 79,900원')
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))

    await waitFor(() => expect(requests.some((r) => r.method === 'POST')).toBe(true))
    const body = requests.find((r) => r.method === 'POST')?.body as ApiConditionalOrderRequest
    expect(body.type).toBe('OCO')
    expect(body.quantity).toBe('2')
    expect(body.first).toEqual({
      side: 'SELL',
      triggerPrice: { amount: '80000', currency: 'KRW' },
      orderPrice: { amount: '79900', currency: 'KRW' },
    })
    expect(body.second?.side).toBe('SELL')
    expect(body.clientOrderId).toMatch(/^[0-9A-HJKMNP-TV-Z]{26}$/)
    expect(body.confirmedRules).toEqual([])
    expect((await screen.findByRole('status')).textContent).toContain(
      '조건주문이 등록되었습니다 · 조건주문번호 C-9',
    )
  })

  it('가드레일이 확인을 요구하면(428) 노트가 보이고, 같은 멱등 키로 규칙 이름을 붙여 다시 보냄', async () => {
    let calls = 0
    registerReply = () => {
      calls += 1
      return calls === 1
        ? status(428, {
            code: 'ConfirmationRequiredException',
            message: '확인 필요',
            notes: ['HighValueOrder: 1억원 이상 주문'],
          })
        : ok({ clientOrderId: 'x', state: 'PENDING', conditionalOrderId: null })
    }
    renderConditional()
    fillOco()
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    expect((await screen.findByText('HighValueOrder: 1억원 이상 주문')).textContent).toBeDefined()
    fireEvent.click(screen.getByRole('button', { name: '확인하고 조건주문 등록' }))

    await waitFor(() => expect(calls).toBe(2))
    const posts = requests.filter((r) => r.method === 'POST')
    const first = posts[0]?.body as ApiConditionalOrderRequest
    const second = posts[1]?.body as ApiConditionalOrderRequest
    expect(second.clientOrderId).toBe(first.clientOrderId)
    expect(second.confirmedRules).toEqual(['HighValueOrder'])
    expect((await screen.findByRole('status')).textContent).toContain('확인 중')
  })

  it('목록의 취소는 확인 한 번 뒤 보내고, 수정은 폼을 그 값으로 채워 amend 로 보냄', async () => {
    renderConditional()
    await screen.findByText('열린 조건주문 1')
    fireEvent.click(screen.getByRole('button', { name: '조건주문 C-1 취소' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 취소' }))
    await waitFor(() =>
      expect(requests.some((r) => r.path === '/conditional-orders/C-1/cancel')).toBe(true),
    )
    expect((await screen.findByText('취소됐습니다')).textContent).toBeDefined()

    fireEvent.click(screen.getByRole('button', { name: '조건주문 C-1 수정' }))
    expect(screen.getByLabelText('타입')).toHaveProperty('value', 'OCO')
    expect(screen.getByLabelText('타입')).toHaveProperty('disabled', true)
    expect(screen.getByLabelText('첫 번째 조건 (익절) 감시가')).toHaveProperty('value', '80000')
    fireEvent.change(screen.getByLabelText('첫 번째 조건 (익절) 감시가'), {
      target: { value: '81000' },
    })
    fireEvent.click(screen.getByRole('button', { name: '조건주문 수정' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 수정' }))
    await waitFor(() =>
      expect(requests.some((r) => r.path === '/conditional-orders/C-1/amend')).toBe(true),
    )
    const body = requests.find((r) => r.path === '/conditional-orders/C-1/amend')
      ?.body as ApiConditionalOrderRequest
    expect(body.first.triggerPrice.amount).toBe('81000')
    expect(body.expireDate).toBe(FUTURE_EXPIRE_DATE)
  })

  it('보내는 동안 탭이 잠기고, 응답이 없으면 탭을 오가도 같은 멱등 키로만 다시 보냄', async () => {
    let release: () => void = () => undefined
    const held = new Promise<void>((resolve) => {
      release = resolve
    })
    let calls = 0
    registerReply = async () => {
      calls += 1
      if (calls === 1) {
        await held
        throw new Error('IPC 끊김')
      }
      return ok({ clientOrderId: 'x', state: 'REGISTERED', conditionalOrderId: 'C-9' })
    }
    renderConditional()
    fillOco()
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    await waitFor(() => expect(calls).toBe(1))
    expect(screen.getByRole('tab', { name: '일반 주문' })).toHaveProperty('disabled', true)

    release()
    expect((await screen.findByRole('alert')).textContent).toContain('응답이 오지 않았습니다')
    expect(screen.getByRole('tab', { name: '일반 주문' })).toHaveProperty('disabled', false)
    fireEvent.click(screen.getByRole('tab', { name: '일반 주문' }))
    fireEvent.click(screen.getByRole('tab', { name: '조건주문' }))
    // 돌아와도 새 폼이 아니라 결과를 모르는 요청이 그대로 표시되고 등록 버튼은 없음
    expect(screen.queryByRole('button', { name: '조건주문 등록' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: '같은 요청으로 결과 확인' }))
    await waitFor(() => expect(calls).toBe(2))
    const posts = requests.filter((r) => r.method === 'POST')
    expect((posts[1]?.body as ApiConditionalOrderRequest).clientOrderId).toBe(
      (posts[0]?.body as ApiConditionalOrderRequest).clientOrderId,
    )
    expect((await screen.findByRole('status')).textContent).toContain('조건주문이 등록되었습니다')
    expect(Object.keys(useOrderUiStore.getState().pending)).toEqual([])
  })

  it('SINGLE 수정은 조회에 방향이 없어 사람이 고르기 전에는 보내지 않음', async () => {
    listReply = singleOrder
    renderConditional()
    await screen.findByText('열린 조건주문 1')
    fireEvent.click(screen.getByRole('button', { name: '조건주문 S-1 수정' }))
    expect(screen.getByLabelText('조건 방향')).toHaveProperty('value', '')
    fireEvent.click(screen.getByRole('button', { name: '조건주문 수정' }))
    expect((await screen.findByRole('alert')).textContent).toContain('방향을 고르세요')
    expect(requests.some((r) => r.path.endsWith('/amend'))).toBe(false)

    fireEvent.change(screen.getByLabelText('조건 방향'), { target: { value: 'BUY' } })
    fireEvent.click(screen.getByRole('button', { name: '조건주문 수정' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 수정' }))
    await waitFor(() => expect(requests.some((r) => r.path.endsWith('/amend'))).toBe(true))
    const body = requests.find((r) => r.path.endsWith('/amend'))?.body as ApiConditionalOrderRequest
    expect(body.first.side).toBe('BUY')
    expect(body.first.triggerPrice.amount).toBe('72000')
  })

  it('가드레일이 거부하면(422) 확인 창이 닫히고 등록 버튼이 잠기며, 입력을 고치면 풀림', async () => {
    registerReply = () =>
      status(422, {
        code: 'GuardrailViolationException',
        message: '위반',
        violations: ['ConditionalHighValue: 30억원 초과'],
      })
    renderConditional()
    fillOco()
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    fireEvent.click(screen.getByRole('button', { name: '조건주문 등록' }))
    expect((await screen.findByRole('alert')).textContent).toContain('ConditionalHighValue')
    expect(screen.queryByRole('alertdialog')).toBeNull()
    expect(screen.getByRole('button', { name: '조건주문 등록' })).toHaveProperty('disabled', true)
    fireEvent.change(screen.getByLabelText('수량 (주)'), { target: { value: '1' } })
    expect(screen.getByRole('button', { name: '조건주문 등록' })).toHaveProperty('disabled', false)
  })
})
