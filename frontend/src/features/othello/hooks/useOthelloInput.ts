import { useRef } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { othelloApi } from '../api'
import type { Position } from '../types'

// 화면에서 본 버전과 좌표만 전송합니다. 차례·뒤집기·종료는 서버가 최종 판정합니다.
export function useOthelloInput(room: Room, session: RoomSession, enabled: boolean) {
  const submitting = useRef(false)
  const mutation = useGameMutation(
    room.code,
    session,
    ({ position, revision }: { position: Position; revision: number }) =>
      othelloApi.move(room.code, session, position, revision),
  )

  async function play(position: Position) {
    // React의 다음 렌더 전에도 중복 클릭을 막습니다.
    if (!enabled || submitting.current || mutation.isPending) {
      return
    }
    submitting.current = true
    try {
      await mutation.mutateAsync({ position, revision: room.revision })
    } catch {
      /* 오류는 화면에 표시하고 상태 재조회는 공통 mutation이 처리합니다. */
    } finally {
      submitting.current = false
    }
  }

  // 새 보드를 받은 뒤에는 이전 버전에서 난 착수 오류를 숨깁니다.
  const error = room.revision === mutation.variables?.revision ? mutation.error : null
  return { play, error, pending: mutation.isPending }
}
