import type { LineBoardState, PlayerColor } from '../board/types'

// 커넥트 4도 참가자 color와 같은 black(선공)/white(후공) 값을 씁니다. 화면에서는 빨강/노랑으로 그립니다.
export type PieceColor = PlayerColor
export type { Position } from '../board/types'
// null은 빈 칸입니다. 보드는 [행][열]로 접근하며 0행이 맨 위, 5행이 맨 아래입니다.
export type ConnectFourCell = PieceColor | null
export type ConnectFourBoard = ReadonlyArray<ReadonlyArray<ConnectFourCell>>

// 서버가 판정한 커넥트 4 한 판의 상태입니다. 화면은 이 값을 표시만 하고 규칙을 다시 판정하지 않습니다.
// lastMove는 서버가 정한 착지 칸이며, winningLine은 한 수로 완성한 모든 승리한 줄(4칸 이상)입니다.
export type ConnectFourState = LineBoardState
