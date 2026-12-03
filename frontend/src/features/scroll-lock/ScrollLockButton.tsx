import { useEffect, useState } from 'react'
import styles from './ScrollLockButton.module.scss'

// 우측 하단에 떠 있는 자물쇠 버튼입니다. 켜면 페이지 스크롤을 잠급니다.
export function ScrollLockButton() {
  const [locked, setLocked] = useState(false)

  // locked가 true인 동안만 html에 overflow: hidden을 적용합니다.
  // 스크롤바가 사라지고 휠·터치·키보드 스크롤도 막힙니다.
  // 버튼을 끄거나 화면이 사라지면 cleanup이 원래 값으로 되돌립니다.
  useEffect(() => {
    if (!locked) {
      return
    }
    const root = document.documentElement
    const previous = root.style.overflow
    root.style.overflow = 'hidden'
    return () => {
      root.style.overflow = previous
    }
  }, [locked])

  return (
    <button
      type="button"
      className={styles.button}
      aria-pressed={locked}
      aria-label={locked ? '스크롤 잠금 해제' : '스크롤 잠금'}
      onClick={() => setLocked(value => !value)}
    >
      {/* 잠금 상태에서는 걸쇠(위쪽 고리)를 닫고, 해제 상태에서는 한쪽을 열어 보여줍니다. */}
      <svg
        viewBox="0 0 24 24"
        width="18"
        height="18"
        aria-hidden="true"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <rect x="5" y="11" width="14" height="9" rx="2" />
        <path d={locked ? 'M8 11V8a4 4 0 0 1 8 0v3' : 'M8 11V8a4 4 0 0 1 7.5-2'} />
      </svg>
    </button>
  )
}
