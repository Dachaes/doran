import { useState } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { stackTowerApi } from '../api'
import type { HeldDrop } from '../model'

// 떨어뜨리기 요청을 관리합니다. 결과(잘림·차례·승패)는 서버 응답으로만 화면에 반영합니다.
// serverOffset은 기기 시각을 서버 시각으로 바꾸는 차이입니다. 화면이 움직이는 층을 그릴 때와 같은 값을 씁니다.
// held는 응답을 기다리는 동안 층을 누른 자리에 멈춰 그리기 위한 기록입니다(model.ts의 blockDrawTime).
export function useStackTowerInput(
  room: Room,
  session: RoomSession,
  dropCount: number,
  canDrop: boolean,
  serverOffset: number,
) {
  const submit = useSubmitLock()
  const [held, setHeld] = useState<HeldDrop | null>(null)
  const mutation = useGameMutation(room.code, session, (input: HeldDrop) =>
    stackTowerApi.drop(room.code, session, { ...input, gameNumber: room.gameNumber }),
  )

  // 잠금으로 같은 횟수의 입력을 두 번 보내지 않습니다. 서버도 dropCount로 중복을 거절합니다.
  async function drop() {
    if (!canDrop || mutation.isPending) {
      return
    }
    // 누른 순간의 서버 기준 시각입니다. 화면의 층 위치도 같은 시계(기기 시각 + serverOffset)로 그리므로,
    // 서버는 요청이 늦게 도착해도 "보고 누른 위치"로 판정할 수 있습니다. 믿어 줄 범위는 서버가 정합니다.
    const input = { dropCount, pressedAt: Math.round(Date.now() + serverOffset) }
    await submit(async () => {
      // 잠금을 얻은 입력만 기록합니다. 연타한 두 번째 입력이 멈춘 위치를 바꾸지 않게 하기 위해서입니다.
      setHeld(input)
      try {
        await mutation.mutateAsync(input)
      } catch (error) {
        // 서버가 받지 않았으면(차례 아님·늦은 입력·네트워크 오류) 멈춰 둔 층을 다시 움직입니다.
        // 받은 경우에는 떨어뜨린 횟수가 바뀌므로 지우지 않아도 blockDrawTime이 기록을 쓰지 않습니다.
        setHeld(null)
        throw error
      }
    })
  }

  // 새 상태(떨어뜨린 횟수가 바뀐 뒤)를 받으면 이전 화면에서 난 오류를 숨깁니다.
  const error = mutation.variables?.dropCount === dropCount ? mutation.error : null
  return { drop, pending: mutation.isPending, error, held }
}
