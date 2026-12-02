import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { othelloApi } from '../api'
import type { Position } from '../types'

// 화면에서 본 버전과 좌표만 전송합니다. 차례·뒤집기·종료는 서버가 최종 판정합니다.
export function useOthelloInput(room: Room, session: RoomSession, enabled: boolean) {
  const submit = useSubmitLock()
  const mutation = useGameMutation(
    room.code,
    session,
    ({ position, revision }: { position: Position; revision: number }) =>
      othelloApi.move(room.code, session, position, revision),
  )

  async function play(position: Position) {
    if (!enabled || mutation.isPending) {
      return
    }
    await submit(() => mutation.mutateAsync({ position, revision: room.revision }))
  }

  // 새 보드를 받은 뒤에는 이전 버전에서 난 착수 오류를 숨깁니다.
  return { play, error: errorAtRevision(mutation, room.revision), pending: mutation.isPending }
}
