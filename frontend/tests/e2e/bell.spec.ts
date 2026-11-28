import { expect, test } from '@playwright/test'
import type { Room } from '../../src/features/room/types'
import { sessionOf } from './helpers/game'
import { controlRoomConnection } from './helpers/connection'

test('two devices count down, ring once, recover, see the same result and rematch', async ({
  browser,
}) => {
  test.setTimeout(60000)
  const hostContext = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const guestContext = await browser.newContext({
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    isMobile: true,
  })
  const host = await hostContext.newPage()
  const guest = await guestContext.newPage()
  const errors: string[] = []
  host.on('pageerror', error => errors.push(error.message))
  guest.on('pageerror', error => errors.push(error.message))
  const connection = await controlRoomConnection(guest)
  try {
    await host.goto('/')
    await host.getByRole('button', { name: /타이밍 벨/ }).click()
    await expect(host.getByText('타이밍 벨 로비', { exact: true })).toBeVisible()
    await host.getByLabel('닉네임', { exact: true }).fill('민서')
    await host.getByRole('button', { name: '방 만들기', exact: true }).click()
    await expect(host.getByRole('heading', { name: '친구를 기다리는 중' })).toBeVisible()
    await expect(host.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    const code = new URL(host.url()).pathname.split('/').at(-1)!
    await guest.goto(host.url())
    await expect(guest.getByText('둘이서, 타이밍 벨', { exact: true })).toBeVisible()
    await guest.getByLabel('닉네임', { exact: true }).fill('지훈')
    await guest.getByRole('button', { name: '방 입장하기' }).click()
    const hostBell = host.getByRole('button', { name: '종 치기', exact: true })
    const guestBell = guest.getByRole('button', { name: '종 치기', exact: true })
    await expect(host.getByRole('region', { name: '목표 시간' })).toBeVisible()
    await expect(hostBell).toBeDisabled()
    await expect(guestBell).toBeDisabled()
    await expect(host.getByText('목표 시간을 기억하세요', { exact: true })).toBeVisible()
    await expect(host.getByRole('status').filter({ hasText: /^3초$/ })).toBeVisible()
    await expect(host.getByRole('status').filter({ hasText: /^2초$/ })).toBeVisible()
    await expect(host.getByRole('status').filter({ hasText: /^1초$/ })).toBeVisible()
    await expect(host.getByText('시작!', { exact: true })).toBeVisible()
    await expect(hostBell).toBeEnabled()
    await expect(guestBell).toBeEnabled()
    await expect(host.getByRole('timer')).toHaveCount(0)
    await host.screenshot({ path: 'test-results/bell-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/bell-mobile.png', fullPage: true })
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )

    const hostSession = await sessionOf(host, code)
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`/api/games/timing-bell/rooms/${code}/state`, {
        headers: { Authorization: `Bearer ${hostSession.token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    const prepared = await state()
    await expect(guest.getByRole('region', { name: '목표 시간' })).toContainText(
      `${prepared.bell!.targetSeconds}초`,
    )
    await hostBell.click()
    await expect(hostBell).toBeDisabled()
    const first = await state()
    expect(first.bell!.results.find(result => result.playerId === hostSession.playerId)!.rang).toBe(
      true,
    )
    expect(first.bell!.results.every(result => result.elapsedMillis === null)).toBe(true)

    // 연결이 끊겨도 첫 기록을 유지하고, 복귀한 기기에서만 다음 입력을 허용합니다.
    await connection.block()
    await expect(host.getByText('지훈님의 연결을 기다리고 있어요.', { exact: true })).toBeVisible()
    expect((await state()).bell!.pausedAt).not.toBeNull()
    connection.allow()
    await guest.getByRole('button', { name: '다시 연결', exact: true }).click()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect(guestBell).toBeEnabled()
    await guestBell.tap()
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible()
    const ended = await state()
    expect(ended.bell!.results.every(result => result.rang)).toBe(true)
    for (const result of ended.bell!.results) {
      const name = ended.players.find(player => player.playerId === result.playerId)!.nickname
      const record = `${(result.elapsedMillis! / 1000).toFixed(3)}초`
      await expect(host.getByRole('region', { name: `${name} 기록` })).toContainText(record)
      await expect(guest.getByRole('region', { name: `${name} 기록` })).toContainText(record)
    }
    await guest.reload()
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결', { exact: true })).toBeVisible()
    await expect(hostBell).toBeDisabled()
    expect((await state()).bell!.results.every(result => !result.rang)).toBe(true)
    await expect(hostBell).toBeEnabled({ timeout: 7000 })
    // 포인터 외에 키보드도 같은 API로 입력되며, 상대가 안 누르면 자동으로 마감합니다.
    await hostBell.focus()
    await host.keyboard.press('Enter')
    await expect(hostBell).toBeDisabled()
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible({ timeout: 22000 })
    await expect(host.getByRole('heading', { name: '내가 이겼어요!' })).toBeVisible()
    await expect(guest.getByRole('region', { name: '지훈 기록' })).toContainText('미입력')
    guest.once('dialog', dialog => dialog.accept())
    await guest.getByRole('button', { name: '로비로 돌아가기', exact: true }).click()
    await expect(guest.getByRole('heading', { name: '오늘은 무엇을 할까요?' })).toBeVisible()
    await expect(host.getByRole('region', { name: '방 종료 안내' })).toBeVisible()
    expect(errors).toEqual([])
  } finally {
    await hostContext.close()
    await guestContext.close()
  }
})
