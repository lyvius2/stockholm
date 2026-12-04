import { useQueryClient } from '@tanstack/react-query'
import { useBrokerAccessStore } from '@renderer/data/store/brokerAccess'

/**
 * 토스가 접속을 거부하는 동안 상단 바 아래에 뜨는 배너.
 * 문구는 데몬이 준 사유(키 또는 허용 IP)이며, 다시 확인을 누르면 실패한 조회를 모두 다시 보냄.
 */
export function BrokerAccessBanner() {
  const message = useBrokerAccessStore((s) => s.denialMessage)
  const reset = useBrokerAccessStore((s) => s.reset)
  const queryClient = useQueryClient()
  if (message === null) return null
  const retry = () => {
    reset()
    void queryClient.invalidateQueries()
  }
  return (
    <div className="topbar-row restricted-banner" role="alert">
      <span>{message}</span>
      <button type="button" className="link" onClick={retry}>
        다시 확인
      </button>
    </div>
  )
}
