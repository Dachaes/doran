import type { QueryClient } from '@tanstack/react-query'
import type { GameType, Room, RoomSession } from '../types.ts'
import { forgetRoom, receiveRoom } from '../model/roomCache.ts'
import { clearSession, saveSession } from '../model/session.ts'

// 게임 변경을 확인하면 서버는 같은 방(같은 코드·참가자·토큰)의 gameType만 바꿉니다.
// 그런데 브라우저 쪽은 참가 정보 저장 키, 복구용 보드, 화면 캐시, 주소, 소켓 주소가 모두 게임 종류별로 나뉘어 있습니다.
// 이 파일은 "지금 게임의 참가 정보"를 "바뀐 게임의 참가 정보"로 옮기는 일만 맡습니다. 주소 이동은 호출한 쪽이 합니다.

// sessionStorage가 차단된 브라우저에서도 새 게임 주소에서 참가 정보를 찾을 수 있도록 메모리에도 남겨 둡니다.
// 새 화면이 StrictMode에서 두 번 읽어도 같은 값을 받도록, 읽을 때 지우지 않고 다음 이동 때 덮어씁니다.
let changed: { code: string; session: RoomSession } | null = null

// 바뀐 게임의 참가 정보를 저장하고, 지난 게임의 저장 정보와 캐시를 지운 뒤 새 참가 정보를 돌려줍니다.
// room이 있으면(소켓·확인 응답으로 바뀐 방을 받은 경우) 새 게임의 캐시에 미리 넣어 이동 직후 바로 대기실을 그립니다.
export function adoptChangedGame(
  client: QueryClient,
  code: string,
  session: RoomSession,
  gameType: GameType,
  room?: Room,
): RoomSession {
  const next: RoomSession = { ...session, gameType }
  forgetRoom(client, code, session)
  clearSession(code, session.gameType)
  saveSession(code, next)
  changed = { code, session: next }
  if (room) {
    receiveRoom(client, next, room)
  }
  return next
}

// 새 게임 주소의 방 화면이 참가 정보를 찾을 때, 저장소에서 못 찾은 경우의 마지막 수단입니다.
export function changedGameSession(code: string, gameType: GameType): RoomSession | undefined {
  return changed?.code === code && changed.session.gameType === gameType
    ? changed.session
    : undefined
}
