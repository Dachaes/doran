import { request, RoomApiError } from './request'
import type { Admission, GameType, Room, RoomPreview, RoomSession } from '../types'
import { isGameType } from '../model/gameType'
import { isRoomSnapshot } from '../model/roomSnapshot'

// 다른 게임/구버전 서버 응답을 성공한 입장으로 저장하거나 화면에 적용하지 않습니다.
function checkedRoom(room: Room, gameType: GameType, code?: string): Room {
  if (!isRoomSnapshot(room) || room.gameType !== gameType || (code && room.code !== code)) {
    throw new RoomApiError(
      '선택한 게임과 서버의 방 정보가 다릅니다. 새로고침 후 다시 시도해 주세요.',
      'GAME_TYPE_MISMATCH',
      409,
    )
  }
  return room
}

async function checkedAdmission(
  promise: Promise<Admission>,
  gameType: GameType,
  code?: string,
): Promise<Admission> {
  const admission = await promise
  checkedRoom(admission.room, gameType, code)
  if (
    !admission.room.players.some(player => player.playerId === admission.playerId) ||
    typeof admission.token !== 'string' ||
    !admission.token
  ) {
    throw new RoomApiError(
      '참가 정보를 확인할 수 없습니다. 다시 시도해 주세요.',
      'INVALID_SESSION',
      401,
    )
  }
  return admission
}

async function preview(
  code: string,
  gameType?: GameType,
  signal?: AbortSignal,
): Promise<RoomPreview> {
  const room = await request<RoomPreview>(
    `/${encodeURIComponent(code)}`,
    { signal },
    undefined,
    gameType,
  )
  if (
    !isGameType(room.gameType) ||
    room.code !== code ||
    (gameType && room.gameType !== gameType)
  ) {
    throw new RoomApiError(
      '선택한 게임의 방이 아닙니다. 초대 링크를 확인해 주세요.',
      'GAME_TYPE_MISMATCH',
      409,
    )
  }
  return room
}

// URL과 요청 데이터 구성을 모아 둡니다. 화면은 fetch의 세부 사항을 몰라도 됩니다.
// create/join은 참가 토큰 발급, preview는 공개 조회, 나머지는 참가자 전용입니다.
export const roomApi = {
  create: (nickname: string, gameType: GameType) =>
    checkedAdmission(
      request<Admission>(
        '',
        { method: 'POST', body: JSON.stringify({ nickname, gameType }) },
        undefined,
        gameType,
      ),
      gameType,
    ),

  preview: (code: string, gameType: GameType, signal?: AbortSignal) =>
    preview(code, gameType, signal),
  // 초대번호(방 코드)만 알 때 어떤 게임의 방인지 찾습니다. 서버의 /api/rooms/{code}를 씁니다.
  lookupInvite: (code: string, signal?: AbortSignal) => preview(code, undefined, signal),
  join: (code: string, nickname: string, gameType: GameType) =>
    checkedAdmission(
      request<Admission>(
        `/${encodeURIComponent(code)}/players`,
        { method: 'POST', body: JSON.stringify({ nickname }) },
        undefined,
        gameType,
      ),
      gameType,
      code,
    ),
  state: (code: string, session: RoomSession, signal?: AbortSignal) =>
    requestRoom(code, session, '/state', { signal }),

  // 퇴장 성공은 본문 없는 204 응답이므로 방 상태 검증(requestRoom)을 거치지 않습니다.
  leave: (code: string, session: RoomSession) =>
    request<void>(`/${encodeURIComponent(code)}/players/me`, { method: 'DELETE' }, session),
  // 대기실에서 방장이 아닌 참가자가 준비/준비 취소를 합니다. 토글이 아닌 원하는 상태를 보냅니다.
  ready: (code: string, session: RoomSession, ready: boolean) =>
    requestRoom(code, session, '/ready', { method: 'PUT', body: JSON.stringify({ ready }) }),
  // 방장이 게임을 시작합니다. 다른 참가자가 모두 준비했는지는 서버가 최종 판단합니다.
  start: (code: string, session: RoomSession) =>
    requestRoom(code, session, '/start', { method: 'POST' }),
  // 진행 중인 판을 기권합니다. 게임 번호로 재대결 직전 화면의 늦은 요청이 새 판을 끝내지 못하게 합니다.
  forfeit: (code: string, session: RoomSession, gameNumber: number) =>
    requestRoom(code, session, '/forfeit', {
      method: 'POST',
      body: JSON.stringify({ gameNumber }),
    }),
  rematch: (code: string, session: RoomSession, gameNumber: number, ready: boolean) =>
    requestRoom(code, session, '/rematch', {
      method: 'PUT',
      body: JSON.stringify({ gameNumber, ready }),
    }),
  // 상대의 재대결 요청을 거절합니다. 누구의 요청을 지울지는 서버가 토큰으로 정합니다.
  declineRematch: (code: string, session: RoomSession, gameNumber: number) =>
    requestRoom(code, session, '/rematch/decline', {
      method: 'POST',
      body: JSON.stringify({ gameNumber }),
    }),
  // 끝난 판에서 다음 게임을 고르는 주도권을 잡거나(choosing=true) 놓습니다(false).
  gameChange: (code: string, session: RoomSession, gameNumber: number, choosing: boolean) =>
    requestRoom(code, session, '/game-change', {
      method: 'PUT',
      body: JSON.stringify({ gameNumber, choosing }),
    }),
  // 고른 게임으로 방을 바꿉니다. 요청은 지금 게임의 주소로 보내고, 응답은 바뀐 게임(gameType)의 방이어야 합니다.
  // 그래서 다른 요청과 달리 세션의 게임이 아니라 고른 게임으로 응답을 검사합니다.
  confirmGameChange: async (
    code: string,
    session: RoomSession,
    gameNumber: number,
    gameType: GameType,
  ) => {
    const room = await request<Room>(
      `/${encodeURIComponent(code)}/game-change/confirm`,
      { method: 'POST', body: JSON.stringify({ gameNumber, gameType }) },
      session,
    )
    return checkedRoom(room, gameType, code)
  },
}

// 참가 후의 모든 방 API(공통 기능과 게임별 입력)가 공통 인증과 방 상태 검증을 거쳐 응답을 받도록 합니다.
// 함수 선언은 호이스팅되므로 위의 roomApi에서도 사용할 수 있습니다.
export async function requestRoom(
  code: string,
  session: RoomSession,
  path: string,
  options: RequestInit,
): Promise<Room> {
  const room = await request<Room>(`/${encodeURIComponent(code)}${path}`, options, session)
  return checkedRoom(room, session.gameType, code)
}
