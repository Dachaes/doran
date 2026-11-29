import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 두더지 잡기의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const moleApi = {
  hit: (
    code: string,
    session: RoomSession,
    hole: number,
    moleId: number | null,
    gameNumber: number,
  ) =>
    requestRoom(code, session, `/hits`, {
      method: 'POST',
      body: JSON.stringify({ hole, moleId, gameNumber }),
    }),
}
