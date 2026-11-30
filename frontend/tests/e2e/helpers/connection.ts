import type { Page } from '@playwright/test'

// HTML/JS는 정상 제공하고 게임 소켓만 막아, 새로고침 후 앱은 열리지만 서버 연결은 실패하는 상황을 만듭니다.
export async function controlRoomConnection(page: Page) {
  let blocked = false
  // 브라우저가 서버로 보낸 소켓 메시지입니다. 게임 입력이 몇 번 전송됐는지 확인할 때 씁니다.
  const sent: string[] = []
  let disconnect = async () => {
    throw new Error('아직 연결된 소켓이 없습니다.')
  }
  await page.routeWebSocket('**/ws/games/*/rooms/*', async socket => {
    if (blocked) {
      await socket.close({ code: 4000 })
      return
    }
    const server = socket.connectToServer()
    // onMessage를 지정하면 자동 전달이 멈추므로 기록한 뒤 직접 서버로 넘깁니다.
    socket.onMessage(message => {
      sent.push(String(message))
      server.send(message)
    })
    disconnect = async () => {
      await Promise.all([socket.close({ code: 4000 }), server.close()])
    }
  })
  return {
    async block() {
      blocked = true
      await disconnect()
    },
    allow() {
      blocked = false
    },
    sentOfType(type: string) {
      return sent.filter(message => {
        try {
          return JSON.parse(message).type === type
        } catch {
          return false
        }
      }).length
    },
  }
}
