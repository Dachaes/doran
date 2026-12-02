import { useRef } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { connectFourApi } from '../api'

// 열을 골라 말을 떨어뜨리는 요청을 관리합니다. 결과는 서버 응답으로만 화면에 반영합니다.
export function useConnectFourInput(room: Room, session: RoomSession, canMove: boolean) {
  const submitting = useRef(false)
  const move = useGameMutation(
    room.code,
    session,
    ({ col, revision }: { col: number; revision: number }) =>
      connectFourApi.drop(room.code, session, col, revision),
  )

  // React의 다음 렌더 전에 이어지는 클릭도 ref로 막아 같은 revision으로 두 번 보내지 않습니다.
  async function drop(col: number) {
    if (!canMove || submitting.current || move.isPending) {
      return
    }
    submitting.current = true
    try {
      await move.mutateAsync({ col, revision: room.revision })
    } catch {
      /* 오류는 화면에 표시하고 최신 상태 재조회는 공통 mutation이 처리합니다. */
    } finally {
      submitting.current = false
    }
  }

  // 새 상태를 받은 뒤에는 이전 화면에서 난 오류를 숨깁니다.
  const error = room.revision === move.variables?.revision ? move.error : null
  return { drop, pending: move.isPending, error }
}
