import { gameStates } from '../model/gameState.ts'
import type { Room } from '../types.ts'
import type { CloseReason } from './types.ts'

// UI의 입력 제한과 안내에 공통으로 사용하는 계산입니다. 실제 허용 여부는 서버에서도 검사합니다.
export const allPlayersConnected = (room: Room) => room.presence.every(player => player.connected)

// 게임마다 상태 필드가 달라서, gameState.ts의 표로 방 종류에 맞는 상태를 읽습니다.
// 판은 방장이 시작을 누를 때 만들어지므로, 상태가 있으면 한 번이라도 게임이 시작된 방입니다.
// 닫힌 방에서 "마지막 보드를 보관했다"는 안내를 보여 줄지 정하는 데 씁니다.
export function isGameStarted(room: Room) {
  return gameStates[room.gameType].read(room) != null
}

// 정상 종료된 판인지 확인합니다. 닫힌 방에서 정상 종료된 판이면 "승패를 기록하지 않는다"는 중단 안내를 숨깁니다.
export function isGameFinished(room: Room) {
  const rule = gameStates[room.gameType]
  const state = rule.read(room)
  return state != null && rule.isFinished(state)
}

export function closedRoomMessage(reason: CloseReason | null) {
  if (reason === 'reconnect_timeout') {
    return '재접속 대기 시간이 지나 종료된 방입니다.'
  }
  if (reason === 'host_left') {
    return '방장이 나가서 종료된 방입니다.'
  }
  if (reason === 'expired') {
    return '방의 유효 시간이 지났습니다. 새 방을 만들어 주세요.'
  }
  return '참가자가 나가서 종료된 방입니다.'
}

// 초가 0이 되어도 브라우저가 임의로 방을 닫지 않습니다. 서버의 종료 상태를 기다립니다.
export function remainingSeconds(deadline: string, serverOffset: number, now: number) {
  return Math.max(0, Math.ceil((Date.parse(deadline) - now - serverOffset) / 1000))
}
