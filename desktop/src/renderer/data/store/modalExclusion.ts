/**
 * "모달은 한 번에 하나" 규칙(11.3)의 연결 고리.
 * 모달을 가진 store 마다 닫는 함수를 등록하고, 어떤 모달이든 열리는 순간 다른 store 의 모달을 닫음.
 * store 끼리 서로 import 하지 않게 하려고 여기서만 만남.
 */
type Closer = () => void

const closers = new Map<string, Closer>()

export function registerModalCloser(owner: string, close: Closer): void {
  closers.set(owner, close)
}

/** [except] 를 뺀 나머지 store 의 모달을 닫음. */
export function closeOtherModals(except: string): void {
  for (const [owner, close] of closers) if (owner !== except) close()
}
