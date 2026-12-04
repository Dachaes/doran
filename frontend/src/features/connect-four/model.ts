import { isLineBoardState } from '../board/model.ts'
import type { ConnectFourBoard, ConnectFourState, PieceColor } from './types.ts'

// 화면 표시와 응답 형태 검사에 쓰는 순수 함수 모음입니다.
// 착지 위치·가득 찬 열·네 개 연결 같은 규칙 판정은 백엔드 ConnectFourRules가 수행합니다.
// 승패 문구(boardResult)는 판 게임 공통 모듈(board/model.ts)에 있습니다.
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

// 서버/복구 저장소에서 받은 커넥트 4 상태의 형태만 검사합니다. 승패 판정은 서버가 수행합니다.
// forfeit가 true이면 기권으로 끝난 판입니다. 승자는 있지만 줄을 이어 이긴 것이 아니므로 승리한 줄이 비어 있습니다.
export function isConnectFourState(value: unknown, forfeit = false): value is ConnectFourState {
  return (
    isLineBoardState(value, {
      rows: CONNECT_FOUR_ROWS,
      cols: CONNECT_FOUR_COLUMNS,
      isWinningLength: length => length >= 4,
      forfeit,
    }) && value.moveCount <= CONNECT_FOUR_ROWS * CONNECT_FOUR_COLUMNS
  )
}
