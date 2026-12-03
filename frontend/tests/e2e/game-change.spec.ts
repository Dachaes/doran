import { expect, test } from '@playwright/test'
import { enterGame, readyAndStart } from './helpers/game'

// 끝난 판에서 재대결 거절과 게임 변경(주도권 잡기 → 취소 → 다시 잡기 → 확인)이 두 기기에 같게 보이고,
// 확인하면 같은 방 코드로 두 사람 모두 새 게임 대기실에 들어가는지 확인합니다.
test('players can decline a rematch, then change the game and meet in the new waiting room', async ({
  browser,
}) => {
  const hostContext = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const guestContext = await browser.newContext({ viewport: { width: 390, height: 844 } })
  const host = await hostContext.newPage()
  const guest = await guestContext.newPage()
  const errors: string[] = []
  host.on('pageerror', error => errors.push(error.message))
  guest.on('pageerror', error => errors.push(error.message))
  try {
    await enterGame(host, guest)
    const code = new URL(host.url()).pathname.split('/').at(-1)!

    // 기권으로 첫 판을 빠르게 끝냅니다.
    await guest.getByRole('button', { name: '기권하기', exact: true }).click()
    await guest
      .getByRole('alertdialog', { name: '기권할까요?' })
      .getByRole('button', { name: '기권하기', exact: true })
      .click()
    await expect(host.getByRole('region', { name: '게임 결과' })).toBeVisible()
    await expect(guest.getByRole('region', { name: '게임 결과' })).toBeVisible()

    const button = (page: typeof host, name: string) =>
      page.getByRole('button', { name, exact: true })

    // 재대결 요청이 있는 동안에는 두 사람 모두 게임 변경을 누를 수 없고, 받은 사람은 수락/거절만 할 수 있습니다.
    await button(host, '재대결 요청').click()
    await expect(button(guest, '재대결 수락')).toBeEnabled()
    await expect(button(guest, '거절')).toBeEnabled()
    await expect(button(guest, '게임 변경')).toBeDisabled()
    await expect(button(host, '게임 변경')).toBeDisabled()
    await button(guest, '거절').click()
    await expect(host.getByText('지훈님이 재대결을 거절했어요.', { exact: true })).toBeVisible()
    await expect(button(host, '재대결 요청')).toBeEnabled()
    await expect(button(guest, '거절')).toHaveCount(0)

    // 먼저 누른 사람만 고르는 팝업을 보고, 상대는 기다리며 재대결과 게임 변경이 모두 막힙니다.
    await button(guest, '게임 변경').click()
    const picker = guest.getByRole('dialog', { name: '다음 게임 고르기' })
    await expect(picker).toBeVisible()
    // 지금 게임(오델로)은 목록에 없습니다.
    await expect(picker.getByRole('button', { name: '오델로' })).toHaveCount(0)
    await expect(picker.getByRole('button', { name: '확인', exact: true })).toBeDisabled()
    await expect(host.getByText('지훈님이 게임을 고르는 중…', { exact: true })).toBeVisible()
    await expect(button(host, '재대결 요청')).toBeDisabled()
    await expect(button(host, '게임 변경')).toBeDisabled()

    // 고르던 사람이 새로고침하면 연결이 한 번 끊기므로 서버가 주도권을 놓습니다.
    // 두 사람은 결과 화면에 남고, 연결 끊김으로 풀린 것이므로 "취소" 안내는 띄우지 않습니다.
    await guest.reload()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await expect(picker).toHaveCount(0)
    await expect(button(host, '게임 변경')).toBeEnabled()
    await expect(host.getByText('지훈님이 게임 변경을 취소했어요.', { exact: true })).toHaveCount(0)

    // 다시 주도권을 잡은 뒤 취소하면 상대에게 취소 안내를 보여 줍니다.
    await button(guest, '게임 변경').click()
    await expect(picker).toBeVisible()
    await picker.getByRole('button', { name: '취소', exact: true }).click()
    await expect(picker).toHaveCount(0)
    await expect(host.getByText('지훈님이 게임 변경을 취소했어요.', { exact: true })).toBeVisible()
    await expect(button(host, '게임 변경')).toBeEnabled()

    // 이번에는 방장이 오목을 골라 확인합니다.
    await button(host, '게임 변경').click()
    const hostPicker = host.getByRole('dialog', { name: '다음 게임 고르기' })
    await hostPicker.getByRole('button', { name: '오목' }).click()
    await expect(hostPicker.getByRole('button', { name: '오목' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    await hostPicker.getByRole('button', { name: '확인', exact: true }).click()

    // 같은 방 코드로 두 사람 모두 오목 대기실에 들어갑니다. 참가 정보도 새 게임 키로 옮겨집니다.
    const omokRoom = new RegExp(`/games/omok/room/${code}$`)
    await expect(host).toHaveURL(omokRoom)
    await expect(guest).toHaveURL(omokRoom)
    await expect(host.getByRole('heading', { name: '친구의 준비를 기다리는 중' })).toBeVisible()
    await expect(guest.getByRole('heading', { name: '준비를 눌러 주세요' })).toBeVisible()
    await expect(guest.getByText('흑(방장)이 쌍삼 규칙을 정하고 첫 수를 둬요.')).toBeVisible()
    for (const page of [host, guest]) {
      expect(
        await page.evaluate(
          roomCode => [
            sessionStorage.getItem(`nolja:room:othello:${roomCode}`),
            !!sessionStorage.getItem(`nolja:room:omok:${roomCode}`),
          ],
          code,
        ),
      ).toEqual([null, true])
    }

    // 새로고침해도 새 게임의 대기실로 복귀하고, 이후는 첫 판과 같이 준비 → 시작으로 진행합니다.
    await guest.reload()
    await expect(guest.getByRole('heading', { name: '준비를 눌러 주세요' })).toBeVisible()
    await expect(guest.getByText('실시간 연결됨', { exact: true })).toBeVisible()
    await readyAndStart(host, guest)
    await expect(host.getByRole('button', { name: '기권하기', exact: true })).toBeVisible()
    await expect(guest.getByRole('button', { name: '기권하기', exact: true })).toBeVisible()
    expect(errors).toEqual([])
  } finally {
    await Promise.all([hostContext.close(), guestContext.close()])
  }
})
