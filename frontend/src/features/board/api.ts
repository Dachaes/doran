import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 판 게임(오델로·오목·커넥트 4)의 착수 위치입니다.
// 오델로·오목은 교차점(row, col)을 보내고, 커넥트 4는 열(col)만 보냅니다. 말이 놓일 행은 서버가 정합니다.
export interface BoardMove {
  row?: number
  col: number
}

// 세 게임이 함께 쓰는 착수 요청입니다. 서버가 방의 게임 종류에 맞는 규칙을 적용합니다.
// 인증과 응답 검증은 공통 전송 함수(requestRoom)가 처리합니다.
export const boardApi = {
  move: (code: string, session: RoomSession, move: BoardMove, revision: number) =>
    requestRoom(code, session, '/moves', {
      method: 'POST',
      body: JSON.stringify({ ...move, revision }),
    }),
}
