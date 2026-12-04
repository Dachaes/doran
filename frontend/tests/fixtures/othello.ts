import type { Cell, OthelloState } from '../../src/features/othello/types'

const BOARD_SIZE = 8

// 테스트 응답에 필요한 초기 상태만 준비합니다. 게임 진행 규칙은 서버에서 검증합니다.
// 중앙의 흑·백 두 개씩을 배치하고 흑 차례로 시작합니다.
export function createInitialGame(): OthelloState {
  // 행마다 새 배열을 만들어 한 행 수정이 다른 행에 함께 반영되는 참조 공유를 피합니다.
  const board: Cell[][] = Array.from({ length: BOARD_SIZE }, () =>
    Array<Cell>(BOARD_SIZE).fill(null),
  )
  board[3][3] = 'white'
  board[3][4] = 'black'
  board[4][3] = 'black'
  board[4][4] = 'white'
  return {
    board,
    currentTurn: 'black',
    status: 'playing',
    lastMove: null,
    passedPlayer: null,
    moveCount: 0,
    winner: null,
  }
}
