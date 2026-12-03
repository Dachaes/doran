import { useCallback, useEffect, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { isTerminalError, RoomApiError } from '../api/request'
import { roomApi } from '../api/roomApi'
import { receiveRoom } from '../model/roomCache'
import { connectRoom } from '../realtime/connectRoom'
import type { ConnectionStatus, RoomClientMessage } from '../realtime/protocol'
import type { GameType, Room, RoomSession } from '../types'
import { clearSession, saveSession } from '../model/session'
import { navigate } from '../model/navigation'
import { roomPath } from '../model/gameType'
import { adoptChangedGame } from '../gameChange/gameSwitch'
import { nextServerOffset } from '../model/serverClock'

// 상태가 몇 초에 한 번만 오는 게임도 있어서, 기준을 천천히 낮추는 것만으로는 기기 시계 변경을 따라가기 어렵습니다.
// 네트워크 지연이 1초 넘게 튀는 경우는 드무므로, 그보다 크게 작아진 표본은 시계가 바뀐 것으로 보고 바로 따릅니다.
const CLOCK_RESET_MS = 1000
const CLOCK_DECAY_MS = 0.5

// 연결 상태는 React state, 보드는 React Query 캐시에 보관합니다.
// 전송 모듈은 이 훅이 넘긴 콜백을 호출할 뿐 React를 직접 알 필요가 없습니다.
export function useRoomConnection(code: string, session: RoomSession) {
  const client = useQueryClient()
  const [status, setStatus] = useState<ConnectionStatus>('connecting')
  const [error, setError] = useState<RoomApiError | null>(null)
  const [serverOffset, setServerOffset] = useState(0)
  // 화면에 넘기는 값과 별개로, 소수점까지의 추정값을 렌더링 없이 보관합니다.
  const offsetEstimate = useRef<number | null>(null)
  const connection = useRef<ReturnType<typeof connectRoom> | null>(null)
  const { playerId, token, gameType } = session
  // 참가 정보는 바뀌지 않으므로 1초에 한 번만 저장합니다. 퐁처럼 상태가 잦은 게임에서 매번 쓰지 않게 합니다.
  const sessionSavedAt = useRef(0)

  useEffect(() => {
    // 다른 방·참가 정보로 바뀌면 첫 상태를 받자마자 새 참가 정보를 저장합니다.
    sessionSavedAt.current = 0
    offsetEstimate.current = null
    // 게임이 바뀐 방을 찾는 공개 조회를 화면을 떠날 때 취소하기 위한 신호입니다.
    const lookup = new AbortController()
    const subscription = connectRoom({
      code,
      session: { playerId, token, gameType },
      onRoom: room => {
        receiveRoom(client, { playerId, token, gameType }, room)
        if (Date.now() - sessionSavedAt.current >= 1000) {
          saveSession(code, { playerId, token, gameType })
          sessionSavedAt.current = Date.now()
        }
        // 메시지마다 지연이 달라 그대로 쓰면 카운트다운이 흔들립니다. 가장 빨리 도착한 상태를 기준으로 걸러 냅니다.
        // 밀리초 단위로 반올림해 같은 값이면 React가 다시 그리지 않게 합니다.
        const next = nextServerOffset(
          offsetEstimate.current,
          Date.parse(room.serverTime) - Date.now(),
          CLOCK_DECAY_MS,
          CLOCK_RESET_MS,
        )
        if (next !== null) {
          offsetEstimate.current = next
          setServerOffset(Math.round(next))
        }
      },
      onStatus: setStatus,
      // 방의 게임이 바뀌었으면 참가 정보를 새 게임으로 옮기고 새 게임 주소로 이동합니다.
      // 주소가 바뀌면 RoomRouter가 새 방 화면을 만들고, 그 화면이 새 게임 주소로 소켓을 다시 엽니다.
      onGameChange: room => {
        const current = { playerId, token, gameType }
        const move = (next: GameType, changedRoom?: Room) => {
          adoptChangedGame(client, code, current, next, changedRoom)
          navigate(roomPath(next, code), true)
        }
        if (room) {
          move(room.gameType, room)
          return
        }
        // 바뀐 상태를 받지 못한 경우입니다. 공개 조회로 지금 게임을 확인합니다.
        // 같은 게임이라고 답하거나 조회에 실패하면 옮길 곳이 없으므로 참여할 수 없는 방으로 안내합니다.
        roomApi
          .lookupInvite(code, lookup.signal)
          .then(preview => {
            if (preview.gameType === gameType) {
              throw new RoomApiError('선택한 게임의 방이 아닙니다.', 'GAME_TYPE_MISMATCH', 404)
            }
            move(preview.gameType)
          })
          .catch((error: unknown) => {
            // 화면을 떠나 조회를 취소했다면 아무것도 하지 않습니다.
            if (lookup.signal.aborted) {
              return
            }
            const failure =
              error instanceof RoomApiError
                ? error
                : new RoomApiError('방 정보를 확인할 수 없습니다.', 'GAME_TYPE_MISMATCH', 404)
            setError(failure)
            // 일시적인 네트워크 오류라면 참가 정보를 남겨 새로고침으로 다시 시도할 수 있게 합니다.
            if (isTerminalError(failure)) {
              clearSession(code, gameType)
            }
          })
      },
      onError: error => {
        setError(error)
        if (isTerminalError(error)) {
          clearSession(code, gameType)
        }
      },
    })
    connection.current = subscription
    return () => {
      lookup.abort()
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
