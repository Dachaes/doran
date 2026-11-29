import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 퐁의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const pongApi = {
  paddle: (
    code: string,
    session: RoomSession,
    gameNumber: number,
    targetX: number,
    signal?: AbortSignal,
  ) =>
    requestRoom(code, session, `/paddle`, {
      method: 'PUT',
      body: JSON.stringify({ gameNumber, targetX }),
      signal,
    }),
}
