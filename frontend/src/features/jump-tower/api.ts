import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'
import type { JumpDirection } from './types'

// 점프 타워의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const jumpTowerApi = {
  // 방향과 누른 시간만 보냅니다. 힘·궤적·착지·승패는 서버가 계산해 방 상태로 돌려줍니다.
  // gameNumber와 revision으로 재대결 전 판이나 오래된 화면에서 보낸 늦은 입력을 서버가 거절합니다.
  jump: (
    code: string,
    session: RoomSession,
    input: { direction: JumpDirection; chargeMillis: number; gameNumber: number; revision: number },
  ) =>
    requestRoom(code, session, '/jumps', {
      method: 'POST',
      body: JSON.stringify(input),
    }),
}
