import type { MemoryState } from '../types'
import type { Player } from '../../room/types'
import { canSelectCard, cardLabel, fruits } from '../model'
import styles from '../MemoryGame.module.scss'

export function MemoryBoard({
  game,
  players,
  playerId,
  enabled,
  onSelect,
}: {
  game: MemoryState
  players: Player[]
  playerId: string
  enabled: boolean
  onSelect: (index: number) => void
}) {
  // 점수판의 참가자 순서를 색 기준으로 사용해 모든 기기에서 같은 색을 보여 줍니다.
  const playerColor = (id: string | null) =>
    id === game.scores[0].playerId
      ? styles.playerOne
      : id === game.scores[1].playerId
        ? styles.playerTwo
        : ''

  return (
    <section className={styles.board} aria-label="과일 카드 4×4">
      {game.cards.map(card => (
        <button
          key={card.index}
          type="button"
          className={[
            styles.card,
            card.fruitId !== null ? styles.revealed : '',
            card.matched ? styles.matched : '',
            playerColor(card.revealedByPlayerId),
          ].join(' ')}
          aria-label={cardLabel(
            card,
            players.find(player => player.playerId === card.revealedByPlayerId)?.nickname,
          )}
          disabled={!canSelectCard(game, card, playerId, enabled)}
          onClick={() => onSelect(card.index)}
        >
          <span className={styles.flip} aria-hidden="true">
            <span className={styles.back}>?</span>
            <span className={styles.front}>
              {card.fruitId === null ? '' : fruits[card.fruitId].emoji}
            </span>
          </span>
        </button>
      ))}
    </section>
  )
}
