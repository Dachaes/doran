import { isBellState } from '../../bell/model.ts'
import { isStackTowerState } from '../../stack-tower/model.ts'
import { isConnectFourState } from '../../connect-four/model.ts'
import { isJumpUpState } from '../../jump-up/model.ts'
import { isMemoryState } from '../../memory/model.ts'
import { isMoleState } from '../../mole/model.ts'
import { isOmokState } from '../../omok/model.ts'
import { isOthelloState } from '../../othello/model.ts'
import { isPongState } from '../../pong/model.ts'
import { isSnakeState } from '../../snake/model.ts'
import type { GameType, Room } from '../types.ts'

// 서버 응답(Room)은 게임마다 상태를 다른 필드에 담습니다. 오델로는 othello, 두더지 잡기는 mole처럼
// 필드 이름이 백엔드 RoomView와 같습니다. 이 파일은 게임마다 "어느 필드를 읽는지",
// "형식이 맞는지", "정상 종료됐는지"를 한 항목으로 모읍니다.
// 방 응답 검증(roomSnapshot.ts)과 종료 안내(recoveryState.ts)가 이 표를 함께 사용합니다.

// 한 게임의 상태를 다루는 방법입니다. S는 그 게임의 상태 타입입니다(예: 퐁은 PongState).
// 메서드 문법(read(room): …)으로 적으면 S가 서로 다른 항목들을 한 Record에 담을 수 있습니다.
interface GameStateRule<S> {
  // 방 응답에서 이 게임의 상태를 꺼냅니다. 방장이 시작을 누르기 전(대기실)에는 null 또는 undefined입니다.
  read(room: Partial<Room>): S | null | undefined
  // 외부 JSON이 이 게임의 상태 형식에 맞는지 확인합니다. playerIds는 방 참가자 ID 목록입니다.
  // forfeitPlayerId는 기권한 참가자입니다. 기권으로 끝난 판은 정상 종료 조건(점수·승리한 줄 등)을 갖추지 않으므로
  // 각 게임 검사가 이 값을 보고 기권 결과의 형식을 따로 확인합니다. 기권이 없으면 null입니다.
  isState(value: unknown, playerIds: Set<string>, forfeitPlayerId: string | null): value is S
  // 규칙에 따라 정상 종료됐거나 기권으로 끝난 판인지 확인합니다. 퇴장·만료로 닫힌 방은 따로 판단합니다.
  isFinished(state: S): boolean
}

// 항목마다 S를 그 게임의 상태 타입으로 추론하게 돕는 함수입니다. 값은 바꾸지 않고 그대로 돌려줍니다.
// 덕분에 isFinished 안에서 state.finished처럼 그 게임의 필드를 타입 검사와 함께 쓸 수 있습니다.
const rule = <S>(definition: GameStateRule<S>): GameStateRule<unknown> => definition

// Record<GameType, …>이므로 새 게임의 항목이 빠지면 빌드 오류가 납니다.
export const gameStates: Record<GameType, GameStateRule<unknown>> = {
  othello: rule({
    read: room => room.othello,
    isState: (value, _playerIds, forfeitPlayerId) =>
      isOthelloState(value, forfeitPlayerId !== null),
    isFinished: state => state.status === 'finished',
  }),
  'whack-a-mole': rule({
    read: room => room.mole,
    isState: isMoleState,
    isFinished: state => state.finished,
  }),
  'timing-bell': rule({
    read: room => room.bell,
    isState: isBellState,
    isFinished: state => state.finished,
  }),
  pong: rule({
    read: room => room.pong,
    isState: isPongState,
    isFinished: state => state.finished,
  }),
  'card-match': rule({
    read: room => room.memory,
    isState: isMemoryState,
    isFinished: state => state.finished,
  }),
  omok: rule({
    read: room => room.omok,
    isState: (value, _playerIds, forfeitPlayerId) => isOmokState(value, forfeitPlayerId !== null),
    isFinished: state => state.status === 'finished',
  }),
  snake: rule({
    read: room => room.snake,
    isState: isSnakeState,
    isFinished: state => state.finished,
  }),
  'connect-four': rule({
    read: room => room.connectFour,
    isState: (value, _playerIds, forfeitPlayerId) =>
      isConnectFourState(value, forfeitPlayerId !== null),
    isFinished: state => state.status === 'finished',
  }),
  'jump-up': rule({
    read: room => room.jumpUp,
    isState: isJumpUpState,
    isFinished: state => state.finished,
  }),
  'stack-tower': rule({
    read: room => room.stackTower,
    isState: isStackTowerState,
    isFinished: state => state.finished,
  }),
}
