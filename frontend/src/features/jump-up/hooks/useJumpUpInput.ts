import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { jumpTowerApi } from '../api'
import type { JumpDirection } from '../types'

interface JumpInput {
  direction: JumpDirection
  chargeMillis: number
  revision: number
}

// 점프 요청을 관리합니다. 결과(궤적·높이·차례)는 서버 응답으로만 화면에 반영합니다.
export function useJumpTowerInput(room: Room, session: RoomSession, canJump: boolean) {
  const submit = useSubmitLock()
  const mutation = useGameMutation(room.code, session, (input: JumpInput) =>
    jumpTowerApi.jump(room.code, session, { ...input, gameNumber: room.gameNumber }),
  )

  // 잠금으로 같은 revision의 점프를 두 번 보내지 않습니다. 누른 시간은 서버가 0~최대로 다시 보정합니다.
  async function jump(direction: JumpDirection, chargeMillis: number) {
    if (!canJump || mutation.isPending) {
      return
    }
    await submit(() =>
      mutation.mutateAsync({
        direction,
        chargeMillis: Math.round(chargeMillis),
        revision: room.revision,
      }),
    )
  }

  // 새 상태를 받은 뒤에는 이전 화면에서 난 오류를 숨깁니다.
  return { jump, pending: mutation.isPending, error: errorAtRevision(mutation, room.revision) }
}
