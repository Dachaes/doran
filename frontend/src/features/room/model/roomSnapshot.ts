import type { Room } from '../types.ts'
import { gameStates } from './gameState.ts'
import { isGameType } from './gameType.ts'

const isDate = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value))

// 소켓 응답과 저장된 보드에 같은 검증을 적용합니다. TypeScript 타입만으로 외부 JSON을 신뢰하지 않습니다.
export function isRoomSnapshot(value: unknown): value is Room {
  if (!value || typeof value !== 'object') {
    return false
  }
  const room = value as Partial<Room>
  if (
    typeof room.code !== 'string' ||
    !/^[A-HJ-NP-Z2-9]{6}$/.test(room.code) ||
    !Number.isSafeInteger(room.revision) ||
    room.revision! < 0 ||
    !Number.isSafeInteger(room.gameNumber) ||
    room.gameNumber! < 1 ||
    !['waiting', 'playing', 'finished', 'closed'].includes(room.status!) ||
    !isDate(room.expiresAt) ||
    !isDate(room.serverTime) ||
    !Array.isArray(room.players) ||
    room.players.length < 1 ||
    room.players.length > 2
  ) {
    return false
  }
  if (
    !room.players.every(
      player =>
        player &&
        typeof player.playerId === 'string' &&
        typeof player.nickname === 'string' &&
        ['black', 'white'].includes(player.color),
    )
  ) {
    return false
  }
  const playerIds = new Set(room.players.map(player => player.playerId))
  if (playerIds.size !== room.players.length) {
    return false
  }
  // 재대결 동의와 대기실 준비 목록은 모두 이 방 참가자의 ID만 한 번씩 담아야 합니다.
  const isPlayerIdList = (ids: unknown) =>
    Array.isArray(ids) && new Set(ids).size === ids.length && ids.every(id => playerIds.has(id))
  if (!isPlayerIdList(room.rematchReadyPlayerIds) || !isPlayerIdList(room.readyPlayerIds)) {
    return false
  }
  // 방장(첫 번째 참가자)은 준비 대신 시작을 누르므로 준비 목록에 있으면 잘못된 응답입니다.
  if (room.readyPlayerIds!.includes(room.players[0].playerId)) {
    return false
  }
  // 각 참가자의 접속 정보가 하나씩 있어야 합니다. 연결된 사람에게 복귀 기한이 있으면 잘못된 응답입니다.
  if (
    !Array.isArray(room.presence) ||
    room.presence.length !== room.players.length ||
    new Set(room.presence.map(player => player?.playerId)).size !== playerIds.size ||
    !room.presence.every(
      player =>
        player &&
        playerIds.has(player.playerId) &&
        typeof player.connected === 'boolean' &&
        (player.reconnectDeadline === null || isDate(player.reconnectDeadline)) &&
        (!player.connected || player.reconnectDeadline === null),
    )
  ) {
    return false
  }
  if (
    room.status === 'closed'
      ? !['left', 'host_left', 'reconnect_timeout', 'expired'].includes(room.closeReason!)
      : room.closeReason !== null
  ) {
    return false
  }
  // 기권한 사람은 이 방의 참가자여야 하고, 끝난 판(finished) 또는 그 뒤에 닫힌 방에만 있을 수 있습니다.
  // 이 필드가 없던 때 저장된 복구 상태(undefined)는 기권이 없는 것으로 봅니다.
  const forfeitPlayerId = room.forfeitPlayerId ?? null
  if (
    forfeitPlayerId !== null &&
    (!playerIds.has(forfeitPlayerId) || (room.status !== 'finished' && room.status !== 'closed'))
  ) {
    return false
  }
  // 게임을 고르는 사람은 이 방의 참가자여야 하고 끝난 판에만 있을 수 있습니다. 방이 닫히면 서버가 비웁니다.
  const gameChooserPlayerId = room.gameChooserPlayerId ?? null
  if (
    gameChooserPlayerId !== null &&
    (!playerIds.has(gameChooserPlayerId) || room.status !== 'finished')
  ) {
    return false
  }
  // 재대결을 거절한 사람도 이 방의 참가자여야 하며, 끝난 판이나 그 뒤에 닫힌 방에만 남습니다.
  const rematchDeclinedPlayerId = room.rematchDeclinedPlayerId ?? null
  if (
    rematchDeclinedPlayerId !== null &&
    (!playerIds.has(rematchDeclinedPlayerId) ||
      (room.status !== 'finished' && room.status !== 'closed'))
  ) {
    return false
  }
  // 게임별 상태 필드와 형식 검사는 gameState.ts의 표에서 찾습니다. 모르는 게임 종류는 거절합니다.
  if (!isGameType(room.gameType)) {
    return false
  }
  const rule = gameStates[room.gameType]
  const state = rule.read(room)
  // 모든 게임은 방장이 시작을 눌러야 판이 생깁니다. 대기실(또는 시작 전에 닫힌 방)에는 상태가 없습니다.
  // 대기실에는 방장 혼자 있을 수도, 상대가 들어와 준비 중일 수도 있습니다.
  if (state == null) {
    return (room.status === 'waiting' || room.status === 'closed') && forfeitPlayerId === null
  }
  // 판이 있으면 두 사람이 모두 있어야 하고, 방 상태와 판의 종료 여부가 서로 맞아야 합니다.
  // 퇴장·만료로 닫힌 방은 판 도중에도 닫힐 수 있으므로 종료 여부 비교에서 뺍니다.
  // 기권한 판은 방이 닫혔더라도 판 자체는 끝나 있어야 합니다.
  return (
    room.players.length === 2 &&
    room.status !== 'waiting' &&
    rule.isState(state, playerIds, forfeitPlayerId) &&
    (room.status === 'closed' || rule.isFinished(state) === (room.status === 'finished')) &&
    (forfeitPlayerId === null || rule.isFinished(state))
  )
}
