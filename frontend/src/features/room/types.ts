import type { PlayerColor } from '../board/types'
import type { OthelloState } from '../othello/types'
import type { PlayerPresence, CloseReason } from './recovery/types'
import type { MoleState } from '../mole/types'
import type { BellState } from '../bell/types'
import type { PongState } from '../pong/types'
import type { MemoryState } from '../memory/types'
import type { OmokState } from '../omok/types'
import type { SnakeState } from '../snake/types'
import type { ConnectFourState } from '../connect-four/types'
import type { JumpTowerState } from '../jump-tower/types'
import type { CakeStackState } from '../cake-stack/types'
import type { GameType } from './model/gameType'

// 참가자 식별자와 표시 이름을 분리합니다. 닉네임은 인증에 사용하지 않습니다.
export interface Player {
  // 서버가 방 참가 시 발급합니다. 닉네임 대신 비교 및 React key에 사용합니다.
  playerId: string
  nickname: string
  color: PlayerColor
}

// 게임 목록은 model/gameType.ts의 gameTypes 배열 한 곳에서만 관리합니다.
// 기존 코드가 이 파일에서 GameType을 가져오므로 같은 타입을 그대로 다시 내보냅니다.
export type { GameType }

// 참가 대기 → 게임 진행 → 정상 종료, 또는 참가자 퇴장에 의한 방 폐쇄를 구분합니다.
export type RoomStatus = 'waiting' | 'playing' | 'finished' | 'closed'

// 초대받은 사람이 참가하기 전에도 볼 수 있는 최소 정보입니다. 토큰/보드는 포함하지 않습니다.
export interface RoomPreview {
  gameType: GameType
  code: string
  status: RoomStatus
  hostNickname: string
  playerCount: number
  expiresAt: string
}

// 인증된 참가자가 받는 방 전체 상태입니다. 보드는 서버 응답을 기준으로 표시합니다.
export interface Room {
  gameType: GameType
  // 게임별 판 상태입니다. 이 방 게임의 필드에만 값이 있고, 판이 시작되기 전(대기실)에는 모두 null입니다.
  othello?: OthelloState | null
  mole?: MoleState | null
  bell?: BellState | null
  pong?: PongState | null
  memory?: MemoryState | null
  omok?: OmokState | null
  snake?: SnakeState | null
  connectFour?: ConnectFourState | null
  jumpTower?: JumpTowerState | null
  cakeStack?: CakeStackState | null
  code: string
  status: RoomStatus
  players: Player[]
  // 입장·착수 등 상태가 바뀔 때 증가합니다. 숫자가 클수록 최신 상태입니다.
  revision: number
  // 재대결이 시작되거나 게임을 바꿀 때 증가합니다. 지난 판에서 보낸 요청을 새 판에 적용하지 않기 위한 번호입니다.
  gameNumber: number
  // 현재 종료된 판에서 재대결에 동의한 참가자들입니다. 다음 판 시작/퇴장 시 비웁니다.
  rematchReadyPlayerIds: string[]
  // 끝난 판에서 다음 게임을 고르는 중인 참가자의 ID입니다. 아무도 고르지 않으면 null입니다.
  // 먼저 "게임 변경"을 누른 한 사람만 가질 수 있고, 고르는 동안에는 두 사람 모두 재대결을 요청할 수 없습니다.
  // 이 필드가 생기기 전에 저장된 복구 상태에는 없을 수 있어 선택 필드로 둡니다.
  gameChooserPlayerId?: string | null
  // 현재 판에서 상대의 재대결 요청을 거절한 참가자의 ID입니다. 요청했던 사람에게 거절 안내를 보여 줍니다.
  rematchDeclinedPlayerId?: string | null
  // 대기실에서 "준비"를 누른 참가자들입니다. 방장은 준비 대신 "시작"을 누르므로 포함되지 않으며,
  // 게임이 시작되면 서버가 비웁니다. 방장은 players의 첫 번째 참가자입니다.
  readyPlayerIds: string[]
  // 서버의 만료 시각을 표현한 ISO 8601 문자열입니다.
  expiresAt: string
  presence: PlayerPresence[]
  closeReason: CloseReason | null
  // 현재 판을 기권으로 끝낸 참가자의 ID입니다. 기권 없이 진행·종료된 판이면 null이고 재대결 시 비워집니다.
  // 이 필드가 생기기 전에 저장된 복구 상태에는 없을 수 있어 선택 필드로 둡니다.
  forfeitPlayerId?: string | null
  // 서버 시각과 기기 시각의 차이를 보정해 복구 카운트다운을 표시합니다.
  serverTime: string
}

// playerId는 참가자 식별자, token은 그 참가자로 요청할 수 있음을 증명하는 비밀값입니다.
export interface RoomSession {
  gameType: GameType
  playerId: string
  token: string
}

// 생성/입장 직후에만 방 상태와 본인의 참가 토큰을 한 번에 받습니다.
export interface Admission {
  room: Room
  playerId: string
  token: string
}
