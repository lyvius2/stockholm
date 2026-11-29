import { useEffect } from 'react'
import { useIsRestricted } from '@renderer/data/store/session'
import { localClient } from '../client/LocalClient'
import type { Client } from '../client/Client'
import { marketApi } from '../api/market'
import { portfolioApi } from '../api/portfolio'
import { useStockStore } from '../store/stock'
import { useStreamStore } from '../stream/store'

/** 종목 전환을 데몬에 알리는 디바운스. 설계상 2초. */
export const LAST_VIEWED_DEBOUNCE_MS = 2000
/** 종목 마스터에 아직 없는 종목의 이름을 다시 묻는 간격. 첫 동기화는 몇 분 걸림. */
export const SUMMARY_RETRY_MS = 30_000

/**
 * 로그인 동안 현재 종목을 다룸.
 * 들어오면 시작 종목 규칙으로 첫 종목을 받고, 종목이 바뀌면 요약을 받아 상단 바에 보이고
 * 실시간 구독을 그 종목으로 바꾸며 2초 디바운스로 직전 종목을 저장함.
 * 로그아웃하면 비움.
 */
export function useCurrentStock(
  isActive: boolean,
  client: Client = localClient,
  debounceMs: number = LAST_VIEWED_DEBOUNCE_MS,
  summaryRetryMs: number = SUMMARY_RETRY_MS,
): void {
  const current = useStockStore((s) => s.current)
  // 조회 제한 모드에서는 종목 시세를 구독하지 않음(지수 티커는 종목 없이도 전달됨)
  const restricted = useIsRestricted()

  useEffect(() => {
    if (!isActive) return undefined
    let isCancelled = false
    portfolioApi(client)
      .startStock()
      .then((start) => {
        if (!isCancelled) useStockStore.getState().start(start.symbol, start.reason)
      })
      .catch(() => {
        // 시작 종목을 받지 못하면 사용자가 검색으로 고름. 네 영역은 빈 채로 유지함
      })
    return () => {
      isCancelled = true
      useStockStore.getState().reset()
      useStreamStore.getState().setWatched([])
    }
  }, [isActive, client])

  useEffect(() => {
    if (!isActive || current === null) return undefined
    let isCancelled = false
    useStreamStore.getState().setWatched(restricted ? [] : [current])
    let retryTimer: ReturnType<typeof setTimeout> | undefined
    // 마스터에 아직 없으면 코드만 표시하다가, 종목 마스터 동기화가 끝나면 이름이 나오도록 다시 물음
    const loadSummary = () => {
      marketApi(client)
        .findStock(current)
        .then((summary) => {
          if (!isCancelled) useStockStore.getState().setSummary(summary)
        })
        .catch(() => {
          if (!isCancelled) retryTimer = setTimeout(loadSummary, summaryRetryMs)
        })
    }
    loadSummary()
    const timer = setTimeout(() => {
      void portfolioApi(client)
        .recordLastViewed(current)
        .catch(() => undefined)
    }, debounceMs)
    return () => {
      isCancelled = true
      clearTimeout(timer)
      clearTimeout(retryTimer)
    }
  }, [isActive, current, client, debounceMs, restricted, summaryRetryMs])
}
