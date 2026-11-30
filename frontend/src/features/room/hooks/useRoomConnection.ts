import { useCallback, useEffect, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { isTerminalError, type RoomApiError } from '../api/request'
import { receiveRoom } from '../model/roomCache'
import { connectRoom } from '../realtime/connectRoom'
import type { ConnectionStatus, RoomClientMessage } from '../realtime/protocol'
import type { RoomSession } from '../types'
import { clearSession, saveSession } from '../model/session'

// 연결 상태는 React state, 보드는 React Query 캐시에 보관합니다.
// 전송 모듈은 이 훅이 넘긴 콜백을 호출할 뿐 React를 직접 알 필요가 없습니다.
export function useRoomConnection(code: string, session: RoomSession) {
  const client = useQueryClient()
  const [status, setStatus] = useState<ConnectionStatus>('connecting')
  const [error, setError] = useState<RoomApiError | null>(null)
  const [serverOffset, setServerOffset] = useState(0)
  const connection = useRef<ReturnType<typeof connectRoom> | null>(null)
  const { playerId, token, gameType } = session
  // 참가 정보는 바뀌지 않으므로 1초에 한 번만 저장합니다. 퐁처럼 상태가 잦은 게임에서 매번 쓰지 않게 합니다.
  const sessionSavedAt = useRef(0)

  useEffect(() => {
    // 다른 방·참가 정보로 바뀌면 첫 상태를 받자마자 새 참가 정보를 저장합니다.
    sessionSavedAt.current = 0
    const subscription = connectRoom({
      code,
      session: { playerId, token, gameType },
      onRoom: room => {
        receiveRoom(client, { playerId, token, gameType }, room)
        if (Date.now() - sessionSavedAt.current >= 1000) {
          saveSession(code, { playerId, token, gameType })
          sessionSavedAt.current = Date.now()
        }
        setServerOffset(Date.parse(room.serverTime) - Date.now())
      },
      onStatus: setStatus,
      onError: error => {
        setError(error)
        if (isTerminalError(error)) {
          clearSession(code, gameType)
        }
      },
    })
    connection.current = subscription
    return () => {
      subscription.dispose()
      connection.current = null
    }
  }, [client, code, playerId, token, gameType])

  // 게임 입력 함수는 렌더링마다 바뀌지 않게 고정해 입력 훅과 이벤트 등록이 매 프레임 다시 실행되지 않게 합니다.
  const send = useCallback(
    (message: RoomClientMessage) => connection.current?.send(message) ?? false,
    [],
  )

  return { status, error, serverOffset, send, retry: () => connection.current?.retry() }
}
