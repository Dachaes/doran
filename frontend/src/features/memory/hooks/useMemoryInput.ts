import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { memoryApi } from '../api'

// 카드 선택 요청을 관리합니다. 카드는 서버의 공개 응답을 받은 뒤에만 뒤집습니다.
export function useMemoryInput(room: Room, session: RoomSession, enabled: boolean) {
  const submit = useSubmitLock()
  const mutation = useGameMutation(
    room.code,
    session,
    ({ index, revision }: { index: number; revision: number }) =>
      memoryApi.select(room.code, session, index, room.gameNumber, revision),
  )

  async function select(index: number) {
    if (!enabled || mutation.isPending) {
      return
    }
    await submit(() => mutation.mutateAsync({ index, revision: room.revision }))
  }

  return { select, error: errorAtRevision(mutation, room.revision), pending: mutation.isPending }
}
