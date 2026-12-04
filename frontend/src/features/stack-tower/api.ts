import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

// 스택 타워의 입력 계약입니다. 인증과 응답 검증은 공통 전송 함수를 사용합니다.
export const stackTowerApi = {
  // 위치는 보내지 않습니다. 서버가 누른 시각(pressedAt, 서버 기준 epoch 밀리초)으로 움직이는 층의 위치를 계산합니다.
  // 서버는 누른 시각을 도착 시각 직전의 짧은 범위 안에서만 믿고, 그보다 이르면 범위 끝으로 맞춥니다.
  // gameNumber와 dropCount(화면이 본 떨어뜨린 횟수)로 재대결 전 판이나 이미 처리된 뒤 늦게 도착한 입력을 서버가 거절합니다.
  drop: (
    code: string,
    session: RoomSession,
    input: { gameNumber: number; dropCount: number; pressedAt: number },
  ) =>
    requestRoom(code, session, '/drops', {
      method: 'POST',
      body: JSON.stringify(input),
    }),
}
