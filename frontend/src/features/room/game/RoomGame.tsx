import { OthelloGame } from '../../othello/OthelloGame'
import { MoleGame } from '../../mole/MoleGame'
import { BellGame } from '../../bell/BellGame'
import { PongGame } from '../../pong/PongGame'
import { MemoryGame } from '../../memory/MemoryGame'
import { OmokGame } from '../../omok/OmokGame'
import { RematchPanel } from '../rematch/RematchPanel'
import type { GameContext } from './types'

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
  }

  switch (room.gameType) {
    case 'othello':
      return room.game && <OthelloGame {...gameProps} game={room.game} />
    case 'whack-a-mole':
      return room.mole && <MoleGame {...gameProps} game={room.mole} />
    case 'timing-bell':
      return room.bell && <BellGame {...gameProps} game={room.bell} />
    case 'pong':
      return room.pong && <PongGame {...gameProps} game={room.pong} />
    case 'card-match':
      return room.memory && <MemoryGame {...gameProps} game={room.memory} />
    case 'omok':
      return room.omok && <OmokGame {...gameProps} game={room.omok} />
  }
}
