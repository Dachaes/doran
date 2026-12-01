import { skipToken, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { keepNewestRoom, roomQueryKey } from '../model/roomCache'
import type { Room, RoomSession } from '../types'
import { useRoomConnection } from './useRoomConnection'
import { readRoomSnapshot } from '../recovery/recoveryStorage'

// 방 조회와 연결 수명만 관리합니다. 각 게임의 입력은 해당 게임의 훅이 담당합니다.
export function useRoom(code: string, session: RoomSession) {
  const queryKey = roomQueryKey(code, session.playerId, session.gameType)
  const connection = useRoomConnection(code, session)
  // 저장된 보드는 화면 표시용으로만 보관합니다. 서버 상태 캐시에 섞으면 손상된 버전 때문에 복구가 막힐 수 있습니다.
  const [recoveredRoom] = useState(() => readRoomSnapshot(code, session))
  // 이 쿼리는 서버에 직접 요청하지 않고 캐시를 읽기만 합니다.
  // 최신 상태는 WebSocket(연결 직후 전체 상태 포함)과 착수·재대결 HTTP 응답이 receiveRoom으로 캐시에 넣습니다.
  // skipToken은 '조회 함수 없음'을 뜻하므로 자동 조회·재시도·포커스 재조회가 일어나지 않습니다.
  // 조회 함수가 없어 데이터 종류를 추론할 수 없으므로 Room임을 직접 알려 줍니다.
  const { data } = useQuery<Room>({
    queryKey,
    queryFn: skipToken,
    // 캐시에 들어온 상태 객체를 그대로 화면에 넘기고, 이전 revision으로는 되돌리지 않습니다.
    structuralSharing: (previous: unknown, incoming: unknown) =>
      keepNewestRoom(previous as Room | undefined, incoming as Room),
  })

  return { connection, room: data ?? recoveredRoom }
}
