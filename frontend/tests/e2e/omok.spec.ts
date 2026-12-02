import { expect, test, type Page } from '@playwright/test'
import type { Room, RoomSession } from '../../src/features/room/types'
import { readyAndStart, sessionOf } from './helpers/game'

// 두 기기(데스크톱 방장, 모바일 손님)로 쌍삼 옵션 동기화, 첫 수 후 잠금, 승리, 재대결 후 재선택을 확인합니다.
test('black chooses the double-three rule before the first move and chooses again after each rematch', async ({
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
    await host.getByRole('button', { name: /오목/ }).click()
    await expect(host.getByText('오목 로비', { exact: true })).toBeVisible()
    await host.getByLabel('닉네임', { exact: true }).fill('민서')
    await host.getByRole('button', { name: '방 만들기', exact: true }).click()
    await expect(host.getByRole('heading', { name: '친구를 기다리는 중' })).toBeVisible()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    const code = host.url().split('/').at(-1)!
    await guest.goto(host.url())
    await guest.getByLabel('닉네임', { exact: true }).fill('지훈')
    await guest.getByRole('button', { name: '방 입장하기' }).click()
    await readyAndStart(host, guest)
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect(host.getByRole('grid', { name: '오목 15 × 15 판' })).toBeVisible()

    const sessions: RoomSession[] = [await sessionOf(host, code), await sessionOf(guest, code)]
    const base = `/api/games/omok/rooms/${code}`
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`${base}/state`, {
        headers: { Authorization: `Bearer ${sessions[0].token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    // 반복 수순은 실제 착수 API로 둡니다. 모든 수는 서버 규칙 검증을 받습니다.
    const playByApi = async (moves: [number, number][]) => {
      for (const [row, col] of moves) {
        const room = await state()
        const active = room.players.find(player => player.color === room.omok!.currentTurn)!
        const session = sessions.find(value => value.playerId === active.playerId)!
        const response = await host.request.post(`${base}/moves`, {
          headers: { Authorization: `Bearer ${session.token}` },
          data: { row, col, revision: room.revision },
        })
        expect(response.ok()).toBe(true)
      }
    }
    const point = (page: Page, name: string) =>
      page.getByRole('button', { name: new RegExp(`^${name},`) })
    const rule = (page: Page) => page.getByRole('checkbox', { name: '쌍삼 허용' })

    // 1판: 방장이 흑입니다. 흑만 체크박스를 바꿀 수 있고, 기본값은 쌍삼 금지입니다.
    await expect(rule(host)).toBeEnabled()
    await expect(rule(host)).not.toBeChecked()
    await expect(rule(guest)).toBeDisabled()
    await expect(rule(guest)).not.toBeChecked()
    // 체크 상태는 서버 응답으로만 바뀌므로 check() 대신 클릭 후 두 화면의 반영을 기다립니다.
    await rule(host).click()
    await expect(rule(host)).toBeChecked()
    await expect(rule(guest)).toBeChecked()
    expect((await state()).omok!.allowDoubleThree).toBe(true)

    // 첫 수를 두면 규칙이 확정되고 두 화면 모두 체크박스 대신 적용 규칙을 보여줍니다.
    await expect(point(guest, 'H8')).toHaveAttribute('aria-disabled', 'true')
    const firstMove = host.waitForResponse(
      response =>
        response.url().endsWith(`${base}/moves`) && response.request().method() === 'POST',
    )
    await point(host, 'H8').click()
    expect((await firstMove).ok()).toBe(true)
    for (const page of [host, guest]) {
      await expect(point(page, 'H8')).toHaveAccessibleName('H8, 흑 돌, 마지막 수')
      await expect(page.getByText('적용 규칙 쌍삼 허용', { exact: true })).toBeVisible()
      await expect(rule(page)).toHaveCount(0)
    }

    // 흑이 가로 다섯 개(H8~L8)를 이어 승리합니다.
    await playByApi([
      [0, 0],
      [7, 8],
      [0, 1],
      [7, 9],
      [0, 2],
      [7, 10],
      [0, 3],
      [7, 11],
    ])
    await expect(host.getByRole('region', { name: '게임 결과' })).toContainText('승리했어요!')
    await expect(guest.getByRole('region', { name: '게임 결과' })).toContainText(
      '아쉽게 패배했어요',
    )
    await expect(point(guest, 'L8')).toHaveAccessibleName(/승리한 다섯 돌/)
    await expect(
      guest.getByText('흑백을 바꿔 시작하고, 새 흑이 첫 수 전에 쌍삼 규칙을 다시 정해요.', {
        exact: true,
      }),
    ).toBeVisible()
    // 모바일에서도 15줄 판이 화면 안에 들어와 가로 스크롤이 생기지 않습니다.
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    await host.screenshot({ path: 'test-results/omok-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/omok-mobile.png', fullPage: true })

    // 2판: 흑백이 바뀌어 손님이 흑입니다. 규칙은 기본값(금지)으로 돌아가고 손님이 다시 고릅니다.
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결', { exact: true })).toBeVisible()
    await expect(rule(guest)).toBeEnabled()
    await expect(rule(guest)).not.toBeChecked()
    await expect(rule(host)).toBeDisabled()
    await expect(rule(host)).not.toBeChecked()

    // 쌍삼 금지 판에서 흑이 H8에 두면 가로(F8·G8)와 세로(H6·H7) 열린 3이 동시에 생겨 거절됩니다.
    await playByApi([
      [7, 5],
      [0, 0],
      [7, 6],
      [0, 2],
      [5, 7],
      [0, 4],
      [6, 7],
      [0, 6],
    ])
    await expect(guest.getByText('적용 규칙 쌍삼 금지', { exact: true })).toBeVisible()
    await point(guest, 'H8').click()
    await expect(guest.getByRole('alert')).toHaveText('쌍삼 자리에는 둘 수 없어요.')
    await expect(point(guest, 'H8')).toHaveAccessibleName('H8, 빈 자리')

    // 키보드로도 둘 수 있습니다. 금수가 아닌 I8에 Enter로 착수합니다.
    await point(guest, 'I8').focus()
    const keyboardMove = guest.waitForResponse(response => response.url().endsWith(`${base}/moves`))
    await guest.keyboard.press('Enter')
    expect((await keyboardMove).ok()).toBe(true)
    await expect(point(host, 'I8')).toHaveAccessibleName('I8, 흑 돌, 마지막 수')
    expect(errors).toEqual([])
  } finally {
    await desktop.close()
    await mobile.close()
  }
})
