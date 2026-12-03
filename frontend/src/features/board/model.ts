import type { PlayerColor, Position } from './types.ts'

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

// 오목·커넥트 4 화면 상단의 한 줄 안내입니다. 결과 → 방 종료 → 내 연결 → 상대 연결 순으로 우선합니다.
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
