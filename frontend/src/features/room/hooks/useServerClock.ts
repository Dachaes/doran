import { useEffect, useState } from 'react'

// 로컬 효과와 서버 기준 카운트다운의 시계를 함께 제공합니다. 게임 종료나 점수는 계산하지 않습니다.
export function useServerClock(serverOffset: number, interval: number) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), interval)
    return () => clearInterval(timer)
  }, [interval])
  return { now, serverNow: now + serverOffset }
}
