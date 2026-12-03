import type { JumpDirection } from '../types'
import styles from '../JumpTowerGame.module.scss'

// 점프 힘 게이지입니다. 누르는 동안은 모으는 힘을, 점프를 재생하는 동안은 서버가 계산한 그 점프의 힘을 보여 줍니다.
// ratio는 0(최소 점프)~1(최대 점프)입니다.
export function ChargeGauge({
  ratio,
  direction,
}: {
  ratio: number
  direction: JumpDirection | null
}) {
  const percent = Math.round(ratio * 100)
  return (
    <div
      className={styles.gauge}
      role="meter"
      aria-label="점프 힘"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={percent}
    >
      <span className={styles.gaugeLabel}>
        힘{direction && <b aria-hidden="true">{direction === 'LEFT' ? ' ◀' : ' ▶'}</b>}
      </span>
      <span className={styles.gaugeTrack}>
        <span
          className={percent >= 100 ? styles.gaugeFull : styles.gaugeFill}
          style={{ transform: `scaleX(${ratio})` }}
        />
      </span>
      <strong>{percent}%</strong>
    </div>
  )
}
