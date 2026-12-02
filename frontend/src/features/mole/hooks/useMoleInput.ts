import { useRef, useState } from 'react'
import { errorAtRevision, useGameMutation } from '../../room/hooks/useGameMutation'
import type { Room, RoomSession } from '../../room/types'
import { moleApi } from '../api'
import type { MoleState } from '../types'

// 같은 두더지의 중복 요청만 막고, 서로 다른 구멍은 응답을 기다리지 않고 입력할 수 있습니다.
export function useMoleInput(room: Room, session: RoomSession, game: MoleState, enabled: boolean) {
  const pending = useRef(new Set<string>())
  const [miss, setMiss] = useState<{ hole: number; at: number } | null>(null)
  // revision은 서버로 보내지 않습니다. 어느 화면에서 보낸 입력의 오류인지 구분하기 위해 기록합니다.
  const mutation = useGameMutation(
    room.code,
    session,
    ({ hole, moleId }: { hole: number; moleId: number | null; revision: number }) =>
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
      await mutation.mutateAsync({ hole, moleId: target?.id ?? null, revision: room.revision })
    } catch {
      /* 화면에 오류를 표시합니다. 점수와 콤보는 로컬에서 미리 바꾸지 않습니다. */
    } finally {
      pending.current.delete(key)
    }
  }

  // 판이 끝나는 순간처럼 화면보다 서버가 먼저 바뀐 경우의 오류는 새 상태를 받은 뒤 숨깁니다.
  return { whack, miss, error: errorAtRevision(mutation, room.revision) }
}
