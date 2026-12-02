import type { ReactNode } from 'react'
import { OthelloIcon } from '../../othello/components/OthelloIcon'
import type { GameType } from '../../room/types'
import { games } from '../catalog/games'
import { navigate } from '../../room/model/navigation'
import styles from '../HomePage.module.scss'
import { MoleIcon } from '../../mole/components/MoleIcon'
import { BellIcon } from '../../bell/components/BellIcon'
import { PongIcon } from '../../pong/components/PongIcon'
import { MemoryIcon } from '../../memory/components/MemoryIcon'
import { OmokIcon } from '../../omok/components/OmokIcon'
import { SnakeIcon } from '../../snake/components/SnakeIcon'
import { ConnectFourIcon } from '../../connect-four/components/ConnectFourIcon'

// 홈 카드에 그릴 게임별 아이콘입니다. Record<GameType, …>이므로 새 게임의 아이콘이 빠지면 빌드 오류가 납니다.
// 테두리가 없는 그림(종, 카드)은 다른 아이콘과 크기를 맞추는 클래스를 하나 더 붙입니다.
const cardIcons: Record<GameType, ReactNode> = {
  othello: <OthelloIcon className={styles.board} />,
  'whack-a-mole': <MoleIcon className={styles.mole} />,
  'timing-bell': <BellIcon className={`${styles.mole} ${styles.borderlessBell}`} />,
  pong: <PongIcon className={styles.mole} />,
  'card-match': <MemoryIcon className={`${styles.mole} ${styles.borderlessCards}`} />,
  omok: <OmokIcon className={styles.mole} />,
  snake: <SnakeIcon className={styles.mole} />,
  'connect-four': <ConnectFourIcon className={styles.mole} />,
}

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
          {cardIcons[game.id]}
          <strong>{game.name}</strong>
          <span>{game.description}</span>
          <small>{game.detail}</small>
        </button>
      ))}
    </section>
  )
}
