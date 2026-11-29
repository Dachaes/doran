import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { roomApi } from '../api/roomApi'
import { keepNewestRoom, receiveRoom, roomQueryKey } from '../model/roomCache'
import type { Room, RoomSession } from '../types'
import { useRoomConnection } from './useRoomConnection'
import { readRoomSnapshot } from '../recovery/recoveryStorage'

// 방 조회와 연결 수명만 관리합니다. 각 게임의 입력은 해당 게임의 훅이 담당합니다.
export function useRoom(code: string, session: RoomSession) {
  const client = useQueryClient()
  const queryKey = roomQueryKey(code, session.playerId, session.gameType)
  const connection = useRoomConnection(code, session)
  // 저장된 보드는 화면 표시용으로만 보관합니다. 서버 상태 캐시에 섞으면 손상된 버전 때문에 복구가 막힐 수 있습니다.
  const [recoveredRoom] = useState(() => readRoomSnapshot(code, session))
  const query = useQuery({
    queryKey,
    queryFn: async ({ signal }) => {
      const room = await roomApi.state(code, session, signal)
      return receiveRoom(client, session, room)
    },
    // 연결 직후 최신 보드도 WebSocket으로 받습니다. 타이머/포커스 변경에 따른 상태 조회는 하지 않습니다.
    enabled: false,
    retry: false,
    structuralSharing: (previous: unknown, incoming: unknown) =>
      keepNewestRoom(previous as Room | undefined, incoming as Room),
  })

  return { query, connection, room: query.data ?? recoveredRoom }
}
