import { boardResult, isBoardCell, isBoardGrid, isBoardPosition } from '../board/model.ts'
import type { Board, DiscColor, OthelloState, Position } from './types.ts'

// 화면의 착수 힌트·점수 계산과 규칙 테스트에 쓰는 순수 함수 모음입니다.
// 온라인 게임의 최종 착수 검증은 백엔드 OthelloRules가 수행합니다.
// 흑·백 이름(STONE_LABEL)은 판 게임 공통 모듈(board/model.ts)에 있습니다.
export const BOARD_SIZE = 8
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

// 끝난 판의 결과를 내 돌 색 기준으로 보여 줍니다. 승패는 서버가 정한 winner를 그대로 씁니다.
// 같은 결과라도 내 색에 따라 승리/패배 문구가 다릅니다. winner가 null이면 무승부입니다.
// 점수(돌 개수)는 결과 화면에 보여 주기 위해서만 셉니다.
export function getGameResult(game: Pick<OthelloState, 'board' | 'winner'>, myColor: DiscColor) {
  const score = getScore(game.board)
  const { outcome, title } = boardResult(game.winner, myColor)
  return { score, winner: game.winner, outcome, title }
}

// 서버/복구 저장소에서 받은 오델로 상태의 형태만 검사합니다. 규칙 판정은 서버가 수행합니다.
// 종료되면 차례가 없고 패스가 없을 수 있으므로 currentTurn·passedPlayer는 null도 허용합니다.
// forfeit가 true이면 기권으로 끝난 판입니다. 기권 종료에는 반드시 승자가 있습니다.
// winner가 없는 예전 형식(승자 필드가 생기기 전 복구 저장소의 상태)은 무승부로 잘못 보이지 않도록 거절합니다.
export function isOthelloState(value: unknown, forfeit = false): value is OthelloState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<OthelloState>
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    !isBoardCell(game.currentTurn) ||
    !isBoardCell(game.passedPlayer) ||
    !isBoardCell(game.winner) ||
    !Number.isInteger(game.moveCount) ||
    !isBoardGrid(game.board, BOARD_SIZE) ||
    !(game.lastMove === null || isBoardPosition(game.lastMove, BOARD_SIZE))
  ) {
    return false
  }
  // 진행 중에는 승자가 없고, 기권으로 끝난 판에는 승자가 있습니다. 정상 종료는 무승부(null)도 됩니다.
  // 기권 기록이 있는데 판이 진행 중인 경우는 방 응답 검사(roomSnapshot.ts)가 거절합니다.
  if (game.status === 'playing') {
    return game.winner === null
  }
  return !forfeit || game.winner !== null
}
