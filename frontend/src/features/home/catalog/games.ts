import { gameInfo, gameTypes, lobbyPath } from '../../room/model/gameType.ts'

// 게임 선택 화면의 카드 목록입니다. 게임 ID·이름·소개 문구는 room/model/gameType.ts 한 곳에서 관리하고,
// 이 파일은 그 값을 카드에 필요한 모양으로 바꾸기만 합니다.
// 카드 순서는 gameTypes의 개발 순서를 그대로 따르므로, 새 게임은 gameTypes 맨 뒤에 추가합니다.
export const games = gameTypes.map(id => ({
  id,
  name: gameInfo[id].name,
  description: gameInfo[id].description,
  path: lobbyPath(id),
  detail: gameInfo[id].detail,
  genres: gameInfo[id].genres,
}))
