import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { chargeRatio, directionFromKey } from '../model'
import type { JumpDirection } from '../types'

interface Charge {
  direction: JumpDirection
  // 누르기 시작한 시각(performance.now())과 그때의 방 버전입니다.
  startedAt: number
  revision: number
}

// 입력란에 글자를 쓰는 중이거나 기권·나가기 확인창이 떠 있을 때는 방향키를 점프로 가로채지 않습니다.
// 확인창(showModal)은 포커스를 창 안에 가두므로, 키 이벤트의 대상이 창 안에 있는지로 확인합니다.
const isTypingOrInDialog = (target: EventTarget | null) =>
  target instanceof HTMLElement &&
  (target.isContentEditable ||
    ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) ||
    target.closest('dialog') !== null)

// "누르고 있다가 떼면 점프"를 관리합니다. 누르는 동안 게이지를 위해 화면 주사율마다 다시 그리고,
// 떼면 누른 시간을 onRelease로 넘깁니다. 키보드 ←/→는 이 훅이 window에서 직접 받습니다.
// 방 상태가 바뀌면(상대 연결 끊김·기권 등) 모으던 힘은 버립니다. revision이 그 기준입니다.
export function useJumpCharge(
  enabled: boolean,
  revision: number,
  maxChargeMillis: number,
  onRelease: (direction: JumpDirection, chargeMillis: number) => void,
) {
  const [charge, setCharge] = useState<Charge | null>(null)
  const [now, setNow] = useState(0)
  const active = enabled && charge?.revision === revision ? charge : null
  // 이벤트 처리 함수가 항상 최신 값을 보도록 ref에 담습니다. 렌더링 중에는 읽지 않습니다.
  const latest = useRef({ active, enabled, revision, onRelease })
  useLayoutEffect(() => {
    latest.current = { active, enabled, revision, onRelease }
  })

  // 누르는 동안만 프레임마다 시각을 갱신해 게이지를 채웁니다.
  useEffect(() => {
    if (!active) {
      return
    }
    let frame = requestAnimationFrame(function tick(time) {
      setNow(time)
      frame = requestAnimationFrame(tick)
    })
    return () => cancelAnimationFrame(frame)
  }, [active])

  const start = useCallback((direction: JumpDirection) => {
    const current = latest.current
    if (!current.enabled || current.active) {
      return false
    }
    setCharge({ direction, startedAt: performance.now(), revision: current.revision })
    return true
  }, [])

  // direction을 주면 그 방향을 누르던 중일 때만 뜁니다(키보드에서 다른 방향키를 뗀 경우 무시).
  const release = useCallback((direction: JumpDirection | null) => {
    const { active: held, onRelease: jump } = latest.current
    if (!held || (direction !== null && direction !== held.direction)) {
      return
    }
    setCharge(null)
    jump(held.direction, performance.now() - held.startedAt)
  }, [])

  // 손가락이 화면 밖으로 나가는 등 누르기가 취소되면 뛰지 않고 힘만 버립니다.
  const cancel = useCallback(() => setCharge(null), [])

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      const direction = directionFromKey(event.key)
      if (
        !direction ||
        event.altKey ||
        event.ctrlKey ||
        event.metaKey ||
        isTypingOrInDialog(event.target) ||
        !latest.current.enabled
      ) {
        return
      }
      // 방향키의 페이지 스크롤을 막고, 누르고 있는 동안 반복되는 keydown은 무시합니다.
      event.preventDefault()
      if (!event.repeat) {
        start(direction)
      }
    }
    const onKeyUp = (event: KeyboardEvent) => {
      const direction = directionFromKey(event.key)
      if (direction) {
        release(direction)
      }
    }
    // 창이 포커스를 잃으면 keyup을 받지 못할 수 있으므로 모으던 힘을 버립니다.
    window.addEventListener('keydown', onKeyDown)
    window.addEventListener('keyup', onKeyUp)
    window.addEventListener('blur', cancel)
    return () => {
      window.removeEventListener('keydown', onKeyDown)
      window.removeEventListener('keyup', onKeyUp)
      window.removeEventListener('blur', cancel)
    }
  }, [start, release, cancel])

  return {
    // 지금 모으는 방향입니다. 누르고 있지 않으면 null입니다.
    direction: active?.direction ?? null,
    ratio: active ? chargeRatio(now - active.startedAt, maxChargeMillis) : 0,
    start,
    release,
    cancel,
  }
}
