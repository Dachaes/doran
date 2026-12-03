import { expect, test, type Page } from '@playwright/test'
import type { Room, RoomSession } from '../../src/features/room/types'
import { readyAndStart, sessionOf } from './helpers/game'

// 두 기기(데스크톱 방장, 모바일 손님)로 화면 절반 누르기·방향키 점프, 차례 밖 입력 무시, 양쪽 화면의 같은 HUD,
// 기권 결과와 재대결 후 1P 교대를 확인합니다. 발판 배치는 서버 난수라 점프 결과(안착·추락)는 서버 상태로 확인합니다.
test('players charge and release jumps, see the same tower and swap 1P on rematch', async ({
  browser,
}) => {
  test.setTimeout(60000)
  const desktop = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const mobile = await browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
  })
  const host = await desktop.newPage()
  const guest = await mobile.newPage()
  const errors: string[] = []
  host.on('pageerror', error => errors.push(error.message))
  guest.on('pageerror', error => errors.push(error.message))
  try {
    await host.goto('/')
    await host.getByRole('button', { name: /점프 타워/ }).click()
    await expect(host.getByText('점프 타워 로비', { exact: true })).toBeVisible()
    await host.getByLabel('닉네임', { exact: true }).fill('민서')
    await host.getByRole('button', { name: '방 만들기', exact: true }).click()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    const code = host.url().split('/').at(-1)!
    await guest.goto(host.url())
    await guest.getByLabel('닉네임', { exact: true }).fill('지훈')
    await guest.getByRole('button', { name: '방 입장하기' }).click()
    await readyAndStart(host, guest)
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()

    const sessions: RoomSession[] = [await sessionOf(host, code), await sessionOf(guest, code)]
    const base = `/api/games/jump-tower/rooms/${code}`
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`${base}/state`, {
        headers: { Authorization: `Bearer ${sessions[0].token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    const stage = (page: Page) => page.getByRole('group', { name: '점프 타워 게임 화면' })
    const height = (page: Page) => page.getByRole('region', { name: '현재 상황' })
    // 점프 재생(비행 + 안착 뒤 카메라 이동)이 끝날 때까지 기다립니다.
    const settle = async (room: Room) => {
      const jump = room.jumpTower!.lastJump!
      await host.waitForTimeout(jump.durationMillis + jump.settleMillis + 300)
    }

    // 1판: 방장이 1P로 먼저 뜁니다. 두 화면 모두 높이 0과 1P 차례를 보여 줍니다.
    await expect(height(host)).toContainText('높이 0')
    await expect(height(host)).toContainText('차례 1P 민서 (나)')
    await expect(height(guest)).toContainText('차례 1P 민서')
    await expect(guest.getByText('민서님의 차례예요.', { exact: true })).toBeVisible()

    // 시작 화면: 가운데 시작 발판, 1P 존(왼쪽)에 생긴 첫 발판, 지금 뛸 1P의 존 강조를 남깁니다.
    await host.screenshot({ path: 'test-results/jump-tower-start-desktop.png' })

    // 차례가 아닌 손님이 눌러도 요청을 보내지 않습니다.
    let guestRequests = 0
    guest.on('request', request => {
      if (request.url().endsWith(`${base}/jumps`)) {
        guestRequests++
      }
    })
    await stage(guest).tap({ position: { x: 40, y: 200 } })
    await guest.waitForTimeout(300)
    expect(guestRequests).toBe(0)

    // 방장이 화면 오른쪽 절반을 누르고 있으면 게이지가 차고, 떼면 그 시간과 방향으로 점프를 보냅니다.
    const box = (await stage(host).boundingBox())!
    await host.mouse.move(box.x + box.width * 0.8, box.y + box.height / 2)
    await host.mouse.down()
    await host.waitForTimeout(250)
    const meter = host.getByRole('meter', { name: '점프 힘' })
    expect(Number(await meter.getAttribute('aria-valuenow'))).toBeGreaterThan(10)
    const firstJump = host.waitForResponse(
      response =>
        response.url().endsWith(`${base}/jumps`) && response.request().method() === 'POST',
    )
    await host.mouse.up()
    const first: Room = await (await firstJump).json()
    const jumped = first.jumpTower!.lastJump!
    expect(jumped.direction).toBe('RIGHT')
    expect(jumped.chargeMillis).toBeGreaterThan(150)
    expect(jumped.chargeMillis).toBeLessThanOrEqual(600)
    await settle(first)

    // 재생이 끝나면 두 화면이 서버와 같은 높이를 보여 줍니다.
    let room = await state()
    for (const page of [host, guest]) {
      await expect(height(page)).toContainText(`높이 ${room.jumpTower!.height}`)
    }

    // 두 번째 점프: 지금 차례인 사람이 뜁니다. 방장은 ← 키를, 손님은 화면 왼쪽 탭을 씁니다.
    if (room.status === 'playing') {
      const hostTurn = room.jumpTower!.currentPlayerId === sessions[0].playerId
      const secondJump = (hostTurn ? host : guest).waitForResponse(response =>
        response.url().endsWith(`${base}/jumps`),
      )
      if (hostTurn) {
        await host.keyboard.down('ArrowLeft')
        await host.waitForTimeout(120)
        await host.keyboard.up('ArrowLeft')
      } else {
        await stage(guest).tap({ position: { x: 40, y: 200 } })
      }
      const second: Room = await (await secondJump).json()
      expect(second.jumpTower!.lastJump!.direction).toBe('LEFT')
      expect(second.jumpTower!.jumpCount).toBe(2)
      await settle(second)
      room = await state()
    }

    await host.screenshot({ path: 'test-results/jump-tower-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/jump-tower-mobile.png', fullPage: true })
    // 모바일에서도 게임 화면이 가로 스크롤 없이 들어옵니다.
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )

    // 아직 진행 중이면 손님이 기권해 판을 끝냅니다. 결과에는 최종 높이가 나옵니다.
    if (room.status === 'playing') {
      await guest.getByRole('button', { name: '기권하기', exact: true }).click()
      await guest
        .getByRole('alertdialog', { name: '기권할까요?' })
        .getByRole('button', { name: '기권하기', exact: true })
        .click()
    }
    const finalHeight = (await state()).jumpTower!.height
    for (const page of [host, guest]) {
      await expect(page.getByRole('region', { name: '게임 결과' })).toContainText(
        `최종 높이 ${finalHeight}`,
      )
    }

    // 2판: 1P·2P가 바뀌어 손님이 먼저 뜁니다.
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText(/^2번째 대결/)).toBeVisible()
    await expect(height(guest)).toContainText('차례 1P 지훈 (나)')
    await expect(height(host)).toContainText('높이 0')
    expect(errors).toEqual([])
  } finally {
    await desktop.close()
    await mobile.close()
  }
})
