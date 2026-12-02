import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 커넥트 4의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const connectFourApi = {
  // 오셀로·오목과 같은 착수 경로를 쓰되 열(col)만 보냅니다. 말이 놓일 행은 서버가 정합니다.
  drop: (code: string, session: RoomSession, col: number, revision: number) =>
    requestRoom(code, session, '/moves', {
      method: 'POST',
      body: JSON.stringify({ col, revision }),
    }),
}
