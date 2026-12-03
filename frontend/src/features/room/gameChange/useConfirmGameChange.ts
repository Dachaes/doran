import { useMutation, useQueryClient } from '@tanstack/react-query'
import { roomApi } from '../api/roomApi'
import { receiveRoom } from '../model/roomCache'
import { navigate } from '../model/navigation'
import { roomPath } from '../model/gameType'
import type { GameType, RoomSession } from '../types'
import { adoptChangedGame } from './gameSwitch'

// 게임 선택 팝업의 "확인" 요청입니다. 다른 방 요청과 달리 응답이 다른 게임의 방이므로 공통 mutation을 쓰지 않습니다.
// 성공하면 참가 정보를 새 게임으로 옮기고 새 게임 대기실 주소로 이동합니다.
// 상대에게는 같은 변경이 WebSocket으로 전달되어 상대 화면도 같은 방식으로 이동합니다.
export function useConfirmGameChange(code: string, session: RoomSession, gameNumber: number) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (gameType: GameType) =>
      roomApi.confirmGameChange(code, session, gameNumber, gameType),
    onSuccess: room => {
      adoptChangedGame(client, code, session, room.gameType, room)
      // 소켓 알림이 먼저 도착해 이미 이동했다면 같은 주소로 다시 이동하지 않습니다.
      const path = roomPath(room.gameType, code)
      if (window.location.pathname !== path) {
        navigate(path, true)
      }
    },
    // 응답을 잃었을 수 있으므로 지금 게임의 상태를 한 번 확인합니다.
    // 실제로 바뀌었다면 이 조회는 실패하고, 바뀐 상태는 소켓 연결이 받아 이동을 처리합니다.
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
