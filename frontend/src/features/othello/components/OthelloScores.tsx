import { Disc } from '../../board/components/Disc'
import { STONE_LABEL } from '../../board/model'
import type { Player } from '../../room/types'
import type { DiscColor } from '../types'
import styles from './OthelloScores.module.scss'

interface OthelloScoresProps {
  score: Record<DiscColor, number>
  players: Player[]
  myPlayerId: string
  // 점수 아래에 적을 종료 이유입니다. 예: 기권 안내, '두 사람 모두 둘 곳이 없어 게임이 끝났어요.'
  note: string
}

// 결과 카드(TurnBoardGame의 result.details)에 들어가는 오델로 최종 점수입니다.
// 순서를 흑/백으로 고정하고 실제 놓인 돌 개수를 보여 줍니다. 빈칸은 점수에 더하지 않습니다.
export function OthelloScores({ score, players, myPlayerId, note }: OthelloScoresProps) {
  return (
    <>
      <div className={styles.scores}>
        {(['black', 'white'] as const).map(color => {
          const player = players.find(value => value.color === color)
          return (
            <div key={color} className={styles.player}>
              <span className={styles.disc}>
                <Disc color={color} />
              </span>
              <span className={styles.name}>
                {player?.nickname} {player?.playerId === myPlayerId ? '(나)' : ''}
              </span>
              <strong aria-label={`${STONE_LABEL[color]} 최종 ${score[color]}점`}>
                {score[color]}
              </strong>
            </div>
          )
        })}
      </div>
      <p className={styles.note}>{note}</p>
    </>
  )
}
