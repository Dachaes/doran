import { expect, test } from '@playwright/test'
import { enterGame } from './helpers/game'

// 기권은 확인창을 거쳐 처리되고, 두 기기 모두 정상 종료와 같은 결과 화면과 재대결 버튼을 봅니다.
// 오델로 첫 판은 돌 수가 2:2라서 돌 개수로는 무승부지만, 기권하면 기권하지 않은 사람이 이겨야 합니다.
test('a player forfeits after confirming and both devices can start a rematch', async ({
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
    const hostResult = host.getByRole('region', { name: '게임 결과' })
    const guestResult = guest.getByRole('region', { name: '게임 결과' })
    const forfeit = guest.getByRole('button', { name: '기권하기', exact: true })

    // 확인창에서 "계속하기"를 누르면 아무 일도 일어나지 않습니다.
    await forfeit.click()
    const dialog = guest.getByRole('alertdialog', { name: '기권할까요?' })
    await expect(dialog).toBeVisible()
    await dialog.getByRole('button', { name: '계속하기', exact: true }).click()
    await expect(dialog).toHaveCount(0)
    await expect(guestResult).toHaveCount(0)

    // 확인창에서 기권하면 두 화면 모두 결과를 보여 줍니다.
    await forfeit.click()
    await dialog.getByRole('button', { name: '기권하기', exact: true }).click()
    await expect(hostResult.getByRole('heading')).toHaveText('승리했어요!')
    await expect(guestResult.getByRole('heading')).toHaveText('아쉽게 패배했어요')
    await expect(hostResult.getByText('지훈님이 기권해 이번 판이 끝났어요.')).toBeVisible()
    await expect(guestResult.getByText('내가 기권해 이번 판이 끝났어요.')).toBeVisible()
    // 끝난 판에는 기권 버튼이 없고, 보드도 더 둘 수 없습니다.
    await expect(host.getByRole('button', { name: '기권하기', exact: true })).toHaveCount(0)
    await expect(forfeit).toHaveCount(0)
    await expect(host.getByRole('button', { name: /놓을 수 있음/ })).toHaveCount(0)

    // 기존 재대결 흐름으로 다음 판을 시작하면 결과와 기권 표시가 사라지고 기권 버튼이 다시 보입니다.
    await host.getByRole('button', { name: '재대결 요청', exact: true }).click()
    await guest.getByRole('button', { name: '재대결 수락', exact: true }).click()
    await expect(hostResult).toHaveCount(0)
    await expect(guestResult).toHaveCount(0)
    await expect(forfeit).toBeVisible()
    await expect(host.getByRole('button', { name: '기권하기', exact: true })).toBeVisible()
    expect(errors).toEqual([])
  } finally {
    await hostContext.close()
    await guestContext.close()
  }
})
