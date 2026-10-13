import type { ApiUser } from '@renderer/generated/api-user'
import { useSessionStore } from '@renderer/data/store/session'

const walter: ApiUser = {
  userId: 'u_1',
  displayName: '월터',
  role: 'ADMIN',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}
const jimin: ApiUser = { ...walter, userId: 'u_2', displayName: '지민', role: 'MEMBER' }

describe('useSessionStore.applyIfCurrent', () => {
  beforeEach(() => useSessionStore.getState().signOut())

  it('같은 세대·같은 사용자일 때만 갱신하고, 로그아웃·다른 로그인 뒤의 늦은 응답은 버림', () => {
    const store = useSessionStore.getState()
    store.signIn(walter)
    const generation = useSessionStore.getState().generation
    expect(store.applyIfCurrent(generation, { ...walter, displayName: '월터W' })).toBe(true)
    expect(useSessionStore.getState().user?.displayName).toBe('월터W')

    store.signOut()
    store.signIn(jimin)
    expect(store.applyIfCurrent(generation, { ...walter, displayName: '월터X' })).toBe(false)
    expect(useSessionStore.getState().user).toEqual(jimin)
    // 세대가 같아도 다른 사용자 요약은 받지 않음
    expect(store.applyIfCurrent(useSessionStore.getState().generation, walter)).toBe(false)
  })
})
