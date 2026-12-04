import type { LineBoardState, PlayerColor, Position } from './types.ts'

// 판 게임(오델로·오목·커넥트 4)이 함께 쓰는 화면 표시용 순수 함수 모음입니다.
// 승패·착수 가능 여부 같은 규칙 판정은 백엔드가 수행합니다.

// 흑·백 돌의 이름입니다. 오델로와 오목이 함께 씁니다. 커넥트 4는 빨강·노랑 이름을 따로 둡니다.
export const STONE_LABEL: Record<PlayerColor, string> = { black: '흑', white: '백' }

export const isPlayerColor = (value: unknown): value is PlayerColor =>
  value === 'black' || value === 'white'

// 판의 한 칸입니다. null은 빈칸입니다.
export const isBoardCell = (value: unknown) => value === null || isPlayerColor(value)

// rows×cols 판 안의 정수 좌표인지 확인합니다. 2.5 같은 소수도 좌표로 허용하지 않습니다.
export function isBoardPosition(value: unknown, rows: number, cols = rows): value is Position {
  if (!value || typeof value !== 'object') {
    return false
  }
  const { row, col } = value as Partial<Position>
  return (
    Number.isInteger(row) &&
    Number.isInteger(col) &&
    row! >= 0 &&
    row! < rows &&
    col! >= 0 &&
    col! < cols
  )
}

// 외부 JSON이 rows×cols 크기의 판이고 모든 칸이 빈칸 또는 돌인지 확인합니다.
export function isBoardGrid(value: unknown, rows: number, cols = rows) {
  return (
    Array.isArray(value) &&
    value.length === rows &&
    value.every(row => Array.isArray(row) && row.length === cols && row.every(isBoardCell))
  )
}

// 오목·커넥트 4의 공통 상태 형식을 검사합니다. 실제 승패나 줄의 연결 여부는 서버가 판정합니다.
// 게임마다 다른 판 크기·승리한 줄 길이 조건을 받아, 종료·기권 검사를 한곳에서 유지합니다.
export function isLineBoardState(
  value: unknown,
  {
    rows,
    cols = rows,
    isWinningLength,
    forfeit,
  }: {
    rows: number
    cols?: number
    isWinningLength: (length: number) => boolean
    forfeit: boolean
  },
): value is LineBoardState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<LineBoardState>
  const isPosition = (position: unknown) => isBoardPosition(position, rows, cols)
  if (
    (game.status !== 'playing' && game.status !== 'finished') ||
    !Number.isInteger(game.moveCount) ||
    game.moveCount! < 0 ||
    !isBoardGrid(game.board, rows, cols) ||
    !Array.isArray(game.winningLine) ||
    !game.winningLine.every(isPosition) ||
    (game.lastMove !== null && !isPosition(game.lastMove))
  ) {
    return false
  }
  // 진행 중에는 차례만 있고, 기권 종료에는 승자만 있습니다.
  if (game.status === 'playing') {
    return isPlayerColor(game.currentTurn) && game.winner === null && game.winningLine.length === 0
  }
  if (forfeit) {
    return game.currentTurn === null && isPlayerColor(game.winner) && game.winningLine.length === 0
  }
  // 정상 종료에서는 무승부의 빈 줄 또는 게임별 길이 조건을 만족한 승리한 줄을 받습니다.
  return (
    game.currentTurn === null &&
    (game.winner === null
      ? game.winningLine.length === 0
      : isPlayerColor(game.winner) && isWinningLength(game.winningLine.length))
  )
}

export type BoardOutcome = 'win' | 'lose' | 'draw'
const RESULT_TITLE: Record<BoardOutcome, string> = {
  win: '승리했어요!',
  lose: '아쉽게 패배했어요',
  draw: '무승부예요',
}

// 같은 최종 상태라도 내 색상에 따라 승리/패배 문구가 달라집니다. winner가 null이면 무승부입니다.
export function boardResult(winner: PlayerColor | null, myColor: PlayerColor) {
  const outcome: BoardOutcome = winner === null ? 'draw' : winner === myColor ? 'win' : 'lose'
  return { outcome, title: RESULT_TITLE[outcome] }
}

// 판 게임(오델로·오목·커넥트 4) 화면 상단의 한 줄 안내입니다. 결과 → 방 종료 → 내 연결 → 상대 연결 순으로 우선합니다.
// 위 상황이 모두 아니면 게임마다 정한 진행 중 문구(차례 안내 등)를 보여 줍니다.
export function turnBoardMessage({
  finished,
  closed,
  connected,
  bothConnected,
  playing,
}: {
  // 판이 끝났을 때의 결과 문구입니다. 진행 중이면 null입니다.
  finished: string | null
  closed: boolean
  connected: boolean
  bothConnected: boolean
  playing: string
}) {
  if (finished) {
    return finished
  }
  if (closed) {
    return '대결이 종료됐어요.'
  }
  if (!connected) {
    return '연결 복구 중이에요.'
  }
  if (!bothConnected) {
    return '상대 연결을 기다리며 잠시 멈췄어요.'
  }
  return playing
}
