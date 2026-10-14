import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { assetsApi } from '@renderer/data/api/assets'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { openExternal } from '@renderer/shared/openExternal'

export const ASSETS_QUERY_PREFIX = ['assets'] as const
export const CONSENT_QUERY_KEY = ['assets', 'consent'] as const
export const ASSET_SNAPSHOT_QUERY_KEY = ['assets', 'snapshot'] as const

export function errorText(e: unknown): string {
  return e instanceof ApiError ? e.message : '데몬에 연결할 수 없습니다'
}

/**
 * 금융결제원 동의 상태와 시작·철회·재확인.
 * 동의 화면은 기본 브라우저에서 끝나고 콜백은 데몬이 받으므로, 화면은 돌아온 뒤 상태를 다시 묻는 길만 둠.
 */
export function useAssetConsent() {
  const queryClient = useQueryClient()
  const consent = useQuery({
    queryKey: CONSENT_QUERY_KEY,
    queryFn: () => assetsApi(localClient).consent(),
    retry: false,
  })
  const [message, setMessage] = useState<string | null>(null)

  // TanStack Query v5 의 focusManager 는 visibilitychange 만 들음.
  // 외부 브라우저에서 돌아올 때 Electron 창이 계속 보이면 그 이벤트가 없으므로 창 focus 에서 직접 다시 받음.
  useEffect(() => {
    const onFocus = () => void queryClient.invalidateQueries({ queryKey: CONSENT_QUERY_KEY })
    window.addEventListener('focus', onFocus)
    return () => window.removeEventListener('focus', onFocus)
  }, [queryClient])

  function recheck() {
    void queryClient.invalidateQueries({ queryKey: ASSETS_QUERY_PREFIX })
  }
  async function start() {
    try {
      const started = await assetsApi(localClient).startConsent()
      openExternal(started.authorizeUrl)
      setMessage(
        '브라우저에서 동의를 마치면 데몬이 결과를 받습니다. 끝난 뒤 "동의 확인"을 누르세요',
      )
    } catch (e) {
      setMessage(errorText(e))
    }
  }
  async function revoke() {
    try {
      await assetsApi(localClient).revokeConsent()
      setMessage('동의를 철회했습니다. 자산 조회가 꺼집니다')
      recheck()
    } catch (e) {
      setMessage(errorText(e))
    }
  }

  return { consent, message, start, revoke, recheck }
}
