import type { ReactNode } from 'react'
import type { Player } from '../../room/types'
import { STONE_LABEL } from '../model'
import type { PlayerColor } from '../types'
import { Disc } from './Disc'
import styles from './PlayerPanel.module.scss'

interface PlayerPanelProps {
  players: Player[]
  currentTurn: PlayerColor | null
  myPlayerId: string
  // 색상의 이름과 그림입니다. 기본값은 흑·백 돌이며, 커넥트 4는 빨강·노랑 말을 넘깁니다.
  colorLabels?: Record<PlayerColor, string>
  renderPiece?: (color: PlayerColor) => ReactNode
}

// 참가자를 색상별로 표시하고 현재 차례를 강조합니다. 본인 표시와 key에는 playerId를 씁니다.
export function PlayerPanel({
  players,
  currentTurn,
  myPlayerId,
  colorLabels = STONE_LABEL,
  renderPiece = color => <Disc color={color} small />,
}: PlayerPanelProps) {
  return (
    <div className={styles.players} aria-label="참가자">
      {players.map(player => (
        <div
          key={player.playerId}
          className={`${styles.player} ${currentTurn === player.color ? styles.active : ''}`}
          aria-label={`${player.nickname}, ${colorLabels[player.color]}${currentTurn === player.color ? ', 현재 차례' : ''}`}
        >
          {renderPiece(player.color)}
          <span className={styles.nickname}>
            {player.nickname}
            {player.playerId === myPlayerId ? ' (나)' : ''}
          </span>
        </div>
      ))}
    </div>
  )
}
