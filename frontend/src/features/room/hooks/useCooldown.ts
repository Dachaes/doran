import { useCallback, useEffect, useRef, useState } from 'react'

// 버튼을 잠시 잠그는 타이머입니다. start()를 부르면 durationMs 동안 active가 true가 됩니다.
// 잠긴 동안 다시 start()를 부르면 그 시점부터 다시 셉니다.
// 화면이 사라질 때(예: 게임 시작으로 대기실이 닫힐 때) 남은 타이머를 정리해 경고가 나지 않게 합니다.
export function useCooldown(durationMs: number) {
  const [active, setActive] = useState(false)
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)

  useEffect(() => () => clearTimeout(timer.current), [])

  const start = useCallback(() => {
    clearTimeout(timer.current)
    setActive(true)
    timer.current = setTimeout(() => setActive(false), durationMs)
  }, [durationMs])

  return [active, start] as const
}
