import type { ComponentType } from 'react'
import { BellIcon } from '../../bell/components/BellIcon'
import { CakeStackIcon } from '../../cake-stack/components/CakeStackIcon'
import { ConnectFourIcon } from '../../connect-four/components/ConnectFourIcon'
import { JumpTowerIcon } from '../../jump-tower/components/JumpTowerIcon'
import { MemoryIcon } from '../../memory/components/MemoryIcon'
import { MoleIcon } from '../../mole/components/MoleIcon'
import { OmokIcon } from '../../omok/components/OmokIcon'
import { OthelloIcon } from '../../othello/components/OthelloIcon'
import { PongIcon } from '../../pong/components/PongIcon'
import { SnakeIcon } from '../../snake/components/SnakeIcon'
import type { GameType } from '../types'

// 게임마다 대표 아이콘 컴포넌트를 한곳에 모읍니다. 홈 화면 게임 카드와 방 입장 화면이 함께 씁니다.
// 크기·테두리 같은 모양은 쓰는 화면이 className으로 정합니다.
// Record<GameType, …>이므로 새 게임의 아이콘이 빠지면 빌드 오류가 납니다.
export const gameIcons: Record<GameType, ComponentType<{ className?: string }>> = {
  othello: OthelloIcon,
  'whack-a-mole': MoleIcon,
  'timing-bell': BellIcon,
  pong: PongIcon,
  'card-match': MemoryIcon,
  omok: OmokIcon,
  snake: SnakeIcon,
  'connect-four': ConnectFourIcon,
  'jump-tower': JumpTowerIcon,
  'cake-stack': CakeStackIcon,
}
