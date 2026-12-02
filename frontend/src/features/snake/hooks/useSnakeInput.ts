import { useCallback, useEffect, useRef } from 'react'
import type { RoomClientMessage } from '../../room/realtime/protocol'
import type { SnakeDirection } from '../types'

// 방향 입력을 이미 연결된 WebSocket으로 보냅니다. HTTP 왕복이 없어 입력이 빨리 도착합니다.
// 서버가 정반대 방향·예약 초과를 걸러 내고 다음 전진에서 적용하므로, 이 훅은 응답을 기다리지 않습니다.
// revision이 바뀔 때(뱀이 한 칸 움직일 때)마다 중복 기록을 비워, 같은 키를 누르고 있어도
// 한 칸 사이에는 한 번만 보내고 다음 칸에서는 다시 보낼 수 있게 합니다.
export function useSnakeInput(
  gameNumber: number,
  revision: number,
  enabled: boolean,
  send: (message: RoomClientMessage) => boolean,
) {
  const lastSent = useRef<SnakeDirection | null>(null)

  useEffect(() => {
    lastSent.current = null
  }, [enabled, gameNumber, revision])

  return useCallback(
    (direction: SnakeDirection) => {
      if (!enabled || direction === lastSent.current) {
        return
      }
      // 연결이 준비되지 않아 못 보낸 입력은 쌓아 두지 않습니다. 다시 누르면 그때 보냅니다.
      if (send({ type: 'direction', gameNumber, direction })) {
        lastSent.current = direction
      }
    },
    [enabled, gameNumber, send],
  )
}
