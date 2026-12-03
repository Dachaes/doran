import type { Room } from '../types.ts'

// 기권 결과를 화면에 보여 줄 때 쓰는 순수 함수 모음입니다. 기권 처리와 승패 판정은 서버가 합니다.

type ForfeitRoom = Pick<Room, 'players' | 'forfeitPlayerId'>

// 현재 판을 기권한 참가자의 ID입니다. 기권 없이 진행·종료된 판이면 null입니다.
// 이 필드가 없던 때 저장된 복구 상태(undefined)도 기권이 없는 것으로 봅니다.
export const forfeitPlayerOf = (room: ForfeitRoom) => room.forfeitPlayerId ?? null

// 기권으로 끝난 판의 안내 문구입니다. 같은 판이라도 보는 사람에 따라 주어가 달라집니다.
// 예: 내가 기권 → '내가 기권해 이번 판이 끝났어요.', 민서가 기권 → '민서님이 기권해 이번 판이 끝났어요.'
export function forfeitMessage(room: ForfeitRoom, playerId: string) {
  const forfeitPlayerId = forfeitPlayerOf(room)
  if (forfeitPlayerId === null) {
    return null
  }
  if (forfeitPlayerId === playerId) {
    return '내가 기권해 이번 판이 끝났어요.'
  }
  const nickname = room.players.find(player => player.playerId === forfeitPlayerId)?.nickname
  return `${nickname ?? '상대'}님이 기권해 이번 판이 끝났어요.`
}

// 기권하지 않은 참가자(승자)입니다. 기권이 없으면 null입니다.
// 오델로·두더지 잡기처럼 상태에 승자 필드가 없는 게임이 결과 제목을 정할 때 씁니다.
export function forfeitWinner(room: ForfeitRoom) {
  const forfeitPlayerId = forfeitPlayerOf(room)
  if (forfeitPlayerId === null) {
    return null
  }
  return room.players.find(player => player.playerId !== forfeitPlayerId) ?? null
}
