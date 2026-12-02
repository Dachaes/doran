import { expect, test } from '@playwright/test'
import type { Room } from '../../src/features/room/types'
import { readyAndStart, sessionOf } from './helpers/game'
import { controlRoomConnection } from './helpers/connection'

// 뱀은 서버가 150ms마다 움직이므로 결과는 실제 서버 규칙으로 정해집니다.
// 출발 위치가 정해져 있어, 누가 언제 어느 방향으로 꺾는지로 결과를 예측할 수 있습니다.
// - 방장은 (4,5)에서 오른쪽으로 출발해 위로 꺾으면 6칸 만에 위쪽 벽에 닿습니다.
// - 손님은 (15,14)에서 왼쪽으로 출발해 아래로 꺾으면 6칸 만에 아래쪽 벽에 닿습니다.
// - 꺾지 않으면 둘 다 16칸째에 맞은편 벽에 닿습니다.
test('desktop keyboard and mobile pad/swipe play server snake, pause, finish and rematch', async ({
  browser,
}) => {
  test.setTimeout(90000)
  const hostContext = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const guestContext = await browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
  })
  const host = await hostContext.newPage()
  const guest = await guestContext.newPage()
  const connection = await controlRoomConnection(guest)
  const errors: string[] = []
  host.on('pageerror', error => errors.push(error.message))
  guest.on('pageerror', error => errors.push(error.message))
  try {
    await host.goto('/')
    // 게임 목록은 개발 순서대로 표시하므로 일곱 번째(오목 다음, 커넥트 4 앞)에 있습니다.
    await expect(
      host.getByRole('region', { name: '게임 목록' }).getByRole('button').nth(6),
    ).toContainText('뱀 게임')
    await host.getByRole('button', { name: /뱀 게임/ }).click()
    await expect(host.getByText('뱀 게임 로비', { exact: true })).toBeVisible()
    await host.getByLabel('닉네임', { exact: true }).fill('민서')
    await host.getByRole('button', { name: '방 만들기', exact: true }).click()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    // 대기실 안내는 "초대 링크로 친구가 입장하면" 다음 줄에 같은 문단으로 이어지므로 일부만 비교합니다.
    await expect(host.getByText('3초 카운트다운 뒤 두 뱀이 동시에 출발해요.')).toBeVisible()
    const code = new URL(host.url()).pathname.split('/').at(-1)!
    await guest.goto(host.url())
    await expect(guest.getByText('둘이서, 뱀 게임', { exact: true })).toBeVisible()
    await guest.getByLabel('닉네임', { exact: true }).fill('지훈')
    await guest.getByRole('button', { name: '방 입장하기' }).click()
    await readyAndStart(host, guest)
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    for (const page of [host, guest]) {
      await expect(page.getByRole('group', { name: '뱀 경기장' })).toBeVisible()
      await expect(page.getByRole('button', { name: '위로', exact: true })).toBeEnabled()
    }
    const hostSession = await sessionOf(host, code)
    const guestSession = await sessionOf(guest, code)
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`/api/games/snake/rooms/${code}/state`, {
        headers: { Authorization: `Bearer ${hostSession.token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    const snakeOf = (room: Room, playerId: string) =>
      room.snake!.snakes.find(snake => snake.playerId === playerId)!

    // 1판: PC는 판을 누르지 않고 방향키로, 모바일은 화면 방향 버튼으로 위로 꺾습니다.
    // 방장이 벽에 훨씬 가까우므로 손님이 이깁니다.
    await host.keyboard.press('ArrowUp')
    await guest.getByRole('button', { name: '위로', exact: true }).click()
    // 방향은 HTTP가 아니라 이미 연결된 소켓으로 보냅니다.
    await expect.poll(() => connection.sentOfType('direction')).toBe(1)
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible({ timeout: 15000 })
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(guest.getByRole('heading', { name: '내가 이겼어요!' })).toBeVisible()
    await expect(host.getByRole('heading', { name: '지훈님이 이겼어요!' })).toBeVisible()
    const first = await state()
    expect(first.snake!.winnerPlayerId).toBe(guestSession.playerId)
    expect(snakeOf(first, hostSession.playerId).direction).toBe('UP')
    expect(snakeOf(first, hostSession.playerId).alive).toBe(false)
    expect(snakeOf(first, guestSession.playerId).direction).toBe('UP')
    expect(snakeOf(first, guestSession.playerId).body[0].y).toBeLessThan(14)
    // 결과가 나온 뒤에는 방향 버튼이 비활성화됩니다.
    await expect(guest.getByRole('button', { name: '위로', exact: true })).toBeDisabled()
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    await host.screenshot({ path: 'test-results/snake-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/snake-mobile.png', fullPage: true })
    await expect(
      host.getByText('출발 위치와 먹이를 초기화하고 카운트다운부터 다시 시작해요.', {
        exact: true,
      }),
    ).toBeVisible()

    // 2판: 재대결은 새 판으로 시작하고 지난 판의 방향 입력은 거절합니다.
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결 · 먼저 부딪히면 패배', { exact: true })).toBeVisible()
    // 카운트다운 중에 손님 연결이 끊기면 두 화면 모두 멈추고 서버 상태도 그대로 유지됩니다.
    await connection.block()
    await expect(host.getByText('지훈님의 연결을 기다리고 있어요.', { exact: true })).toBeVisible()
    await expect(
      host.getByText('경기를 잠시 멈췄어요. 돌아오면 멈춘 뱀과 먹이, 점수에서 이어갑니다.', {
        exact: true,
      }),
    ).toBeVisible()
    await expect(host.getByRole('button', { name: '위로', exact: true })).toBeDisabled()
    const paused = (await state()).snake!
    expect(paused.paused).toBe(true)
    expect(paused.countdownRemainingMillis).toBeGreaterThan(0)
    expect(paused.snakes.every(snake => snake.alive && snake.score === 0)).toBe(true)
    await host.waitForTimeout(500)
    expect((await state()).snake).toEqual(paused)
    const stale = await host.request.put(`/api/games/snake/rooms/${code}/direction`, {
      headers: { Authorization: `Bearer ${hostSession.token}` },
      data: { gameNumber: 1, direction: 'DOWN' },
    })
    expect(stale.status()).toBe(409)
    connection.allow()
    await guest.getByRole('button', { name: '다시 연결', exact: true }).click()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect(guest.getByRole('button', { name: '아래로', exact: true })).toBeEnabled()

    // 모바일은 판을 아래로 밀어 꺾습니다. 손님이 아래쪽 벽에 먼저 닿아 방장이 이깁니다.
    const board = (await guest.getByRole('group', { name: '뱀 경기장' }).boundingBox())!
    const touch = await guestContext.newCDPSession(guest)
    const touchAt = async (type: 'touchStart' | 'touchMove' | 'touchEnd', x = 0, y = 0) => {
      await touch.send('Input.dispatchTouchEvent', {
        type,
        touchPoints:
          type === 'touchEnd'
            ? []
            : [{ x: board.x + board.width * x, y: board.y + board.height * y }],
      })
    }
    const sentBeforeSwipe = connection.sentOfType('direction')
    await touchAt('touchStart', 0.5, 0.4)
    await touchAt('touchMove', 0.5, 0.6)
    await touchAt('touchEnd')
    await expect.poll(() => connection.sentOfType('direction')).toBe(sentBeforeSwipe + 1)
    await expect(host.getByRole('heading', { name: '내가 이겼어요!' })).toBeVisible({
      timeout: 15000,
    })
    await expect(guest.getByRole('heading', { name: '민서님이 이겼어요!' })).toBeVisible()
    const second = await state()
    expect(second.gameNumber).toBe(2)
    expect(second.snake!.winnerPlayerId).toBe(hostSession.playerId)
    expect(snakeOf(second, guestSession.playerId).direction).toBe('DOWN')

    // 결과는 퇴장·새로고침 후에도 남고, 정상 종료를 중단된 경기로 안내하지 않습니다.
    await guest.getByRole('button', { name: '로비로 돌아가기', exact: true }).click()
    await expect(host.getByRole('region', { name: '방 종료 안내' })).toBeVisible()
    await expect(
      host.getByText('마지막 보드를 보관했어요. 이 게임의 승패는 기록하지 않습니다.', {
        exact: true,
      }),
    ).toHaveCount(0)
    await host.reload()
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(host.getByRole('heading', { name: '내가 이겼어요!' })).toBeVisible()
    expect(errors).toEqual([])
  } finally {
    await hostContext.close()
    await guestContext.close()
  }
})
