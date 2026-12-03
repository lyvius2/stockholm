/**
 * 공시·기사 원문을 앱의 읽기 창(팝업)에 띄움.
 * 읽기 창은 main이 preload 없이 따로 여는 창이라 원문 페이지가 앱의 API와 세션에 닿지 못함.
 */
export function openReader(url: string): void {
  void window.stockholm.reader.open(url)
}
