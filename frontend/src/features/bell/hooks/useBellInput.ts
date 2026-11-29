import { useRef } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { bellApi } from '../api'
import { playBellSound } from '../sound'

// 한 번의 종 입력만 전송합니다. 기록은 요청을 처리한 서버 시각으로 확정됩니다.
export function useBellInput(room: Room, session: RoomSession, enabled: boolean) {
  const submitting = useRef(false)
  const mutation = useGameMutation(room.code, session, () =>
    bellApi.ring(room.code, session, room.gameNumber),
  )

  async function ring() {
    if (!enabled || submitting.current || mutation.isPending) {
      return
    }
    submitting.current = true
    try {
      // 효과음 준비가 기록을 늦추지 않도록 요청부터 보냅니다.
      const response = mutation.mutateAsync()
      playBellSound()
      await response
    } catch {
      /* 오류 안내와 이미 기록됐는지 확인하는 조회는 공통 mutation이 담당합니다. */
    } finally {
      submitting.current = false
    }
  }

  return { ring, error: mutation.error, pending: mutation.isPending }
}
