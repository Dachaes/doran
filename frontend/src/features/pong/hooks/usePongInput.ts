import { useCallback, useEffect, useRef } from 'react'
import type { RoomClientMessage } from '../../room/realtime/protocol'

// 화면 한 프레임(약 16ms)에 최대 한 번만 보냅니다. 그 사이의 입력은 마지막 목표 하나로 합칩니다.
const SEND_INTERVAL_MS = 16

// 패들 목표를 이미 연결된 WebSocket으로 보냅니다. HTTP 왕복과 응답 대기가 없어 입력 지연이 짧습니다.
// 서버는 목표만 저장하고 다음 tick에 이동·판정하므로, 이 훅은 응답을 기다리거나 상태를 고치지 않습니다.
export function usePongInput(
  gameNumber: number,
  enabled: boolean,
  send: (message: RoomClientMessage) => boolean,
) {
  const pending = useRef<number | null>(null)
  const lastSentX = useRef<number | null>(null)
  const lastSentAt = useRef(0)
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)

  useEffect(() => {
    // 입력이 막히거나 판이 바뀌면 대기 중인 목표를 버립니다. 서버도 일시정지 때 목표를 취소합니다.
    pending.current = null
    lastSentX.current = null
    return () => {
      clearTimeout(timer.current)
      timer.current = undefined
      pending.current = null
    }
  }, [enabled, gameNumber])

  const flush = useCallback(() => {
    timer.current = undefined
    const x = pending.current
    pending.current = null
    // 같은 목표를 반복해 보내지 않습니다. 연결이 준비되지 않아 못 보낸 목표는 쌓아 두지 않습니다.
    if (x === null || x === lastSentX.current) {
      return
    }
    if (send({ type: 'paddle', gameNumber, targetX: x })) {
      lastSentX.current = x
      lastSentAt.current = performance.now()
    }
  }, [gameNumber, send])

  return useCallback(
    (x: number) => {
      if (!enabled) {
        return
      }
      pending.current = x
      // 마지막 전송 후 16ms가 지났다면 바로, 아니면 남은 시간 뒤에 한 번 보냅니다.
      if (timer.current === undefined) {
        const wait = Math.max(0, lastSentAt.current + SEND_INTERVAL_MS - performance.now())
        timer.current = setTimeout(flush, wait)
      }
    },
    [enabled, flush],
  )
}
