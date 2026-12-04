import type { PlayerColor, Position } from '../board/types'

// 오델로의 흑/백 돌 색상입니다. 판 게임 공통 색상(PlayerColor)과 같은 값입니다.
export type DiscColor = PlayerColor
export type { Position }
// null은 빈칸입니다. 보드는 [행][열]로 접근하며 각 좌표는 0~7입니다.
export type Cell = DiscColor | null
// 읽기 전용 타입으로 기존 보드에 직접 쓰는 실수를 줄입니다. 실제 수정은 복사본에 합니다.
export type Board = ReadonlyArray<ReadonlyArray<Cell>>

// 오델로 규칙에 관한 상태입니다. 상대 입장 대기 여부는 별도의 Room.status가 관리합니다.
export interface OthelloState {
  board: Board
  // 종료되면 다음 차례가 없으므로 null입니다.
  currentTurn: DiscColor | null
  status: 'playing' | 'finished'
  // 시작 직후에는 마지막 수가 없습니다. 착수 후에는 돌 중앙 표시의 기준이 됩니다.
  lastMove: Position | null
  // 직전 착수 때문에 자동 패스한 색상이며, 패스가 없으면 null입니다.
  passedPlayer: DiscColor | null
  // 초기 배치된 4개 돌을 제외하고 실제로 둔 횟수입니다.
  moveCount: number
  // 서버가 정한 승자 색입니다. 진행 중이거나 무승부면 null입니다(오목·커넥트 4와 같은 형식).
  // 정상 종료는 돌이 더 많은 색, 기권 종료는 돌 개수와 관계없이 기권하지 않은 색입니다.
  winner: DiscColor | null
}
