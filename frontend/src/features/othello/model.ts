import type { Board, DiscColor, OthelloState, Position } from './types.ts'

// 화면의 착수 힌트·점수 계산과 규칙 테스트에 쓰는 순수 함수 모음입니다.
// 온라인 게임의 최종 착수 검증은 백엔드 OthelloRules가 수행합니다.
export const BOARD_SIZE = 8
export const COLOR_LABEL: Record<DiscColor, string> = { black: '흑', white: '백' }
// [행 변화량, 열 변화량]: 현재 칸에서 가로·세로·대각선의 8방향을 탐색합니다.
const DIRECTIONS = [
  [-1, -1],
  [-1, 0],
  [-1, 1],
  [0, -1],
  [0, 1],
  [1, -1],
  [1, 0],
  [1, 1],
] as const

// 현재 색상의 반대편을 구합니다.
const opponentOf = (color: DiscColor): DiscColor => (color === 'black' ? 'white' : 'black')
// 배열 밖 좌표뿐 아니라 2.5 같은 소수도 착수 좌표로 허용하지 않습니다.
const isOnBoard = (row: number, col: number) =>
  Number.isInteger(row) &&
  Number.isInteger(col) &&
  row >= 0 &&
  row < BOARD_SIZE &&
  col >= 0 &&
  col < BOARD_SIZE

// 주어진 빈칸에 두었을 때 뒤집힐 상대 돌 좌표를 반환합니다. 보드 자체는 바꾸지 않습니다.
export function getFlips(board: Board, color: DiscColor, { row, col }: Position): Position[] {
  if (!isOnBoard(row, col) || board[row][col] !== null) {
    return []
  }
  const flips: Position[] = []
  for (const [dr, dc] of DIRECTIONS) {
    const line: Position[] = []
    let r = row + dr
    let c = col + dc
    // 한 방향으로 연속된 상대 돌만 후보로 모읍니다. 빈칸이나 자신의 돌을 만나면 멈춥니다.
    while (isOnBoard(r, c) && board[r][c] === opponentOf(color)) {
      line.push({ row: r, col: c })
      r += dr
      c += dc
    }
    // 끝이 내 돌로 막혀 있어야 상대 돌을 끼운 것입니다. 보드 끝/빈칸에서 끝나면 무효입니다.
    if (line.length > 0 && isOnBoard(r, c) && board[r][c] === color) {
      flips.push(...line)
    }
  }
  return flips
}

// 64칸 중 최소 한 개의 상대 돌을 뒤집을 수 있는 칸만 추립니다.
export function getLegalMoves(board: Board, color: DiscColor): Position[] {
  const moves: Position[] = []
  for (let row = 0; row < BOARD_SIZE; row++) {
    for (let col = 0; col < BOARD_SIZE; col++) {
      if (getFlips(board, color, { row, col }).length > 0) {
        moves.push({ row, col })
      }
    }
  }
  return moves
}

// 돌 수는 따로 저장하지 않고 보드에서 계산해 화면 점수와 실제 보드의 불일치를 막습니다.
export function getScore(board: Board) {
  const score = { black: 0, white: 0 }
  for (const row of board) {
    for (const cell of row) {
      if (cell) {
        score[cell]++
      }
    }
  }
  return score
}

// 돌 수만 비교합니다. 게임 종료 여부는 호출하는 쪽에서 확인해야 합니다.
export function getWinner(board: Board): DiscColor | 'draw' {
  const score = getScore(board)
  if (score.black === score.white) {
    return 'draw'
  }
  return score.black > score.white ? 'black' : 'white'
}

// 같은 최종 보드라도 내 돌 색상에 따라 승리/패배 문구가 다릅니다. 화면과 분리한 순수 함수입니다.
export function getGameResult(board: Board, myColor: DiscColor) {
  const score = getScore(board)
  const winner = getWinner(board)
  const outcome = winner === 'draw' ? 'draw' : winner === myColor ? 'win' : 'lose'
  const title = { win: '승리했어요!', lose: '아쉽게 패배했어요', draw: '무승부예요' }[outcome]
  return { score, winner, outcome, title }
}

// 서버/복구 저장소에서 받은 오셀로 상태의 형태만 검사합니다. 규칙 판정은 서버가 수행합니다.
export function isOthelloState(value: unknown): value is OthelloState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<OthelloState>
  const isColor = (color: unknown) => color === null || color === 'black' || color === 'white'
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    !isColor(game.currentTurn) ||
    !isColor(game.passedPlayer) ||
    !Number.isInteger(game.moveCount) ||
    !Array.isArray(game.board) ||
    game.board.length !== 8 ||
    !game.board.every(row => Array.isArray(row) && row.length === 8 && row.every(isColor))
  ) {
    return false
  }
  if (
    game.lastMove !== null &&
    (!game.lastMove ||
      !Number.isInteger(game.lastMove.row) ||
      !Number.isInteger(game.lastMove.col) ||
      game.lastMove.row < 0 ||
      game.lastMove.row > 7 ||
      game.lastMove.col < 0 ||
      game.lastMove.col > 7)
  ) {
    return false
  }
  return true
}
