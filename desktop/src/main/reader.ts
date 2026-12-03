import { BrowserWindow, shell } from 'electron'

const READER_SIZE = { width: 1040, height: 820 }
// 앱의 세션(쿠키·저장소)과 섞이지 않게 따로 두는 메모리 세션. 창을 닫으면 남지 않음
const READER_PARTITION = 'reader'

/** 읽기 창에 띄워도 되는 주소인지. 공시·기사 원문은 모두 https임. */
export function isReadableUrl(url: string): boolean {
  try {
    return new URL(url).protocol === 'https:'
  } catch {
    return false
  }
}

/**
 * 공시·기사 원문을 띄우는 읽기 창.
 * 남의 페이지이므로 preload 없이 샌드박스에서 열어 앱의 API와 세션에 닿지 못하게 하고, 권한 요청은 모두 거절함.
 * 창은 하나만 두고 다른 원문을 열면 같은 창의 내용을 바꿈.
 */
export class ReaderWindow {
  private window: BrowserWindow | null = null

  open(url: string): void {
    if (!isReadableUrl(url)) return
    const window = this.window ?? this.create()
    this.window = window
    void window.loadURL(url)
    window.show()
    window.focus()
  }

  private create(): BrowserWindow {
    const window = new BrowserWindow({
      width: READER_SIZE.width,
      height: READER_SIZE.height,
      show: false,
      autoHideMenuBar: true,
      webPreferences: {
        partition: READER_PARTITION,
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
      },
    })
    const contents = window.webContents
    contents.session.setPermissionRequestHandler((_contents, _permission, callback) =>
      callback(false),
    )
    // 원문 안의 새 창 링크는 기본 브라우저로 보내 읽기 창이 늘어나지 않게 함
    contents.setWindowOpenHandler(({ url }) => {
      if (isReadableUrl(url)) void shell.openExternal(url)
      return { action: 'deny' }
    })
    contents.on('will-navigate', (event, url) => {
      if (!isReadableUrl(url)) event.preventDefault()
    })
    window.on('closed', () => {
      this.window = null
    })
    return window
  }
}
