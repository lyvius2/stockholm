/**
 * "모달은 한 번에 하나" 규칙(11.3)의 연결 고리.
 * 모달을 가진 store마다 닫는 함수를 등록하고, 어떤 모달이든 열리는 순간 다른 store의 모달을 닫음.
 * store끼리 서로 import하지 않도록 여기서만 만남.
 */
type Closer = () => void

const closers = new Map<string, Closer>()

export function registerModalCloser(owner: string, close: Closer): void {
  closers.set(owner, close)
}

/** [except]를 제외한 나머지 store의 모달을 닫음. */
export function closeOtherModals(except: string): void {
  for (const [owner, close] of closers) if (owner !== except) close()
}
