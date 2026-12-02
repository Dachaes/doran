import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { bellApi } from '../api'
import { playBellSound } from '../sound'

// 한 번의 종 입력만 전송합니다. 기록은 요청을 처리한 서버 시각으로 확정됩니다.
export function useBellInput(room: Room, session: RoomSession, enabled: boolean) {
  const submit = useSubmitLock()
  // revision은 서버로 보내지 않습니다. 어느 화면에서 보낸 입력의 오류인지 구분하기 위해 기록합니다.
  const mutation = useGameMutation<{ revision: number }>(room.code, session, () =>
    bellApi.ring(room.code, session, room.gameNumber),
  )

  async function ring() {
    if (!enabled || mutation.isPending) {
      return
    }
    await submit(async () => {
      // 효과음 준비가 기록을 늦추지 않도록 요청부터 보냅니다.
      const response = mutation.mutateAsync({ revision: room.revision })
      playBellSound()
      await response
    })
  }

  // 마감과 동시에 누른 경우처럼 화면보다 서버가 먼저 바뀐 경우의 오류는 새 상태를 받은 뒤 숨깁니다.
  return { ring, error: errorAtRevision(mutation, room.revision), pending: mutation.isPending }
}
