import type { ConnectFourBoard, ConnectFourState, PieceColor, Position } from './types.ts'

// 화면 표시와 응답 형태 검사에 쓰는 순수 함수 모음입니다.
// 착지 위치·가득 찬 열·네 개 연결 같은 규칙 판정은 백엔드 ConnectFourRules가 수행합니다.
export const CONNECT_FOUR_ROWS = 6
export const CONNECT_FOUR_COLUMNS = 7
// 서버의 black(선공)은 빨간 말, white(후공)는 노란 말로 보여 줍니다.
export const PIECE_LABEL: Record<PieceColor, string> = { black: '빨강', white: '노랑' }

// 사람이 읽는 열 이름입니다. 배열 0열이 화면의 1열입니다.
export const columnLabel = (col: number) => `${col + 1}열`

// 열에서 다음 말이 놓일 행(가장 아래 빈 칸)입니다. 가득 찼으면 -1입니다.
// 마우스를 올렸을 때 미리 보기 위치를 그리는 데만 쓰며, 실제 착지 행은 서버가 정합니다.
export function landingRow(board: ConnectFourBoard, col: number) {
  for (let row = CONNECT_FOUR_ROWS - 1; row >= 0; row--) {
    if (board[row][col] === null) {
      return row
    }
  }
  return -1
}

// 같은 최종 상태라도 내 말 색상에 따라 승리/패배 문구가 달라집니다.
export function getConnectFourResult(game: ConnectFourState, myColor: PieceColor) {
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
    row! < CONNECT_FOUR_ROWS &&
    col! >= 0 &&
    col! < CONNECT_FOUR_COLUMNS
  )
}

// 서버/복구 저장소에서 받은 커넥트 4 상태의 형태만 검사합니다. 승패 판정은 서버가 수행합니다.
export function isConnectFourState(value: unknown): value is ConnectFourState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<ConnectFourState>
  const isColor = (color: unknown) => color === 'black' || color === 'white'
  const isCell = (cell: unknown) => cell === null || isColor(cell)
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    !Number.isInteger(game.moveCount) ||
    game.moveCount! < 0 ||
    game.moveCount! > CONNECT_FOUR_ROWS * CONNECT_FOUR_COLUMNS ||
    !Array.isArray(game.board) ||
    game.board.length !== CONNECT_FOUR_ROWS ||
    !game.board.every(
      row => Array.isArray(row) && row.length === CONNECT_FOUR_COLUMNS && row.every(isCell),
    ) ||
    !Array.isArray(game.winningLine) ||
    !game.winningLine.every(isPosition) ||
    (game.lastMove !== null && !isPosition(game.lastMove))
  ) {
    return false
  }
  // 진행 중에는 다음 차례가 있고 승자가 없습니다. 종료되면 차례가 없고, 승자가 있으면 4칸 이상의 줄이 함께 옵니다.
  if (game.status === 'playing') {
    return isColor(game.currentTurn) && game.winner === null && game.winningLine.length === 0
  }
  return (
    game.currentTurn === null &&
    (game.winner === null
      ? game.winningLine.length === 0
      : isColor(game.winner) && game.winningLine.length >= 4)
  )
}
