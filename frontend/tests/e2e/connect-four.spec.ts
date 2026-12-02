import { expect, test, type Page } from '@playwright/test'
import type { Room, RoomSession } from '../../src/features/room/types'
import { readyAndStart, sessionOf } from './helpers/game'

// 두 기기(데스크톱 방장, 모바일 손님)로 열 선택 착수, 키보드 착수, 승리 표시, 재대결 후 선공 교대,
// 가득 찬 열 거절을 확인합니다.
test('players drop pieces into columns, win with four in a row and swap colors on rematch', async ({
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
    await host.getByRole('button', { name: /커넥트 4/ }).click()
    await expect(host.getByText('커넥트 4 로비', { exact: true })).toBeVisible()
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
    await expect(host.getByRole('group', { name: '커넥트 4 7 × 6 판' })).toBeVisible()

    const sessions: RoomSession[] = [await sessionOf(host, code), await sessionOf(guest, code)]
    const base = `/api/games/connect-four/rooms/${code}`
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`${base}/state`, {
        headers: { Authorization: `Bearer ${sessions[0].token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    // 현재 차례인 참가자의 토큰으로 열을 골라 실제 착수 API에 보냅니다.
    const dropByApi = async (col: number) => {
      const room = await state()
      const active = room.players.find(player => player.color === room.connectFour!.currentTurn)!
      const session = sessions.find(value => value.playerId === active.playerId)!
      return host.request.post(`${base}/moves`, {
        headers: { Authorization: `Bearer ${session.token}` },
        data: { col, revision: room.revision },
      })
    }
    // 반복 수순은 실제 착수 API로 둡니다. 모든 수는 서버 규칙 검증을 받습니다.
    const playByApi = async (cols: number[]) => {
      for (const col of cols) {
        expect((await dropByApi(col)).ok()).toBe(true)
      }
    }
    const column = (page: Page, name: string) =>
      page.getByRole('button', { name: new RegExp(`^${name},`) })

    // 1판: 방장이 빨강(선공)입니다. 손님 화면의 열은 눌러도 반응하지 않습니다.
    await expect(column(guest, '4열')).toHaveAttribute('aria-disabled', 'true')
    await expect(column(host, '4열')).toHaveAttribute('aria-disabled', 'false')
    const firstMove = host.waitForResponse(
      response =>
        response.url().endsWith(`${base}/moves`) && response.request().method() === 'POST',
    )
    await column(host, '4열').click()
    expect((await firstMove).ok()).toBe(true)
    // 말은 맨 아래로 떨어지고, 두 화면 모두 같은 판을 보여 줍니다.
    for (const page of [host, guest]) {
      await expect(column(page, '4열')).toHaveAccessibleName(
        '4열, 아래부터 빨강, 5칸 남음, 마지막 수',
      )
    }

    // 키보드로도 둘 수 있습니다. 손님이 마지막 수의 열(4열)에서 → 키로 5열에 옮겨 Enter로 떨어뜨립니다.
    await column(guest, '4열').focus()
    await guest.keyboard.press('ArrowRight')
    await expect(column(guest, '5열')).toBeFocused()
    const keyboardMove = guest.waitForResponse(response => response.url().endsWith(`${base}/moves`))
    await guest.keyboard.press('Enter')
    expect((await keyboardMove).ok()).toBe(true)
    await expect(column(host, '5열')).toHaveAccessibleName(
      '5열, 아래부터 노랑, 5칸 남음, 마지막 수',
    )

    // 빨강이 맨 아래 1~4열을 가로로 이어 승리합니다. 마지막 수는 화면에서 클릭합니다.
    await playByApi([2, 4, 1, 4])
    await column(host, '1열').click()
    await expect(host.getByRole('region', { name: '게임 결과' })).toContainText('승리했어요!')
    await expect(guest.getByRole('region', { name: '게임 결과' })).toContainText(
      '아쉽게 패배했어요',
    )
    await expect(column(guest, '1열')).toHaveAccessibleName(/승리한 줄 포함/)
    await expect(column(guest, '5열')).not.toHaveAccessibleName(/승리한 줄 포함/)
    await expect(
      guest.getByText('재대결은 빨강·노랑을 바꿔, 직전 판의 노랑이 먼저 둬요.', { exact: true }),
    ).toBeVisible()
    // 모바일에서도 7열 판이 화면 안에 들어와 가로 스크롤이 생기지 않습니다.
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    // 마지막 말의 낙하 애니메이션이 끝난 모습을 남기도록 애니메이션을 완료 상태로 넘겨 찍습니다.
    await host.screenshot({
      path: 'test-results/connect-four-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await guest.screenshot({
      path: 'test-results/connect-four-mobile.png',
      fullPage: true,
      animations: 'disabled',
    })

    // 2판: 색이 바뀌어 손님이 빨강(선공)입니다.
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결', { exact: true })).toBeVisible()
    await expect(column(guest, '4열')).toHaveAccessibleName('4열, 비어 있음, 6칸 남음')
    await expect(column(guest, '4열')).toHaveAttribute('aria-disabled', 'false')
    await expect(column(host, '4열')).toHaveAttribute('aria-disabled', 'true')

    // 1열을 번갈아 가득 채우면(세로 네 개가 생기지 않음) 차례인 사람에게도 그 열은 막힙니다.
    await playByApi([0, 0, 0, 0, 0, 0])
    await expect(column(guest, '1열')).toHaveAccessibleName(
      '1열, 아래부터 빨강·노랑·빨강·노랑·빨강·노랑, 가득 참, 마지막 수',
    )
    await expect(column(guest, '1열')).toHaveAttribute('aria-disabled', 'true')
    await expect(column(guest, '2열')).toHaveAttribute('aria-disabled', 'false')
    // 화면을 우회해도 서버가 가득 찬 열을 거절합니다.
    const rejected = await dropByApi(0)
    expect(rejected.status()).toBe(400)
    expect((await rejected.json()).message).toBe('가득 찬 열에는 둘 수 없어요.')
    expect(errors).toEqual([])
  } finally {
    await desktop.close()
    await mobile.close()
  }
})
