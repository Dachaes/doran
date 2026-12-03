import type { ReactNode } from 'react'
import { Disc } from '../../board/components/Disc'
import { STONE_LABEL } from '../../board/model'
import { getGameResult } from '../model'
import type { Player } from '../../room/types'
import type { Board, DiscColor } from '../types'
import styles from './OthelloResult.module.scss'

interface OthelloResultProps {
  board: Board
  players: Player[]
  me: Player
  gameNumber: number
  actions: ReactNode
  // 기권으로 끝난 판이면 이긴 색과 안내 문구입니다. 정상 종료면 null입니다.
  forfeit: { winner: DiscColor; message: string } | null
}

// 최종 점수와 본인 기준 승패를 표시합니다. 방의 재대결/로비 동작은 actions로 받아 분리합니다.
export function OthelloResult({
  board,
  players,
  me,
  gameNumber,
  actions,
  forfeit,
}: OthelloResultProps) {
  const { score, winner, title } = getGameResult(board, me.color, forfeit?.winner ?? null)
  const winningPlayer = players.find(player => player.color === winner)
  return (
    <section className={styles.result} aria-label="게임 결과">
      <p className={styles.eyebrow}>{gameNumber}번째 게임 결과</p>
      <h2>{title}</h2>
      <p className={styles.description}>
        {winner === 'draw'
          ? '두 사람의 돌 개수가 같아요.'
          : `${winningPlayer?.nickname ?? STONE_LABEL[winner]}님의 승리예요.`}
      </p>
      {/* 순서를 흑/백으로 고정하고 실제 놓인 돌 개수를 보여줍니다. 빈칸은 점수에 더하지 않습니다. */}
      <div className={styles.scores}>
        {(['black', 'white'] as const).map(color => {
          const player = players.find(value => value.color === color)
          return (
            <div key={color} className={styles.player}>
              <span className={styles.disc}>
                <Disc color={color} />
              </span>
              <span className={styles.name}>
                {player?.nickname} {player?.playerId === me.playerId ? '(나)' : ''}
              </span>
              <strong aria-label={`${STONE_LABEL[color]} 최종 ${score[color]}점`}>
                {score[color]}
              </strong>
            </div>
          )
        })}
      </div>
      <p className={styles.description}>
        {forfeit?.message ?? '두 사람 모두 둘 곳이 없어 게임이 끝났어요.'}
      </p>
      {actions}
    </section>
  )
}
