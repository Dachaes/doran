import type { ReactNode } from 'react'
import { OthelloGame } from '../../othello/OthelloGame'
import { MoleGame } from '../../mole/MoleGame'
import { BellGame } from '../../bell/BellGame'
import { PongGame } from '../../pong/PongGame'
import { MemoryGame } from '../../memory/MemoryGame'
import { OmokGame } from '../../omok/OmokGame'
import { SnakeGame } from '../../snake/SnakeGame'
import { ConnectFourGame } from '../../connect-four/ConnectFourGame'
import { JumpTowerGame } from '../../jump-tower/JumpTowerGame'
import { CakeStackGame } from '../../cake-stack/CakeStackGame'
import { RematchPanel } from '../rematch/RematchPanel'
import { ForfeitButton } from '../forfeit/ForfeitButton'
import type { GameType } from '../types'
import type { GameContext } from './types'

type ScreenProps = GameContext & { finishedActions: ReactNode; forfeitAction: ReactNode }

// 게임 종류마다 방 응답의 상태 필드를 꺼내 해당 게임 화면에 넘깁니다.
// 상태가 아직 없으면(친구를 기다리는 중) 아무것도 그리지 않습니다.
// Record<GameType, …>이므로 새 게임의 화면이 빠지면 빌드 오류가 납니다.
const screens: Record<GameType, (props: ScreenProps) => ReactNode> = {
  othello: props => props.room.othello && <OthelloGame {...props} game={props.room.othello} />,
  'whack-a-mole': props => props.room.mole && <MoleGame {...props} game={props.room.mole} />,
  'timing-bell': props => props.room.bell && <BellGame {...props} game={props.room.bell} />,
  pong: props => props.room.pong && <PongGame {...props} game={props.room.pong} />,
  'card-match': props => props.room.memory && <MemoryGame {...props} game={props.room.memory} />,
  omok: props => props.room.omok && <OmokGame {...props} game={props.room.omok} />,
  snake: props => props.room.snake && <SnakeGame {...props} game={props.room.snake} />,
  'connect-four': props =>
    props.room.connectFour && <ConnectFourGame {...props} game={props.room.connectFour} />,
  'jump-tower': props =>
    props.room.jumpTower && <JumpTowerGame {...props} game={props.room.jumpTower} />,
  'cake-stack': props =>
    props.room.cakeStack && <CakeStackGame {...props} game={props.room.cakeStack} />,
}

// 공통 방 문맥과 해당 게임의 상태를 연결하는 유일한 화면 분기입니다.
// key를 판 번호로 지정한 부모가 재대결 시 입력 잠금·효과 등 로컬 상태를 초기화합니다.
export function RoomGame(props: GameContext) {
  const { room, session, connected, leaving, onLeave } = props
  const gameProps = {
    ...props,
    finishedActions: (
      <RematchPanel
        room={room}
        session={session}
        connected={connected}
        closed={room.status === 'closed'}
        leaving={leaving}
        onLobby={onLeave}
      />
    ),
    // 기권 요청과 확인창은 모든 게임이 같으므로 여기서 만들어 넘깁니다.
    forfeitAction: (
      <ForfeitButton room={room} session={session} connected={connected} leaving={leaving} />
    ),
  }

  return screens[room.gameType](gameProps)
}
