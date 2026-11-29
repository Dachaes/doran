import { useRef } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { memoryApi } from '../api'

export function useMemoryInput(room: Room, session: RoomSession, enabled: boolean) {
  const submitting = useRef(false)
  const mutation = useGameMutation(
    room.code,
    session,
    ({ index, revision }: { index: number; revision: number }) =>
      memoryApi.select(room.code, session, index, room.gameNumber, revision),
  )

  async function select(index: number) {
    // 렌더 전에 이어지는 클릭도 잠급니다. 카드는 서버의 공개 응답을 받은 뒤에만 뒤집습니다.
    if (!enabled || submitting.current || mutation.isPending) {
      return
    }
    submitting.current = true
    try {
      await mutation.mutateAsync({ index, revision: room.revision })
    } catch {
      /* 공통 mutation이 최신 상태를 조회하고, 화면에서 오류를 표시합니다. */
    } finally {
      submitting.current = false
    }
  }
  const error = room.revision === mutation.variables?.revision ? mutation.error : null
  return { select, error, pending: mutation.isPending }
}
