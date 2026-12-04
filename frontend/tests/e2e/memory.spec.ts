import { expect, test, type Page } from '@playwright/test'
import type { Room } from '../../src/features/room/types'
import { fruits } from '../../src/features/memory/model'
import { readyAndStart, sessionOf } from './helpers/game'

test('two devices reveal cards, recover, score, finish and alternate the rematch starter', async ({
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
    await host.getByRole('button', { name: /카드 짝 맞추기/ }).click()
    await expect(host.getByText('카드 짝 맞추기 로비', { exact: true })).toBeVisible()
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
    const sessions = [await sessionOf(host, code), await sessionOf(guest, code)]
    const base = `/api/games/card-match/rooms/${code}`
    const state = async (): Promise<Room> => {
      const response = await host.request.get(`${base}/state`, {
        headers: { Authorization: `Bearer ${sessions[0].token}` },
      })
      expect(response.ok()).toBe(true)
      return response.json()
    }
    const card = (page: Page, index: number) =>
      page.getByRole('button', { name: new RegExp(`^${index + 1}번 카드,`) })
    let room = await state()
    const starter = room.memory!.startingPlayerId
    expect(room.memory!.cards.every(item => item.fruitId === null)).toBe(true)
    const activePage = () => (room.memory!.currentPlayerId === sessions[0].playerId ? host : guest)
    const choose = async (index: number) => {
      const selectedBy = room.memory!.currentPlayerId
      const page = activePage()
      const opponent = page === host ? guest : host
      await expect(card(page, index)).toBeEnabled()
      await expect(card(opponent, index)).toBeDisabled()
      const response = page.waitForResponse(
        response =>
          response.url().endsWith(`${base}/cards`) && response.request().method() === 'POST',
      )
      await card(page, index).click()
      const received = await response
      expect(received.ok()).toBe(true)
      room = await received.json()
      expect(room.memory!.cards[index].revealedByPlayerId).toBe(selectedBy)
      const fruit = room.memory!.cards[index].fruitId!
      const playerIndex = room.memory!.scores.findIndex(score => score.playerId === selectedBy)
      const color = playerIndex === 0 ? 'rgb(168, 114, 76)' : 'rgb(129, 105, 154)'
      const nickname = room.players.find(player => player.playerId === selectedBy)!.nickname
      for (const device of [host, guest]) {
        await expect(card(device, index)).toContainText(fruits[fruit].emoji)
        await expect(card(device, index)).toHaveAccessibleName(new RegExp(`${nickname}님이 뒤집음`))
        await expect(card(device, index).locator('span').nth(2)).toHaveCSS('border-color', color)
        await expect(device.getByRole('region', { name: `${nickname} 점수` })).toHaveCSS(
          'border-color',
          color,
        )
        await expect(card(device, index)).toBeDisabled()
      }
      return fruit
    }
    const deck: string[] = []
    // 실제 선택으로 배치를 기억합니다. 서버의 숨겨진 덱에 접근하는 테스트용 API는 사용하지 않습니다.
    for (let i = 0; i < 16; i += 2) {
      deck[i] = await choose(i)
      if (i === 0) {
        await guest.reload()
        await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
        await expect(card(guest, 0)).toContainText(fruits[room.memory!.cards[0].fruitId!].emoji)
        const recovered = await state()
        expect(recovered.memory).toEqual(room.memory)
        room = recovered
      }
      deck[i + 1] = await choose(i + 1)
      if (room.memory!.resolving) {
        const previousPlayer = room.memory!.currentPlayerId
        for (const device of [host, guest]) {
          await expect(
            device.getByRole('region', { name: '과일 카드 4×4' }).locator('button:enabled'),
          ).toHaveCount(0)
        }
        await expect.poll(async () => (await state()).memory!.resolving).toBe(false)
        room = await state()
        expect(room.memory!.currentPlayerId).not.toBe(previousPlayer)
        expect(room.memory!.cards[i].revealedByPlayerId).toBeNull()
        expect(room.memory!.cards[i + 1].revealedByPlayerId).toBeNull()
        for (const device of [host, guest]) {
          await expect(card(device, i)).toHaveAccessibleName(`${i + 1}번 카드, 뒷면`)
          await expect(card(device, i)).not.toContainText(
            fruits[deck[i] as keyof typeof fruits].emoji,
          )
        }
      }
    }
    expect(new Set(deck).size).toBe(8)
    for (let i = 0; i < 16; i++) {
      if (room.memory!.cards[i].matched) continue
      const partner = deck.lastIndexOf(deck[i])
      const player = room.memory!.currentPlayerId
      const score = room.memory!.scores.find(value => value.playerId === player)!.score
      await choose(i)
      await choose(partner)
      // 짝을 찾으면 같은 사람이 이어서 고릅니다. 마지막 짝으로 판이 끝나면 차례가 없습니다(null).
      expect(room.memory!.currentPlayerId).toBe(room.memory!.finished ? null : player)
      expect(room.memory!.scores.find(value => value.playerId === player)!.score).toBe(score + 1)
      await expect(card(host, i)).toHaveAccessibleName(new RegExp('짝 찾음'))
    }
    expect(room.status).toBe('finished')
    expect(room.memory!.remainingPairs).toBe(0)
    for (const page of [host, guest]) {
      await expect(page.getByRole('region', { name: '게임 결과' })).toBeVisible()
      await expect(
        page.getByText('카드를 새로 섞고, 직전 판의 후공부터 시작해요.', { exact: true }),
      ).toBeVisible()
      for (const score of room.memory!.scores) {
        const name = room.players.find(player => player.playerId === score.playerId)!.nickname
        await expect(page.getByRole('region', { name: `${name} 점수` })).toContainText(
          `${score.score}점`,
        )
      }
    }
    expect(await guest.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    await host.screenshot({ path: 'test-results/memory-desktop.png', fullPage: true })
    await guest.screenshot({ path: 'test-results/memory-mobile.png', fullPage: true })
    await guest.reload()
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(host.getByText('2번째 대결', { exact: true })).toBeVisible()
    room = await state()
    expect(room.memory!.startingPlayerId).not.toBe(starter)
    expect(room.memory!.scores.every(score => score.score === 0)).toBe(true)
    expect(
      room.memory!.cards.every(
        item => item.fruitId === null && !item.matched && item.revealedByPlayerId === null,
      ),
    ).toBe(true)
    await expect(card(activePage(), 0)).toBeEnabled()
    await card(activePage(), 0).focus()
    const keyboardResponse = activePage().waitForResponse(response =>
      response.url().endsWith(`${base}/cards`),
    )
    await activePage().keyboard.press('Enter')
    expect((await keyboardResponse).ok()).toBe(true)
    expect(errors).toEqual([])
  } finally {
    await desktop.close()
    await mobile.close()
  }
})
