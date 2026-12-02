import type { GameType, Room } from '../types.ts'
import { isRoomSnapshot } from '../model/roomSnapshot.ts'
import type { SnakeDirection } from '../../snake/types.ts'

export type ConnectionStatus = 'connecting' | 'connected' | 'reconnecting' | 'offline' | 'closed'
export type RoomSocketMessage =
  | { type: 'room'; room: Room }
  | { type: 'pong' }
  | { type: 'error'; error: { code: string; message: string }; status: number }
// 브라우저가 인증 이후 보내는 게임 입력입니다. 서버는 목표·방향만 받고 위치·판정은 직접 계산합니다.
// paddle은 퐁 패들의 목표 x, direction은 뱀이 다음에 꺾을 방향입니다.
export type RoomClientMessage =
  | { type: 'paddle'; gameNumber: number; targetX: number }
  | { type: 'direction'; gameNumber: number; direction: SnakeDirection }

// 연결 확인(heartbeat) 시간입니다. 서버 설정(room.recovery.heartbeat-timeout-ms=45000)과 맞춰 둡니다.
// 15초마다 ping을 보내고, 45초 동안 아무것도 받지 못하면 서버도 이미 연결을 끊었다고 봅니다.
export const PING_INTERVAL_MS = 15000
export const STALE_CONNECTION_MS = 45000
// 탭으로 돌아와 보낸 확인용 ping의 응답을 기다리는 시간입니다. 넘기면 연결이 죽은 것으로 보고 다시 연결합니다.
export const PROBE_TIMEOUT_MS = 5000

// 탭이 다시 보일 때 연결을 어떻게 확인할지 정하는 순수 함수입니다.
// 오셀로처럼 메시지가 뜸한 게임은 연결이 멀쩡해도 마지막 수신 후 15초 넘게 조용할 수 있습니다.
// 그때 바로 다시 연결하면 서버가 참가자를 잠깐 끊긴 것으로 처리해 상대 화면에 대기 안내가 뜨고,
// 타이밍 벨은 일시정지되어 시각이 밀립니다. 그래서 연결 중이면 먼저 ping으로 살아 있는지만 확인합니다.
export function resumeAction(
  status: ConnectionStatus,
  sinceLastMessageMs: number,
): 'reconnect' | 'probe' {
  return status !== 'connected' || sinceLastMessageMs >= STALE_CONNECTION_MS ? 'reconnect' : 'probe'
}

// 소켓 메시지를 해석하는 순수 함수입니다. 전체 상태 검증은 저장소 복구에서도 공유합니다.
export function decodeRoomMessage(raw: string): RoomSocketMessage | null {
  try {
    const message = JSON.parse(raw)
    if (!message || typeof message !== 'object') {
      return null
    }
    if (message.type === 'pong') {
      return { type: 'pong' }
    }
    if (
      message.type === 'error' &&
      typeof message.error?.code === 'string' &&
      typeof message.error?.message === 'string' &&
      Number.isInteger(message.status)
    ) {
      return message
    }
    return message.type === 'room' && isRoomSnapshot(message.room) ? message : null
  } catch {
    return null
  }
}

// HTTPS 페이지는 암호화된 wss를 사용합니다. 토큰은 URL에 넣지 않고 첫 프레임으로만 보냅니다.
export function roomSocketUrl(origin: string, code: string, gameType: GameType) {
  const url = new URL(`/ws/games/${gameType}/rooms/` + encodeURIComponent(code), origin)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}
