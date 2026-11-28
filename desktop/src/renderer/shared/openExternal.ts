/**
 * 외부 주소를 기본 브라우저에서 열어 줌.
 * main의 setWindowOpenHandler가 새 창을 거부하고 shell.openExternal로 넘기므로 우리 창 안에 남의 페이지가 뜨지 않음.
 */
export function openExternal(url: string): void {
  window.open(url, '_blank', 'noopener')
}
