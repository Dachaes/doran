import type { ReactNode } from 'react'
import type { Room, RoomSession } from '../types'
import type { RoomClientMessage } from '../realtime/protocol'

// 방 화면이 모든 게임에 전달하는 공통 연결·참가·퇴장 정보입니다.
export interface GameContext {
  room: Room
  session: RoomSession
  connected: boolean
  bothConnected: boolean
  serverOffset: number
  // 실시간 연결로 게임 입력을 보냅니다. 연결이 준비되지 않았으면 false입니다.
  send: (message: RoomClientMessage) => boolean
  leaving: boolean
  onLeave: () => void
}

// 종류를 확인한 게임 상태와 재대결 UI를 받아 각 게임이 공통 방 기능을 직접 구성하지 않게 합니다.
export interface GameProps<State> extends GameContext {
  game: State
  finishedActions: ReactNode
  // 진행 중인 판에서 보여 줄 기권 버튼입니다. 판이 끝나거나 방이 닫히면 스스로 사라집니다.
  // 각 게임은 방 나가기 버튼 바로 앞에 놓습니다.
  forfeitAction: ReactNode
}
