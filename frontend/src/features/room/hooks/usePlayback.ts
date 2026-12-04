import { useEffect, useState } from 'react'

interface Playback {
  number: number
  startedAt: number
  now: number
}

// 서버가 보낸 마지막 장면(점프 업의 점프, 스택 타워의 떨어뜨리기 등)을 화면 주사율마다 재생하고,
// 재생 시작 뒤 지난 시간(밀리초)을 돌려줍니다. 재생할 장면이 없으면 null이며, 이때 화면은 서버 최신 상태를 그대로 그립니다.
// - number: 장면 번호입니다. 번호가 바뀔 때만 새로 재생하므로, 연결 상태 같은 다른 변경으로 같은 장면을 다시 재생하지 않습니다.
// - totalMillis: 시계를 돌릴 시간입니다. 이 시간이 지나면 더 다시 그리지 않습니다.
// 재생이 끝난 뒤에도 장면의 마지막 모습을 그릴 수 있게 마지막 경과 시간을 계속 돌려줍니다(null이 아님).
// 그래서 "null이 아니면 재생 중"으로 판단해 다른 시계를 돌리면 안 됩니다. 재생 중에는 이 훅이 스스로 다시 그립니다.
export function usePlayback(number: number | null, totalMillis: number) {
  // 화면을 처음 열 때(새로고침·재접속) 이미 끝난 장면은 다시 재생하지 않습니다.
  // 재대결하면 부모가 판 번호를 key로 화면을 새로 만들므로 이 값도 새 판 기준으로 다시 정해집니다.
  const [skipped] = useState(() => number ?? 0)
  const [playback, setPlayback] = useState<Playback | null>(null)
  const current = number !== null && number > skipped ? number : null

  useEffect(() => {
    if (current === null) {
      return
    }
    let startedAt: number | null = null
    // 시각은 requestAnimationFrame이 넘겨주는 프레임 시각을 씁니다. 렌더링 중에 시계를 읽지 않습니다.
    let frame = requestAnimationFrame(function tick(time) {
      startedAt ??= time
      setPlayback({ number: current, startedAt, now: time })
      if (time - startedAt < totalMillis) {
        frame = requestAnimationFrame(tick)
      }
    })
    return () => cancelAnimationFrame(frame)
  }, [current, totalMillis])

  if (current === null) {
    return null
  }
  // 새 장면을 받았지만 첫 프레임 전이면 출발 순간(0)을 보여 줍니다. 결과 상태가 잠깐 보이는 것을 막습니다.
  return playback?.number === current ? playback.now - playback.startedAt : 0
}
