import { useCallback, useEffect, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { pongApi } from '../api'
import { roomApi } from '../../room/api/roomApi'
import { receiveRoom } from '../../room/model/roomCache'
import type { RoomSession } from '../../room/types'

// 최신 목표만 최대 초당 30번 전송합니다. 한 요청씩 처리해 느린 통신에서도 입력 순서가 뒤집히지 않습니다.
export function usePongInput(
  code: string,
  session: RoomSession,
  gameNumber: number,
  enabled: boolean,
) {
  const client = useQueryClient()
  const target = useRef<number | null>(null)
  const [error, setError] = useState<string | null>(null)
  const { gameType, playerId, token } = session
  useEffect(() => {
    target.current = null
    if (!enabled) {
      return
    }
    const currentSession = { gameType, playerId, token }
    const controller = new AbortController()
    let busy = false
    const timer = setInterval(async () => {
      if (busy || target.current === null) {
        return
      }
      const x = target.current
      target.current = null
      busy = true
      try {
        const updated = await pongApi.paddle(code, currentSession, gameNumber, x, controller.signal)
        if (!controller.signal.aborted) {
          receiveRoom(client, currentSession, updated)
          setError(null)
        }
      } catch (cause) {
        if (!controller.signal.aborted) {
          setError(cause instanceof Error ? cause.message : '패들 입력을 보내지 못했어요.')
          try {
            const updated = await roomApi.state(code, currentSession, controller.signal)
            if (!controller.signal.aborted) {
              receiveRoom(client, currentSession, updated)
            }
          } catch {
            /* 연결 복구는 공통 방 훅이 담당합니다. */
          }
        }
      } finally {
        busy = false
      }
    }, 34)
    return () => {
      clearInterval(timer)
      controller.abort()
      target.current = null
    }
  }, [client, code, gameType, playerId, token, gameNumber, enabled])
  const move = useCallback(
    (x: number) => {
      if (enabled) {
        target.current = x
      }
    },
    [enabled],
  )
  return { move, error }
}
