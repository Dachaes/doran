import { useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { stackTowerApi } from '../api'

interface DropInput {
  dropCount: number
}

// 떨어뜨리기 요청을 관리합니다. 결과(잘림·차례·승패)는 서버 응답으로만 화면에 반영합니다.
export function useStackTowerInput(
  room: Room,
  session: RoomSession,
  dropCount: number,
  canDrop: boolean,
) {
  const submit = useSubmitLock()
  const mutation = useGameMutation(room.code, session, (input: DropInput) =>
    stackTowerApi.drop(room.code, session, { ...input, gameNumber: room.gameNumber }),
  )

  // 잠금으로 같은 횟수의 입력을 두 번 보내지 않습니다. 서버도 dropCount로 중복을 거절합니다.
  async function drop() {
    if (!canDrop || mutation.isPending) {
      return
    }
    await submit(() => mutation.mutateAsync({ dropCount }))
  }

  // 새 상태(떨어뜨린 횟수가 바뀐 뒤)를 받으면 이전 화면에서 난 오류를 숨깁니다.
  const error = mutation.variables?.dropCount === dropCount ? mutation.error : null
  return { drop, pending: mutation.isPending, error }
}
