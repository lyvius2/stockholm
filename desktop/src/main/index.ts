import { join } from 'node:path'
import { BrowserWindow, Notification, app, ipcMain, nativeTheme, shell } from 'electron'
import type { ApiRequest, StreamSymbol } from '../preload/bridge'
import { DaemonApi } from './api'
import { DaemonProcess, probeDaemon } from './daemon'
import { ReaderWindow } from './reader'
import { DaemonStream } from './stream'
import { systemNoticesOf, type SystemNotice } from './systemNotice'

// 마법사·로그인은 폭 1100으로 시작하고, 메인이 열리면 넓힘
const WIZARD_SIZE = { width: 1100, height: 760 }
const MAIN_SIZE = { width: 1440, height: 900 }
const WINDOW_MIN_WIDTH = 1100
// 메인 화면의 최소 폭. 상단 바 1행(앱 이름·지수 셋·버튼 넷)이 평소 값으로 한 줄에 들어가는 폭을 재어 정함(약 1,390)
const MAIN_MIN_WIDTH = 1400
const WINDOW_MIN_HEIGHT = 720
const DAEMON_START_TIMEOUT_MS = 60_000

const dataDir = process.env['STOCKHOLM_DATA_DIR'] ?? join(app.getPath('appData'), 'Stockholm')
const daemonApi = new DaemonApi(dataDir)
const readerWindow = new ReaderWindow()
const daemonProcess = new DaemonProcess(join(process.resourcesPath, 'daemon'), dataDir)
// 실시간 스트림은 세션 토큰을 가진 main이 맺고, 받은 묶음은 열린 창 전부에 전달함
const daemonStream = new DaemonStream(() => daemonApi.authHeaders(), {
  messages: (messages) => {
    broadcast('stream:messages', messages)
    systemNoticesOf(messages, BrowserWindow.getFocusedWindow() !== null).forEach(showSystemNotice)
  },
  state: (state) => broadcast('stream:state', state),
})
// 로그아웃·만료·401로 세션이 끝나면 스트림을 닫고 창에 알려 로그인 모달로 돌아가게 함
daemonApi.onSessionEnded(() => {
  daemonStream.close()
  broadcast('session:ended', null)
})

function broadcast(channel: string, payload: unknown): void {
  for (const window of BrowserWindow.getAllWindows()) window.webContents.send(channel, payload)
}

// 창이 앞에 없을 때의 새 알림을 macOS 알림으로 띄움. 누르면 창을 앞으로 가져오고, 창이 없으면 새로 엶
function showSystemNotice(notice: SystemNotice): void {
  if (!Notification.isSupported()) return
  const shown = new Notification({ title: notice.title, body: notice.body })
  shown.on('click', () => {
    const window = BrowserWindow.getAllWindows()[0] ?? createMainWindow()
    if (window.isMinimized()) window.restore()
    window.show()
    window.focus()
  })
  shown.show()
}

function createMainWindow(): BrowserWindow {
  const window = new BrowserWindow({
    width: WIZARD_SIZE.width,
    height: WIZARD_SIZE.height,
    minWidth: WINDOW_MIN_WIDTH,
    minHeight: WINDOW_MIN_HEIGHT,
    show: false,
    titleBarStyle: 'hiddenInset',
    backgroundColor: nativeTheme.shouldUseDarkColors ? '#0f1418' : '#f3f5f7',
    webPreferences: {
      // 샌드박스 렌더러의 preload는 CommonJS여야 함(ESM preload는 sandbox 해제 필요)
      preload: join(import.meta.dirname, '../preload/index.cjs'),
      // 렌더러는 Node에 닿지 못함. preload가 노출하는 최소 API만 사용함
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  })

  window.once('ready-to-show', () => window.show())
  window.webContents.setWindowOpenHandler(({ url }) => {
    // 외부 링크는 기본 브라우저에서 열림. 메인 창 안에는 남의 페이지를 띄우지 않음(원문 읽기 창은 reader:open으로 따로 엶)
    void shell.openExternal(url)
    return { action: 'deny' }
  })

  const devServerUrl = process.env['ELECTRON_RENDERER_URL']
  if (devServerUrl !== undefined) {
    void window.loadURL(devServerUrl)
  } else {
    void window.loadFile(join(import.meta.dirname, '../renderer/index.html'))
  }
  return window
}

function registerIpc(): void {
  ipcMain.handle('daemon:status', () => probeDaemon())
  ipcMain.handle('theme:current', () => (nativeTheme.shouldUseDarkColors ? 'dark' : 'light'))
  ipcMain.handle('api:request', (_event, request: ApiRequest) => daemonApi.request(request))
  ipcMain.handle('session:has', () => daemonApi.hasSession())
  ipcMain.handle('session:clear', () => daemonApi.clearSession())
  ipcMain.handle('stream:subscribe', (_event, symbols: StreamSymbol[]) =>
    daemonStream.subscribe(symbols),
  )
  ipcMain.handle('stream:close', () => daemonStream.close())
  ipcMain.handle('stream:state', () => daemonStream.state())
  ipcMain.handle('reader:open', (_event, url: string) => readerWindow.open(url))
  ipcMain.handle('app:version', () => app.getVersion())
  ipcMain.handle('app:expand-for-main', (event) => {
    const window = BrowserWindow.fromWebContents(event.sender)
    if (window === null) return
    window.setMinimumSize(MAIN_MIN_WIDTH, WINDOW_MIN_HEIGHT)
    const { width, height } = window.getBounds()
    if (width < MAIN_SIZE.width || height < MAIN_SIZE.height) {
      window.setSize(Math.max(width, MAIN_SIZE.width), Math.max(height, MAIN_SIZE.height), true)
      window.center()
    }
  })
}

void app.whenReady().then(async () => {
  registerIpc()
  createMainWindow()
  const outcome = await daemonProcess.startIfNeeded()
  if (outcome === 'spawned') {
    daemonApi.forgetLocalToken()
    void (await import('./daemon')).waitForDaemon(DAEMON_START_TIMEOUT_MS)
  }
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createMainWindow()
  })
})

app.on('before-quit', () => {
  daemonStream.close()
  daemonProcess.stop()
})

// TODO(1단계 9번 후속): 창을 닫으면 메뉴바 트레이로 상주. 지금은 마지막 창을 닫으면 종료함
app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit()
})
