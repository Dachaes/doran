import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 타이밍 벨의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const bellApi = {
  ring: (code: string, session: RoomSession, gameNumber: number) =>
    requestRoom(code, session, `/rings`, { method: 'POST', body: JSON.stringify({ gameNumber }) }),
}
