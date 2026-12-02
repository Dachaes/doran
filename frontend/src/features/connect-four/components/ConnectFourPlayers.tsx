import type { Player } from '../../room/types'
import { PIECE_LABEL } from '../model'
import type { PieceColor } from '../types'
import { Piece } from './Piece'
import styles from './ConnectFourPlayers.module.scss'

// 참가자를 말 색상과 함께 표시하고 현재 차례를 강조합니다. 본인 표시와 key에는 playerId를 씁니다.
// 모양은 오셀로·오목의 참가자 패널과 같게 맞추고, 돌 대신 커넥트 4 말을 그립니다.
export function ConnectFourPlayers({
  players,
  currentTurn,
  myPlayerId,
}: {
  players: Player[]
  currentTurn: PieceColor | null
  myPlayerId: string
}) {
  return (
    <div className={styles.players} aria-label="참가자">
      {players.map(player => (
        <div
          key={player.playerId}
          className={`${styles.player} ${currentTurn === player.color ? styles.active : ''}`}
          aria-label={`${player.nickname}, ${PIECE_LABEL[player.color]}${currentTurn === player.color ? ', 현재 차례' : ''}`}
        >
          <Piece color={player.color} small />
          <span className={styles.nickname}>
            {player.nickname}
            {player.playerId === myPlayerId ? ' (나)' : ''}
          </span>
        </div>
      ))}
    </div>
  )
}
