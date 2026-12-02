// playerId 하나에 소켓이 여러 개여도 하나 이상 살아 있으면 연결 상태를 유지합니다.
export interface PlayerPresence {
  playerId: string
  connected: boolean
  reconnectDeadline: string | null
}

// host_left는 게임 시작 전 대기실에서 방장이 나가 닫힌 방입니다. left는 시작 후 누군가 나간 경우입니다.
export type CloseReason = 'left' | 'host_left' | 'reconnect_timeout' | 'expired'
