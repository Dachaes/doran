import { OthelloIcon } from '../../othello/components/OthelloIcon'
import { games } from '../catalog/games'
import { navigate } from '../../room/model/navigation'
import styles from '../HomePage.module.scss'
import { MoleIcon } from '../../mole/components/MoleIcon'
import { BellIcon } from '../../bell/components/BellIcon'
import { PongIcon } from '../../pong/components/PongIcon'
import { MemoryIcon } from '../../memory/components/MemoryIcon'
import { OmokIcon } from '../../omok/components/OmokIcon'

// 게임 목록 데이터를 카드로 표시하고, 선택한 게임의 방 생성 화면으로 이동합니다.
export function GameCards() {
  return (
    <section className={styles.games} aria-label="게임 목록">
      {games.map(game => (
        <button
          type="button"
          key={game.id}
          className={styles.game}
          disabled={!game.path}
          onClick={() => {
            if (game.path) {
              navigate(game.path)
            }
          }}
        >
          {game.id === 'omok' ? (
            <OmokIcon className={styles.mole} />
          ) : game.id === 'card-match' ? (
            <MemoryIcon className={`${styles.mole} ${styles.borderlessCards}`} />
          ) : game.id === 'pong' ? (
            <PongIcon className={styles.mole} />
          ) : game.id === 'timing-bell' ? (
            <BellIcon className={`${styles.mole} ${styles.borderlessBell}`} />
          ) : game.id === 'whack-a-mole' ? (
            <MoleIcon className={styles.mole} />
          ) : (
            <OthelloIcon className={styles.board} />
          )}
          <strong>{game.name}</strong>
          <span>{game.description}</span>
          <small>{game.detail}</small>
        </button>
      ))}
    </section>
  )
}
