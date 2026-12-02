import type { QueryClient } from '@tanstack/react-query'
import type { GameType, Room, RoomSession } from '../types.ts'
import { saveRoomSnapshot } from '../recovery/recoveryStorage.ts'

// HTTP 착수 응답과 WebSocket 상태 알림은 어느 쪽이 먼저 도착할지 정해져 있지 않습니다.
// 같은 버전은 재사용하고, 오래된 응답으로 보드가 되돌아가지 않도록 공통 비교 함수를 사용합니다.
export function keepNewestRoom(previous: Room | undefined, incoming: Room): Room {
  return previous &&
    previous.gameType === incoming.gameType &&
    previous.code === incoming.code &&
    previous.revision >= incoming.revision
    ? previous
    : incoming
}

// 퐁은 위치만 바뀐 상태가 초당 약 50번, 뱀은 한 칸 전진마다(초당 약 7번) 옵니다.
// 매번 sessionStorage에 동기로 쓰면 메인 스레드가 막혀 화면이 끊길 수 있으므로,
// 위치 외의 정보가 바뀌었거나 마지막 저장 후 1초가 지났을 때만 저장합니다.
// 다른 게임은 모든 상태 변경이 의미 있으므로 지금처럼 매번 저장합니다.
const SNAPSHOT_INTERVAL_MS = 1000
const savedSnapshots = new Map<string, { at: number; milestone: string }>()

// 위치가 자주 바뀌는 게임마다, 위치를 뺀 "복구 화면에 의미 있는 정보"를 고릅니다.
// 이 표에 없는 게임은 모든 상태를 바로 저장합니다.
const frequentGames: Partial<Record<GameType, (room: Room) => unknown[]>> = {
  pong: room => [
    room.pong?.paused,
    room.pong?.finished,
    room.pong?.servingPlayerId,
    room.pong?.paddles.map(paddle => paddle.score),
  ],
  snake: room => [
    room.snake?.paused,
    room.snake?.finished,
    room.snake?.winnerPlayerId,
    room.snake?.snakes.map(snake => [snake.alive, snake.score]),
  ],
}

// 위치와 서버 시각을 뺀, 복구 화면에 의미 있는 정보만 모은 비교용 문자열입니다.
function milestone(room: Room) {
  return JSON.stringify([
    room.status,
    room.gameNumber,
    room.closeReason,
    room.players,
    room.presence,
    room.rematchReadyPlayerIds,
    room.readyPlayerIds,
    frequentGames[room.gameType]?.(room),
  ])
}

// 마지막으로 저장한 시각과 비교용 문자열을 기록합니다.
export function snapshotRecord(room: Room, now: number) {
  return { at: now, milestone: milestone(room) }
}

export function shouldSaveSnapshot(
  room: Room,
  now: number,
  previous: { at: number; milestone: string } | undefined,
) {
  return (
    !frequentGames[room.gameType] ||
    !previous ||
    now - previous.at >= SNAPSHOT_INTERVAL_MS ||
    previous.milestone !== milestone(room)
  )
}

export const roomQueryKey = (code: string, playerId: string, gameType: GameType) =>
  ['room', gameType, code, playerId] as const

// 저장 기록(savedSnapshots)과 화면 캐시에서 같은 방·참가자를 함께 찾기 위한 키입니다.
const snapshotKey = (code: string, session: RoomSession) =>
  `${session.gameType}:${code}:${session.playerId}`

// 로비로 돌아갈 때 그 방의 화면 캐시와 저장 기록을 함께 지웁니다.
// 저장 기록은 모듈 변수라 지우지 않으면 방을 옮겨 다닐수록 계속 쌓입니다.
export function forgetRoom(client: QueryClient, code: string, session: RoomSession) {
  savedSnapshots.delete(snapshotKey(code, session))
  client.removeQueries({
    queryKey: roomQueryKey(code, session.playerId, session.gameType),
    exact: true,
  })
}

// 메모리 캐시는 서버에서 받은 상태만 비교합니다. 디스크의 손상된 큰 revision이 서버를 이길 수 없습니다.
// HTTP와 소켓 모두 이 함수를 거쳐 화면과 복구용 저장소에 같은 최신 상태를 남깁니다.
export function receiveRoom(client: QueryClient, session: RoomSession, room: Room): Room {
  if (room.gameType !== session.gameType) {
    throw new Error('다른 게임의 방 정보는 적용할 수 없습니다.')
  }
  const accepted = client.setQueryData<Room>(
    roomQueryKey(room.code, session.playerId, session.gameType),
    previous => keepNewestRoom(previous, room),
  )
  if (accepted?.revision === room.revision) {
    const key = snapshotKey(room.code, session)
    const now = Date.now()
    if (shouldSaveSnapshot(room, now, savedSnapshots.get(key))) {
      saveRoomSnapshot(room, session)
      if (frequentGames[room.gameType]) {
        savedSnapshots.set(key, snapshotRecord(room, now))
      }
    }
  }
  return accepted ?? room
}
