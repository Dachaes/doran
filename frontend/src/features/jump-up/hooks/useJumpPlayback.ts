import { usePlayback } from '../../room/hooks/usePlayback'
import { NOTICE_MILLIS } from '../model'
import type { JumpUpJump } from '../types'

// 서버가 보낸 마지막 점프를 재생하고, 재생 시작 뒤 지난 시간(밀리초)을 돌려줍니다. 재생할 점프가 없으면 null입니다.
export function useJumpPlayback(jump: JumpUpJump | null) {
  // 안착 뒤 카메라 이동(과 안내가 있으면 안내)이 끝날 때까지 시계를 돌립니다. 그 뒤로는 다시 그리지 않습니다.
  const linger = jump && (jump.spikesBegan || jump.narrowed) ? NOTICE_MILLIS : 0
  const total = jump ? jump.durationMillis + Math.max(jump.settleMillis, linger) : 0
  return usePlayback(jump?.number ?? null, total)
}
