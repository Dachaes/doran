import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'
import type { Position } from './types'

// 오목의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const omokApi = {
  // 오델로와 같은 착수 경로를 씁니다. 서버가 방의 게임 종류에 맞는 규칙을 적용합니다.
  move: (code: string, session: RoomSession, position: Position, revision: number) =>
    requestRoom(code, session, '/moves', {
      method: 'POST',
      body: JSON.stringify({ ...position, revision }),
    }),
  // 토글이 아니라 원하는 값을 보냅니다. gameNumber로 지난 판의 늦은 요청을 서버가 거절합니다.
  setOptions: (code: string, session: RoomSession, allowDoubleThree: boolean, gameNumber: number) =>
    requestRoom(code, session, '/omok-options', {
      method: 'PUT',
      body: JSON.stringify({ allowDoubleThree, gameNumber }),
    }),
}
