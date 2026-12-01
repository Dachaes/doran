import type { OmokState, Position, StoneColor } from './types.ts'

// 화면 표시와 응답 형태 검사에 쓰는 순수 함수 모음입니다.
// 다섯 목·장목·쌍삼 같은 규칙 판정은 백엔드 OmokRules가 수행합니다.
export const OMOK_SIZE = 15
export const STONE_LABEL: Record<StoneColor, string> = { black: '흑', white: '백' }

// 배열 좌표 (0, 0)를 사람이 읽는 A1로 바꿉니다. 열은 A~O, 행은 1~15입니다.
export const coordinateLabel = ({ row, col }: Position) =>
  `${String.fromCharCode(65 + col)}${row + 1}`

// 첫 수를 두면 규칙이 확정됩니다. 그 전까지만 흑이 쌍삼 허용 여부를 바꿀 수 있습니다.
export const ruleLocked = (game: OmokState) => game.moveCount > 0 || game.status !== 'playing'

export const ruleLabel = (allowDoubleThree: boolean) =>
  allowDoubleThree ? '쌍삼 허용' : '쌍삼 금지'

// 같은 최종 상태라도 내 돌 색상에 따라 승리/패배 문구가 달라집니다.
export function getOmokResult(game: OmokState, myColor: StoneColor) {
  const outcome = game.winner === null ? 'draw' : game.winner === myColor ? 'win' : 'lose'
  const title = { win: '승리했어요!', lose: '아쉽게 패배했어요', draw: '무승부예요' }[outcome]
  return { outcome, title }
}

const isPosition = (value: unknown): value is Position => {
  if (!value || typeof value !== 'object') {
    return false
  }
  const { row, col } = value as Partial<Position>
  return (
    Number.isInteger(row) &&
    Number.isInteger(col) &&
    row! >= 0 &&
    row! < OMOK_SIZE &&
    col! >= 0 &&
    col! < OMOK_SIZE
  )
}

// 서버/복구 저장소에서 받은 오목 상태의 형태만 검사합니다. 승패와 금수 판정은 서버가 수행합니다.
export function isOmokState(value: unknown): value is OmokState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<OmokState>
  const isColor = (color: unknown) => color === 'black' || color === 'white'
  const isCell = (cell: unknown) => cell === null || isColor(cell)
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    typeof game.allowDoubleThree !== 'boolean' ||
    !Number.isInteger(game.moveCount) ||
    game.moveCount! < 0 ||
    !Array.isArray(game.board) ||
    game.board.length !== OMOK_SIZE ||
    !game.board.every(row => Array.isArray(row) && row.length === OMOK_SIZE && row.every(isCell)) ||
    !Array.isArray(game.winningLine) ||
    !game.winningLine.every(isPosition) ||
    (game.lastMove !== null && !isPosition(game.lastMove))
  ) {
    return false
  }
  // 진행 중에는 다음 차례가 있고 승자가 없습니다. 종료되면 차례가 없고, 승자가 있으면 다섯 돌이 함께 옵니다.
  if (game.status === 'playing') {
    return isColor(game.currentTurn) && game.winner === null && game.winningLine.length === 0
  }
  return (
    game.currentTurn === null &&
    (game.winner === null
      ? game.winningLine.length === 0
      : isColor(game.winner) && game.winningLine.length === 5)
  )
}
