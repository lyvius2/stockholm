import { create, type StoreApi, type UseBoundStore } from 'zustand'
import type { Client } from '../client/Client'
import { localClient } from '../client/LocalClient'

export interface UserSettingState<T extends object> {
  readonly view: T
  /** 데몬에서 한 번 읽었는지. 읽기 전에는 기본값으로 그리되 저장은 미룸. */
  readonly isLoaded: boolean
  /** 읽기가 실패했는지. 화면은 저장할 수 없는 상태임을 표시하고 조작을 잠글 수 있음. */
  readonly isLoadFailed: boolean
  /** 로그인 한 번이 한 세대. reset마다 올라가 이전 사용자의 늦은 응답·저장을 버림. */
  readonly generation: number
  load(client?: Client): Promise<void>
  /** 화면에 먼저 반영하고 데몬에 저장함. 저장은 한 번에 하나만 보내고, 보내는 동안의 변경은 마지막 값 하나로 뒤따라 보냄. */
  change(partial: Partial<T>, client?: Client): Promise<void>
  reset(): void
}

export interface UserSettingSpec<T extends object> {
  readonly defaultValue: T
  readonly fetch: (client: Client) => Promise<T>
  readonly save: (client: Client, view: T) => Promise<unknown>
}

/**
 * 동기화되는 사용자 설정 하나를 다루는 store를 만듦(차트 보기·패널 보기가 같은 규칙).
 * 로그인마다 읽고 로그아웃하면 비워 다음 사용자가 제 설정을 읽게 함.
 * 읽기 전의 변경은 저장하지 않음(옛 설정을 기본값으로 덮지 않게).
 */
export function createUserSettingStore<T extends object>(
  spec: UserSettingSpec<T>,
): UseBoundStore<StoreApi<UserSettingState<T>>> {
  return create<UserSettingState<T>>((set, get) => {
    let isSaving = false
    let hasPendingSave = false

    // 저장을 직렬화함. 전체 설정을 보내므로 병렬로 나가면 먼저 보낸 것이 나중에 처리돼 마지막 선택과 어긋날 수 있음.
    // 매 회차에 "지금" 읽은 사용자(세대)의 값을 보내므로, 이전 사용자의 밀린 저장은 reset 뒤 isLoaded가
    // 거짓이 되어 보내지 않고, 그 사이 로그인한 다음 사용자의 변경은 같은 루프가 이어서 보냄
    async function drainSaves(client: Client) {
      if (isSaving) {
        hasPendingSave = true
        return
      }
      isSaving = true
      try {
        do {
          hasPendingSave = false
          if (!get().isLoaded) continue
          await spec.save(client, get().view).catch(() => undefined)
        } while (hasPendingSave)
      } finally {
        isSaving = false
      }
    }

    return {
      view: spec.defaultValue,
      isLoaded: false,
      isLoadFailed: false,
      generation: 0,
      load: async (client = localClient) => {
        const generation = get().generation
        try {
          const view = await spec.fetch(client)
          // 읽는 동안 로그아웃·재로그인했으면 이전 사용자의 설정이라 버림
          if (get().generation !== generation) return
          set({ view, isLoaded: true, isLoadFailed: false })
        } catch {
          // 읽지 못하면 기본값으로 그림. isLoaded가 false이므로 저장은 하지 않음
          if (get().generation === generation) set({ isLoadFailed: true })
        }
      },
      change: async (partial, client = localClient) => {
        set((state) => ({ view: { ...state.view, ...partial } }))
        if (!get().isLoaded) return
        await drainSaves(client)
      },
      reset: () =>
        set((state) => ({
          view: spec.defaultValue,
          isLoaded: false,
          isLoadFailed: false,
          generation: state.generation + 1,
        })),
    }
  })
}
