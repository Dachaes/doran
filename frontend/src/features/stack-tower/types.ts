// 서버(backend stacktower/StackTowerState)가 보내는 스택 타워 상태의 모양입니다.
// 모든 가로 길이는 서버의 논리 좌표(무대 너비 = world.width)입니다. 화면은 이 값을 확대·축소해 그리기만 하고
// 잘림·완벽·승패를 다시 계산하지 않습니다. 움직이는 층의 위치만 서버와 같은 식(model.ts의 movingLeft)으로 그립니다.

export type StackTowerEndReason = 'miss' | 'forfeit'
// perfect: 완벽, cut: 일부 잘림, miss: 하나도 못 걸침
export type StackTowerOutcome = 'perfect' | 'cut' | 'miss'

export interface StackTowerWorld {
  width: number
  // 한 층의 높이입니다. 화면용 값이라 판정에는 쓰이지 않습니다.
  layerHeight: number
  startWidth: number
  // 아래 층과 이 거리 안으로 맞추면 완벽입니다.
  perfectTolerance: number
}

// level은 몇 번째 층인지입니다(받침 0). 받침은 쌓은 사람이 없어 playerId가 null입니다.
export interface StackTowerBlock {
  level: number
  left: number
  width: number
  playerId: string | null
}

export interface StackTowerBuilder {
  playerId: string
  placed: number
  perfects: number
}

// 왼쪽 끝 위치는 minLeft~maxLeft 사이를 sweepMillis에 한 번씩 오가는 삼각파입니다.
// startsAt이 null이면 판이 막 시작해 출발 시각이 아직 정해지지 않았습니다.
export interface StackTowerMoving {
  level: number
  width: number
  minLeft: number
  maxLeft: number
  sweepMillis: number
  startFromMax: boolean
  startsAt: string | null
}

// 마지막 떨어뜨리기 한 번의 결과입니다. 화면은 이 값으로 잘려 떨어지는 장면을 재생합니다.
export interface StackTowerDrop {
  number: number
  playerId: string
  outcome: StackTowerOutcome
  level: number
  droppedLeft: number
  droppedWidth: number
  placedLeft: number
  placedWidth: number
  cutLeft: number
  cutWidth: number
}

export interface StackTowerState {
  world: StackTowerWorld
  // 아래 → 위 순서의 위쪽 층입니다. 마지막이 지금 맨 위 층입니다.
  tower: StackTowerBlock[]
  // 받침을 뺀 쌓은 층 수입니다.
  height: number
  builders: StackTowerBuilder[]
  currentPlayerId: string | null
  moving: StackTowerMoving | null
  // 지금 이어진 완벽 연속 횟수입니다.
  combo: number
  dropCount: number
  lastDrop: StackTowerDrop | null
  finished: boolean
  winnerPlayerId: string | null
  endReason: StackTowerEndReason | null
}
