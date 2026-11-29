import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'
import type { Position } from './types'

// 오셀로의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const othelloApi = {
  move: (code: string, session: RoomSession, position: Position, revision: number) =>
    requestRoom(code, session, `/moves`, {
      method: 'POST',
      body: JSON.stringify({ ...position, revision }),
    }),
}
