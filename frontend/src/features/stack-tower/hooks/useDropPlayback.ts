import { usePlayback } from '../../room/hooks/usePlayback'
import { PLAYBACK_MILLIS } from '../model'
import type { StackTowerDrop } from '../types'

// 서버가 보낸 마지막 떨어뜨리기를 재생하고, 재생 시작 뒤 지난 시간(밀리초)을 돌려줍니다. 재생할 것이 없으면 null입니다.
// 안내 문구가 조금 더 남도록 장면 길이의 두 배까지 시계를 돌립니다.
export function useDropPlayback(drop: StackTowerDrop | null) {
  return usePlayback(drop?.number ?? null, PLAYBACK_MILLIS * 2)
}
