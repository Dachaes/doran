import type { ReactNode } from 'react'
import styles from './GameRules.module.scss'

// 게임별 summary와 설명을 그대로 받아 공통 접이식 안내로 감쌉니다.
// 화면마다 다른 여백·글꼴은 className으로 덧붙입니다.
export function GameRules({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <details className={[styles.rules, className].filter(Boolean).join(' ')}>{children}</details>
  )
}
