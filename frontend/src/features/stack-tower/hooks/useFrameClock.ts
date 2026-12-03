import { useEffect, useState } from 'react'

// 움직이는 층을 부드럽게 그리기 위해 화면 주사율마다 기기 시각(밀리초)을 돌려줍니다.
// active가 false이면 시계를 멈춰 불필요한 다시 그리기를 막습니다.
export function useFrameClock(active: boolean) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (!active) {
      return
    }
    let frame = requestAnimationFrame(function tick() {
      setNow(Date.now())
      frame = requestAnimationFrame(tick)
    })
    return () => cancelAnimationFrame(frame)
  }, [active])
  return now
}
