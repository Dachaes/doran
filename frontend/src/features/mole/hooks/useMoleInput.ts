import { useRef, useState } from 'react'
import { useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { moleApi } from '../api'
import type { MoleState } from '../types'

// 같은 두더지의 중복 요청만 막고, 서로 다른 구멍은 응답을 기다리지 않고 입력할 수 있습니다.
export function useMoleInput(room: Room, session: RoomSession, game: MoleState, enabled: boolean) {
  const pending = useRef(new Set<string>())
  const [miss, setMiss] = useState<{ hole: number; at: number } | null>(null)
  const mutation = useGameMutation(
    room.code,
    session,
    ({ hole, moleId }: { hole: number; moleId: number | null }) =>
      moleApi.hit(room.code, session, hole, moleId, room.gameNumber),
  )

  async function whack(hole: number, clickedAt: number) {
    if (!enabled) {
      return
    }
    const target = game.holes[hole]
    if (target?.claimedBy) {
      return
    }
    const key = `${room.gameNumber}:${hole}:${target?.id ?? 'empty'}`
    if (pending.current.has(key)) {
      return
    }
    pending.current.add(key)
    if (!target) {
      setMiss({ hole, at: clickedAt })
    }
    try {
      await mutation.mutateAsync({ hole, moleId: target?.id ?? null })
    } catch {
      /* 화면에 오류를 표시합니다. 점수와 콤보는 로컬에서 미리 바꾸지 않습니다. */
    } finally {
      pending.current.delete(key)
    }
  }

  return { whack, miss, error: mutation.error }
}
