import { gameIcons } from '../../room/game/gameIcons'
import type { GameGenre } from '../../room/model/gameType'
import type { GameType } from '../../room/types'
import { games } from '../catalog/games'
import { navigate } from '../../room/model/navigation'
import styles from '../HomePage.module.scss'

// 아이콘 그림은 room/game/gameIcons.ts에서 가져오고, 카드 안의 크기만 여기서 정합니다.
// 오델로는 보드 그림이라 별도 크기를 쓰고, 나머지는 같은 크기(styles.mole)를 씁니다.
// 테두리가 없는 그림(종, 카드)은 다른 아이콘과 크기를 맞추는 클래스를 하나 더 붙입니다.
const iconClass = (gameType: GameType) => {
  if (gameType === 'othello') {
    return styles.board
  }
  if (gameType === 'timing-bell') {
    return `${styles.mole} ${styles.borderlessBell}`
  }
  if (gameType === 'card-match') {
    return `${styles.mole} ${styles.borderlessCards}`
  }
  return styles.mole
}

interface GameCardsProps {
  // 선택된 장르입니다. 비어 있으면 전체를 보여 주고, 하나라도 겹치는 게임을 보여 줍니다.
  genres: readonly GameGenre[]
}

// 게임 목록 데이터를 카드로 표시하고, 선택한 게임의 방 생성 화면으로 이동합니다.
export function GameCards({ genres }: GameCardsProps) {
  const visibleGames =
    genres.length === 0
      ? games
      : games.filter(game => game.genres.some(genre => genres.includes(genre)))
  return (
    <section className={styles.games} aria-label="게임 목록">
      {visibleGames.map(game => {
        const Icon = gameIcons[game.id]
        return (
          <button
            type="button"
            key={game.id}
            className={styles.game}
            onClick={() => navigate(game.path)}
          >
            <Icon className={iconClass(game.id)} />
            <strong>{game.name}</strong>
            <span>{game.description}</span>
            <small>{game.detail}</small>
          </button>
        )
      })}
    </section>
  )
}
