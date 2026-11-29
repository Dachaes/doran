import type { MoleScore } from '../types'
import styles from '../MoleGame.module.scss'

// 두 참가자의 점수 카드는 같은 구조를 사용하고 본인 여부에 따라 색상만 바꿉니다.
export function MoleScoreCard({
  name,
  score,
  mine,
}: {
  name: string
  score: MoleScore
  mine: boolean
}) {
  return (
    <section
      className={`${styles.scoreCard} ${mine ? styles.mine : styles.theirs}`}
      aria-label={`${name} 점수`}
    >
      <span className={styles.playerName}>
        <i />
        {name}
        {mine && ' (나)'}
      </span>
      <strong key={score.score} className={styles.score}>
        {score.score.toLocaleString()}
        <small>점</small>
      </strong>
      <span className={styles.combo}>
        {score.combo >= 3 ? `${score.combo} COMBO!` : `연속 ${score.combo}회`}
      </span>
    </section>
  )
}
