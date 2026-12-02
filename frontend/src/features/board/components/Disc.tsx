import type { PlayerColor } from '../types'
import styles from './Disc.module.scss'

// 흑·백 돌의 시각 표현만 담당합니다. 오셀로·오목의 판, 참가자 패널, 대기실·입장 화면이 함께 씁니다.
// small은 점수/참가자 패널용, lastMove는 마지막 수 표시용입니다.
// 색상과 좌표 설명은 부모가 제공하므로 돌 자체는 aria-hidden으로 중복 낭독을 피합니다.
export function Disc({
  color,
  small = false,
  lastMove = false,
}: {
  color: PlayerColor
  small?: boolean
  lastMove?: boolean
}) {
  return (
    <span aria-hidden="true" className={`${styles.disc} ${small ? styles.small : ''}`}>
      {/* 양면을 항상 유지하면 새 돌은 나타나고, 기존 돌은 서버가 보낸 색상에 맞춰 회전합니다. */}
      <span className={`${styles.body} ${styles[color]}`}>
        <span className={`${styles.face} ${styles.blackFace}`}>
          {lastMove && <span className={styles.lastMove} />}
        </span>
        <span className={`${styles.face} ${styles.whiteFace}`}>
          {lastMove && <span className={styles.lastMove} />}
        </span>
      </span>
    </span>
  )
}
