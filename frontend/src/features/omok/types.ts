import type { DiscColor, Position } from '../othello/types'

// 오목도 흑/백 두 색과 [행][열] 좌표를 사용하므로 오셀로와 같은 타입을 공유합니다.
export type StoneColor = DiscColor
export type { Position }
// null은 빈 교차점입니다. 보드는 [행][열]로 접근하며 각 좌표는 0~14입니다.
export type OmokCell = StoneColor | null
export type OmokBoard = ReadonlyArray<ReadonlyArray<OmokCell>>

// 서버가 판정한 오목 한 판의 상태입니다. 화면은 이 값을 표시만 하고 규칙을 다시 판정하지 않습니다.
export interface OmokState {
  board: OmokBoard
  // 종료되면 다음 차례가 없으므로 null입니다.
  currentTurn: StoneColor | null
  status: 'playing' | 'finished'
  lastMove: Position | null
  // 승리한 색상입니다. 진행 중이거나 무승부면 null입니다.
  winner: StoneColor | null
  // 승리한 정확히 다섯 개의 돌 위치입니다. 승자가 없으면 빈 배열입니다.
  winningLine: Position[]
  // 이번 판의 쌍삼 허용 여부입니다. 첫 수(moveCount > 0) 이후에는 바뀌지 않습니다.
  allowDoubleThree: boolean
  moveCount: number
}
