import { expect, test } from '@playwright/test'
import type { Room } from '../../src/features/room/types'
import { readyAndStart, sessionOf } from './helpers/game'
import { controlRoomConnection } from './helpers/connection'

test('desktop mouse and mobile drag play server pong, recover, finish and rematch', async ({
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
    // 개발 순서상 네 번째 게임입니다. 뒤에 카드 짝 맞추기와 오목이 추가되었습니다.
    await expect(
      host.getByRole('region', { name: '게임 목록' }).getByRole('button').nth(3),
    ).toContainText('퐁')
    await host.getByRole('button', { name: /퐁/ }).click()
    await expect(host.getByText('퐁 로비', { exact: true })).toBeVisible()
    await host.getByLabel('닉네임', { exact: true }).fill('민서')
    await host.getByRole('button', { name: '방 만들기', exact: true }).click()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    const code = new URL(host.url()).pathname.split('/').at(-1)!
    // 홈으로 나가도 다른 게임처럼 참가 중이던 퐁 방으로 돌아갈 수 있습니다.
    await host.goto('/')
    const resume = host.getByRole('region', { name: '이전 방 복귀', exact: true })
    await expect(resume).toContainText(`참가 중이던 퐁 방이 있어요. ${code}`)
    await resume.getByRole('button', { name: '이전 방으로 돌아가기', exact: true }).click()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await guest.goto(host.url())
    await expect(guest.getByText('둘이서, 퐁', { exact: true })).toBeVisible()
    await guest.getByLabel('닉네임', { exact: true }).fill('지훈')
    await guest.getByRole('button', { name: '방 입장하기' }).click()
    await readyAndStart(host, guest)
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    const hostCourt = host.getByRole('group', { name: '퐁 경기장' })
    const guestCourt = guest.getByRole('group', { name: '퐁 경기장' })
    await expect(hostCourt).toBeVisible()
    await expect(guestCourt).toBeVisible()
    for (const page of [host, guest]) {
      await expect(page.getByTestId('my-paddle')).toHaveAttribute('y', '936')
      await expect(page.getByTestId('opponent-paddle')).toHaveAttribute('y', '48')
    }
    const hostSession = await sessionOf(host, code)
    const guestSession = await sessionOf(guest, code)
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`/api/games/pong/rooms/${code}/state`, {
        headers: { Authorization: `Bearer ${hostSession.token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    expect((await state()).pong!.servingPlayerId).toBe(hostSession.playerId)
    // 클릭 없이 마우스 이동만으로 아래 패들이 움직이고 상대 화면의 위 패들에도 반영됩니다.
    const desktop = (await hostCourt.boundingBox())!
    await host.mouse.move(desktop.x + desktop.width * 0.85, desktop.y + desktop.height * 0.7)
    await expect.poll(async () => (await state()).pong!.paddles[0].x).toBeCloseTo(680, -1)
    await expect
      .poll(async () => Number(await host.getByTestId('my-paddle').getAttribute('x')))
      .toBeCloseTo(600, -1)
    await expect
      .poll(async () => Number(await guest.getByTestId('opponent-paddle').getAttribute('x')))
      .toBeCloseTo(600, -1)

    const mobile = (await guestCourt.boundingBox())!
    const touch = await guestContext.newCDPSession(guest)
    const touchAt = async (
      type: 'touchStart' | 'touchMove' | 'touchEnd' | 'touchCancel',
      x = 0,
      y = 0,
    ) => {
      await touch.send('Input.dispatchTouchEvent', {
        type,
        touchPoints:
          type === 'touchEnd' || type === 'touchCancel'
            ? []
            : [{ x: mobile.x + mobile.width * x, y: mobile.y + mobile.height * y }],
      })
    }
    // 패들 입력은 HTTP가 아니라 이미 연결된 소켓으로 보냅니다.
    await touchAt('touchStart', 0.2, 0.2)
    await touchAt('touchMove', 0.8, 0.2)
    await touchAt('touchEnd')
    expect(connection.sentOfType('paddle')).toBe(0)
    // 내 쪽을 누른 채 좌우로 이동합니다. 실제 터치 이벤트로 pointer capture와 스크롤 방지를 검증합니다.
    await touchAt('touchStart', 0.5, 0.8)
    await touchAt('touchMove', 0.8, 0.8)
    await expect.poll(async () => (await state()).pong!.paddles[1].x).toBeCloseTo(640, -1)
    await touchAt('touchEnd')
    await expect
      .poll(async () => Number(await guest.getByTestId('my-paddle').getAttribute('x')))
      .toBeCloseTo(560, -1)
    const releasedRequests = connection.sentOfType('paddle')
    expect(releasedRequests).toBeGreaterThan(0)
    await guestCourt.dispatchEvent('pointermove', {
      pointerId: 99,
      pointerType: 'touch',
      clientX: mobile.x,
      clientY: mobile.y + mobile.height * 0.8,
    })
    await expect.poll(async () => (await state()).pong!.paddles[1].x).toBeCloseTo(640, -1)
    expect(connection.sentOfType('paddle')).toBe(releasedRequests)
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    await host.screenshot({ path: 'test-results/pong-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/pong-mobile.png', fullPage: true })

    await connection.block()
    await expect(host.getByText('지훈님의 연결을 기다리고 있어요.', { exact: true })).toBeVisible()
    await expect(
      host.getByText('경기를 잠시 멈췄어요. 돌아오면 멈춘 공과 패들, 점수에서 이어갑니다.', {
        exact: true,
      }),
    ).toBeVisible()
    const paused = (await state()).pong!
    expect(paused.paused).toBe(true)
    await host.mouse.move(desktop.x, desktop.y)
    expect((await state()).pong).toEqual(paused)
    connection.allow()
    await guest.getByRole('button', { name: '다시 연결', exact: true }).click()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect.poll(async () => (await state()).pong!.paused).toBe(false)
    await guest.reload()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect(guestCourt).toBeVisible()

    // 두 패들을 서로 다른 끝에 두면 정상 서버 규칙으로 득점과 종료에 도달합니다.
    for (const [device, session, targetX] of [
      [host, hostSession, 720],
      [guest, guestSession, 80],
    ] as const) {
      const response = await device.request.put(`/api/games/pong/rooms/${code}/paddle`, {
        headers: { Authorization: `Bearer ${session.token}` },
        data: { gameNumber: 1, targetX },
      })
      expect(response.ok()).toBe(true)
    }
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible({ timeout: 40000 })
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(
      host.getByText('점수와 패들을 초기화하고 방장 서브로 다시 시작해요.', { exact: true }),
    ).toBeVisible()
    const ended = (await state()).pong!
    await expect(host.getByLabel('점수 (나:상대)')).toHaveText(
      `나 ${ended.paddles[0].score}:${ended.paddles[1].score} 상대`,
    )
    await expect(guest.getByLabel('점수 (나:상대)')).toHaveText(
      `나 ${ended.paddles[1].score}:${ended.paddles[0].score} 상대`,
    )
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결 · 7점 선취', { exact: true })).toBeVisible()
    const next = await state()
    expect(next.pong!.paddles.every(paddle => paddle.score === 0)).toBe(true)
    expect(next.pong!.servingPlayerId).toBe(hostSession.playerId)
    const stale = await host.request.put(`/api/games/pong/rooms/${code}/paddle`, {
      headers: { Authorization: `Bearer ${hostSession.token}` },
      data: { gameNumber: 1, targetX: 600 },
    })
    expect(stale.status()).toBe(409)
    // 재대결의 결과도 퇴장·새로고침 후 보존하며, 정상 종료를 중단된 경기로 안내하지 않습니다.
    for (const [device, session, targetX] of [
      [host, hostSession, 720],
      [guest, guestSession, 80],
    ] as const) {
      const response = await device.request.put(`/api/games/pong/rooms/${code}/paddle`, {
        headers: { Authorization: `Bearer ${session.token}` },
        data: { gameNumber: 2, targetX },
      })
      expect(response.ok()).toBe(true)
    }
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible({ timeout: 40000 })
    await guest.getByRole('button', { name: '로비로 돌아가기', exact: true }).click()
    await expect(host.getByRole('region', { name: '방 종료 안내' })).toBeVisible()
    await expect(
      host.getByText('마지막 보드를 보관했어요. 이 게임의 승패는 기록하지 않습니다.', {
        exact: true,
      }),
    ).toHaveCount(0)
    await host.reload()
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(host.getByRole('region', { name: '방 종료 안내' })).toBeVisible()
    expect(errors).toEqual([])
  } finally {
    await hostContext.close()
    await guestContext.close()
  }
})
