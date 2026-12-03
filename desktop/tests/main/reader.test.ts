import { isReadableUrl } from '../../src/main/reader'

vi.mock('electron', () => ({ BrowserWindow: class {}, shell: {} }))

describe('isReadableUrl', () => {
  it('https 주소만 읽기 창에 띄움', () => {
    expect(isReadableUrl('https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261201900304')).toBe(true)
    expect(isReadableUrl('http://news.example/n1')).toBe(false)
    expect(isReadableUrl('file:///etc/passwd')).toBe(false)
    expect(isReadableUrl('javascript:alert(1)')).toBe(false)
    expect(isReadableUrl('주소 아님')).toBe(false)
  })
})
