import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { connectFourApi } from '../api'

// 열을 골라 말을 떨어뜨리는 요청을 관리합니다. 결과는 서버 응답으로만 화면에 반영합니다.
export function useConnectFourInput(room: Room, session: RoomSession, canMove: boolean) {
  const submit = useSubmitLock()
  const move = useGameMutation(
    room.code,
    session,
    ({ col, revision }: { col: number; revision: number }) =>
      connectFourApi.drop(room.code, session, col, revision),
  )

  // 잠금으로 이어지는 클릭을 막아 같은 revision으로 두 번 보내지 않습니다.
  async function drop(col: number) {
    if (!canMove || move.isPending) {
      return
    }
    await submit(() => move.mutateAsync({ col, revision: room.revision }))
  }

  // 새 상태를 받은 뒤에는 이전 화면에서 난 오류를 숨깁니다.
  return { drop, pending: move.isPending, error: errorAtRevision(move, room.revision) }
}
