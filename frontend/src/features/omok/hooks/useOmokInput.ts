import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { omokApi } from '../api'
import type { Position } from '../types'

// 착수와 쌍삼 옵션 변경 요청을 한곳에서 관리합니다.
// 두 요청은 같은 방 revision을 바꾸므로, 하나가 처리 중이면 다른 하나도 보내지 않아 STALE_ROOM 충돌을 피합니다.
export function useOmokInput(
  room: Room,
  session: RoomSession,
  canMove: boolean,
  canChangeRule: boolean,
) {
  // 착수와 옵션 변경이 같은 잠금을 공유해 둘 중 하나만 처리 중이 됩니다.
  const submit = useSubmitLock()
  const move = useGameMutation(
    room.code,
    session,
    ({ position, revision }: { position: Position; revision: number }) =>
      omokApi.move(room.code, session, position, revision),
  )
  // revision은 서버로 보내지 않습니다. 어느 화면에서 난 오류인지 구분해 새 상태에서는 숨기기 위해 기록합니다.
  const option = useGameMutation(
    room.code,
    session,
    ({ allowDoubleThree }: { allowDoubleThree: boolean; revision: number }) =>
      omokApi.setOptions(room.code, session, allowDoubleThree, room.gameNumber),
  )
  const pending = move.isPending || option.isPending

  const play = (position: Position) =>
    canMove && !pending
      ? submit(() => move.mutateAsync({ position, revision: room.revision }))
      : undefined
  const setAllowDoubleThree = (allowDoubleThree: boolean) =>
    canChangeRule && !pending
      ? submit(() => option.mutateAsync({ allowDoubleThree, revision: room.revision }))
      : undefined

  // 새 상태를 받은 뒤에는 이전 화면에서 난 오류를 숨깁니다. 더 최근에 보낸 요청의 오류를 우선합니다.
  const moveError = errorAtRevision(move, room.revision)
  const optionError = errorAtRevision(option, room.revision)
  const error =
    move.submittedAt >= option.submittedAt ? (moveError ?? optionError) : (optionError ?? moveError)
  return { play, setAllowDoubleThree, pending, error }
}
