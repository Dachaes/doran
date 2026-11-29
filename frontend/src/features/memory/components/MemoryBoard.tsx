import type { MemoryState } from '../types'
import { canSelectCard, cardLabel, fruits } from '../model'
import styles from '../MemoryGame.module.scss'

export function MemoryBoard({
  game,
  playerId,
  enabled,
  onSelect,
}: {
  game: MemoryState
  playerId: string
  enabled: boolean
  onSelect: (index: number) => void
}) {
  return (
    <section className={styles.board} aria-label="과일 카드 4×4">
      {game.cards.map(card => (
        <button
          key={card.index}
          type="button"
          className={`${styles.card} ${card.fruitId !== null ? styles.revealed : ''} ${card.matched ? styles.matched : ''}`}
          aria-label={cardLabel(card)}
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
