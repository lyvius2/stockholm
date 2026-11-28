/** 지연 실행. 돌려주는 함수를 부르면 취소됨. 테스트가 시간을 손으로 돌릴 수 있게 주입받음. */
export type Scheduler = (task: () => void, delayMs: number) => () => void

export function timerScheduler(task: () => void, delayMs: number): () => void {
  const timer = setTimeout(task, delayMs)
  return () => clearTimeout(timer)
}
