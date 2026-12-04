import type { LineBoardState, PlayerColor } from '../board/types'

// 오목도 흑/백 두 색과 [행][열] 좌표를 사용하므로 판 게임 공통 타입을 씁니다.
export type StoneColor = PlayerColor
export type { Position } from '../board/types'
// null은 빈 교차점입니다. 보드는 [행][열]로 접근하며 각 좌표는 0~14입니다.
export type OmokCell = StoneColor | null
export type OmokBoard = ReadonlyArray<ReadonlyArray<OmokCell>>

// 서버가 판정한 오목 한 판의 상태입니다. 화면은 이 값을 표시만 하고 규칙을 다시 판정하지 않습니다.
// 정상 승리의 winningLine은 정확히 다섯 칸입니다.
export interface OmokState extends LineBoardState {
  // 이번 판의 쌍삼 허용 여부입니다. 첫 수(moveCount > 0) 이후에는 바뀌지 않습니다.
  allowDoubleThree: boolean
}
