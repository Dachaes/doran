import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 오목에만 있는 입력 계약입니다. 착수는 판 게임 공통 요청(board/api.ts)을 씁니다.
// 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const omokApi = {
  // 토글이 아니라 원하는 값을 보냅니다. gameNumber로 지난 판의 늦은 요청을 서버가 거절합니다.
  setOptions: (code: string, session: RoomSession, allowDoubleThree: boolean, gameNumber: number) =>
    requestRoom(code, session, '/omok-options', {
      method: 'PUT',
      body: JSON.stringify({ allowDoubleThree, gameNumber }),
    }),
}
