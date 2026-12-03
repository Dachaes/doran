import type { ReactNode } from 'react'
import { LeaveButton } from '../../room/components/LeaveButton'
import styles from './GameActions.module.scss'

// 힌트 상태와 퇴장 처리는 부모가 관리합니다. 여기서는 사용자 조작을 콜백으로 알립니다.
interface GameActionsProps {
  showHints: boolean
  onToggleHints: () => void
  onLeave: () => void
  leaving: boolean
  // 방 나가기 앞에 놓을 기권 버튼입니다.
  forfeitAction: ReactNode
}

// 퇴장 요청 중에는 버튼을 막고, 체크박스는 전달받은 showHints를 그대로 표시하는 제어 입력입니다.
export function GameActions({
  showHints,
  onToggleHints,
  onLeave,
  leaving,
  forfeitAction,
}: GameActionsProps) {
  return (
    <div className={styles.actions}>
      <label className={styles.hints}>
        <input type="checkbox" checked={showHints} onChange={onToggleHints} />
        놓을 수 있는 곳 표시
      </label>
      {forfeitAction}
      <LeaveButton className={styles.leave} leaving={leaving} onLeave={onLeave} />
    </div>
  )
}
