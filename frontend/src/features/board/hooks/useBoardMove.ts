import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import { useSubmitLock } from '../../room/hooks/useSubmitLock'
import type { Room, RoomSession } from '../../room/types'
import { boardApi, type BoardMove } from '../api'

// 착수 요청 하나를 보내는 mutation입니다. 화면에서 본 방 버전(revision)을 함께 보내
// 서버가 이미 바뀐 판에 대한 늦은 클릭을 STALE_ROOM으로 거절하게 합니다.
// 오목처럼 다른 요청과 잠금을 함께 써야 하는 화면은 이 mutation만 가져다 씁니다.
export function useBoardMoveMutation(room: Room, session: RoomSession) {
  return useGameMutation(
    room.code,
    session,
    ({ move, revision }: { move: BoardMove; revision: number }) =>
      boardApi.move(room.code, session, move, revision),
  )
}

// 착수만 있는 판 게임(오델로·커넥트 4)의 입력 훅입니다.
// 화면에서 본 버전과 위치만 보내고, 차례·뒤집기·착지 위치·종료는 서버가 최종 판정합니다.
export function useBoardMove(room: Room, session: RoomSession, canMove: boolean) {
  // 잠금으로 이어지는 클릭을 막아 같은 revision으로 두 번 보내지 않습니다.
  const submit = useSubmitLock()
  const mutation = useBoardMoveMutation(room, session)

  async function play(move: BoardMove) {
    if (!canMove || mutation.isPending) {
      return
    }
    await submit(() => mutation.mutateAsync({ move, revision: room.revision }))
  }

  // 새 상태를 받은 뒤에는 이전 화면에서 난 오류를 숨깁니다.
  return { play, pending: mutation.isPending, error: errorAtRevision(mutation, room.revision) }
}
