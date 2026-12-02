import { useMutation, useQueryClient } from '@tanstack/react-query'
import { roomApi } from '../api/roomApi'
import { receiveRoom } from '../model/roomCache'
import type { Room, RoomSession } from '../types'

// 일회성 게임 입력의 응답·실패 복구 정책을 공유합니다. 실패한 입력 자체는 재전송하지 않습니다.
export function useGameMutation<Input>(
  code: string,
  session: RoomSession,
  mutationFn: (input: Input) => Promise<Room>,
) {
  const client = useQueryClient()
  return useMutation({
    mutationFn,
    onSuccess: room => {
      receiveRoom(client, session, room)
    },
    // 응답 유실 여부를 한 번 확인합니다. 늦은 응답은 revision 검사로 최신 상태를 덮지 못합니다.
    onError: async () => {
      try {
        receiveRoom(client, session, await roomApi.state(code, session))
      } catch {
        /* 지속적인 연결 복구는 공통 방 연결 훅이 담당합니다. */
      }
    },
    retry: false,
  })
}

// 요청을 보낼 때 본 방 버전(revision)이 지금 화면의 버전과 같을 때만 오류를 돌려줍니다.
// 새 상태를 받은 뒤에는 이전 화면에서 난 오류(예: STALE_ROOM)를 숨기기 위해 씁니다.
// 입력값에 revision을 함께 넣어 mutateAsync를 호출해야 합니다.
export function errorAtRevision(
  mutation: { error: Error | null; variables?: { revision: number } },
  revision: number,
) {
  return mutation.variables?.revision === revision ? mutation.error : null
}
