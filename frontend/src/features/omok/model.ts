import { isBoardGrid, isBoardPosition, isPlayerColor } from '../board/model.ts'
import type { OmokState, Position } from './types.ts'

// 화면 표시와 응답 형태 검사에 쓰는 순수 함수 모음입니다.
// 다섯 목·장목·쌍삼 같은 규칙 판정은 백엔드 OmokRules가 수행합니다.
// 흑·백 이름(STONE_LABEL)과 승패 문구(boardResult)는 판 게임 공통 모듈(board/model.ts)에 있습니다.
export const OMOK_SIZE = 15

// 배열 좌표 (0, 0)를 사람이 읽는 A1로 바꿉니다. 열은 A~O, 행은 1~15입니다.
export const coordinateLabel = ({ row, col }: Position) =>
  `${String.fromCharCode(65 + col)}${row + 1}`

// 첫 수를 두면 규칙이 확정됩니다. 그 전까지만 흑이 쌍삼 허용 여부를 바꿀 수 있습니다.
export const ruleLocked = (game: OmokState) => game.moveCount > 0 || game.status !== 'playing'

export const ruleLabel = (allowDoubleThree: boolean) =>
  allowDoubleThree ? '쌍삼 허용' : '쌍삼 금지'

const isPosition = (value: unknown) => isBoardPosition(value, OMOK_SIZE)

// 서버/복구 저장소에서 받은 오목 상태의 형태만 검사합니다. 승패와 금수 판정은 서버가 수행합니다.
// forfeit가 true이면 기권으로 끝난 판입니다. 승자는 있지만 줄을 이어 이긴 것이 아니므로 승리한 줄이 비어 있습니다.
export function isOmokState(value: unknown, forfeit = false): value is OmokState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<OmokState>
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    typeof game.allowDoubleThree !== 'boolean' ||
    !Number.isInteger(game.moveCount) ||
    game.moveCount! < 0 ||
    !isBoardGrid(game.board, OMOK_SIZE) ||
    !Array.isArray(game.winningLine) ||
    !game.winningLine.every(isPosition) ||
    (game.lastMove !== null && !isPosition(game.lastMove))
  ) {
    return false
  }
  // 진행 중에는 다음 차례가 있고 승자가 없습니다. 종료되면 차례가 없고, 승자가 있으면 다섯 돌이 함께 옵니다.
  if (game.status === 'playing') {
    return isPlayerColor(game.currentTurn) && game.winner === null && game.winningLine.length === 0
  }
  if (forfeit) {
    return game.currentTurn === null && isPlayerColor(game.winner) && game.winningLine.length === 0
  }
  return (
    game.currentTurn === null &&
    (game.winner === null
      ? game.winningLine.length === 0
      : isPlayerColor(game.winner) && game.winningLine.length === 5)
  )
}
