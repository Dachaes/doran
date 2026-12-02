import type { PlayerColor, Position } from '../board/types'

// 커넥트 4도 참가자 color와 같은 black(선공)/white(후공) 값을 씁니다. 화면에서는 빨강/노랑으로 그립니다.
export type PieceColor = PlayerColor
export type { Position }
// null은 빈 칸입니다. 보드는 [행][열]로 접근하며 0행이 맨 위, 5행이 맨 아래입니다.
export type ConnectFourCell = PieceColor | null
export type ConnectFourBoard = ReadonlyArray<ReadonlyArray<ConnectFourCell>>

// 서버가 판정한 커넥트 4 한 판의 상태입니다. 화면은 이 값을 표시만 하고 규칙을 다시 판정하지 않습니다.
export interface ConnectFourState {
  board: ConnectFourBoard
  // 종료되면 다음 차례가 없으므로 null입니다.
  currentTurn: PieceColor | null
  status: 'playing' | 'finished'
  // 서버가 정한 실제 착지 칸입니다. 첫 수 전에는 null입니다.
  lastMove: Position | null
  // 승리한 색상입니다. 진행 중이거나 무승부면 null입니다.
  winner: PieceColor | null
  // 승리한 줄(4칸 이상)의 위치입니다. 한 수로 두 줄을 완성하면 두 줄이 모두 들어 있습니다.
  winningLine: Position[]
  moveCount: number
}
