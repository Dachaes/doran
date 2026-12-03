import { useEffect, useState } from 'react'
import { PLAYBACK_MILLIS } from '../model'
import type { StackTowerDrop } from '../types'

interface Playback {
  number: number
  startedAt: number
  now: number
}

// 서버가 보낸 마지막 떨어뜨리기를 화면 주사율마다 재생하고, 재생 시작 뒤 지난 시간(밀리초)을 돌려줍니다.
// 재생할 것이 없으면 null이며, 이때 화면은 서버 최신 상태를 그대로 그립니다.
// 떨어뜨린 번호(number)가 바뀔 때만 새로 재생하므로, 연결 상태 같은 다른 변경으로 같은 장면을 다시 재생하지 않습니다.
export function useDropPlayback(drop: StackTowerDrop | null) {
  // 화면을 처음 열 때(새로고침·재접속) 이미 끝난 장면은 다시 재생하지 않습니다.
  // 재대결하면 부모가 판 번호를 key로 화면을 새로 만들므로 이 값도 새 판 기준으로 다시 정해집니다.
  const [skipped] = useState(() => drop?.number ?? 0)
  const [playback, setPlayback] = useState<Playback | null>(null)
  const number = drop && drop.number > skipped ? drop.number : null

  useEffect(() => {
    if (number === null) {
      return
    }
    let startedAt: number | null = null
    // 시각은 requestAnimationFrame이 넘겨주는 프레임 시각을 씁니다. 렌더링 중에 시계를 읽지 않습니다.
    let frame = requestAnimationFrame(function tick(time) {
      startedAt ??= time
      setPlayback({ number, startedAt, now: time })
      // 안내 문구가 조금 더 남도록 장면 길이의 두 배까지 시계를 돌립니다.
      if (time - startedAt < PLAYBACK_MILLIS * 2) {
        frame = requestAnimationFrame(tick)
      }
    })
    return () => cancelAnimationFrame(frame)
  }, [number])

  if (number === null) {
    return null
  }
  // 새 결과를 받았지만 첫 프레임 전이면 출발 순간(0)을 보여 줍니다. 결과 상태가 잠깐 보이는 것을 막습니다.
  return playback?.number === number ? playback.now - playback.startedAt : 0
}
