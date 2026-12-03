// 서버(backend jumptower/JumpTowerState)가 보내는 점프 타워 상태의 모양입니다.
// 모든 길이는 서버의 논리 좌표이며 플레이어 너비가 1입니다. y는 위로 갈수록 커집니다.
// 화면은 이 값을 확대·축소해 그리기만 하고 물리 계산이나 승패 판정을 다시 하지 않습니다.

export type JumpDirection = 'LEFT' | 'RIGHT'
// next: 다음 발판 안착, same: 같은 발판에 다시 착지, spike: 가시에 닿음, fall: 화면 아래로 추락
export type JumpOutcome = 'next' | 'same' | 'spike' | 'fall'
export type JumpEndReason = 'spike' | 'fall' | 'forfeit'
export type SpikeSide = 'LEFT' | 'RIGHT'

// 화면이 서버 좌표를 그리는 데 필요한 고정 크기입니다. 서버 JumpTowerPhysics 상수와 같은 값입니다.
export interface JumpTowerWorld {
  // 벽 사이 가로 길이와 한 화면에 보이는 세로 길이입니다.
  width: number
  viewHeight: number
  // 지금 서 있는 발판 윗면에서 화면 아래쪽 끝까지의 거리입니다. 이보다 아래로 떨어지면 추락입니다.
  cameraBelow: number
  playerWidth: number
  playerHeight: number
  platformThickness: number
  spikeHeight: number
  // 이보다 오래 눌러도 힘이 더 커지지 않습니다(최대 차지 시간).
  maxChargeMillis: number
}

// 캐릭터 발밑 가운데 위치입니다.
export interface JumpTowerPoint {
  x: number
  y: number
}

// 발판 윗면의 왼쪽 끝(left), 높이(top), 너비입니다. level은 몇 번째로 만든 발판인지(시작 발판 0)입니다.
// 가시는 spikeSide 쪽 끝에서 spikeWidth만큼 덮습니다. 가시가 없으면 spikeSide=null, spikeWidth=0입니다.
export interface JumpTowerPlatform {
  level: number
  left: number
  top: number
  width: number
  spikeSide: SpikeSide | null
  spikeWidth: number
}

// 1P·2P 각각의 안착 성공 횟수입니다.
export interface JumpTowerClimber {
  playerId: string
  landings: number
}

// 마지막 점프 한 번의 결과와 궤적입니다. 화면은 frames를 frameMillis 간격으로 이어 그려 재생합니다.
export interface JumpTowerJump {
  // 이번 판에서 몇 번째 점프인지입니다. 숫자가 바뀌면 새 점프로 보고 재생합니다.
  number: number
  playerId: string
  direction: JumpDirection
  // 서버가 0~최대 차지 시간으로 보정한 누른 시간과 그에 따른 힘(0~1)입니다.
  chargeMillis: number
  power: number
  outcome: JumpOutcome
  // 출발점부터의 궤적입니다. i번째 점은 i × frameMillis 시각, 마지막 점은 durationMillis 시각의 위치입니다.
  frames: JumpTowerPoint[]
  frameMillis: number
  durationMillis: number
  // 다음 발판에 안착한 뒤 카메라가 올라가고 새 발판이 나타나는 시간입니다. 그 밖에는 0입니다.
  settleMillis: number
  // 점프를 시작할 때의 두 발판입니다. 안착 뒤 발판이 바뀌어도 이 값으로 점프 장면을 재생합니다.
  platforms: JumpTowerPlatform[]
  // 이 점프로 가시 단계가 시작됐는지, 새 발판이 좁아졌는지입니다. 짧은 안내 문구에 씁니다.
  spikesBegan: boolean
  narrowed: boolean
}

// 서버가 판정한 점프 타워 한 판의 상태입니다.
export interface JumpTowerState {
  world: JumpTowerWorld
  player: JumpTowerPoint
  // 항상 [지금 서 있는 발판, 올라가야 할 다음 발판] 두 개입니다.
  platforms: JumpTowerPlatform[]
  // 높이 단계(두 사람의 안착 성공 횟수 합)입니다. 0에서 시작합니다.
  height: number
  // [1P, 2P] 순서입니다. 1P가 먼저 뜁니다.
  climbers: JumpTowerClimber[]
  // 지금 뛸 차례인 참가자입니다. 끝난 판은 null입니다.
  currentPlayerId: string | null
  jumpCount: number
  // 첫 점프 전에는 null입니다.
  lastJump: JumpTowerJump | null
  // 가시 단계(높이 단계 2 이상)인지입니다.
  spikesActive: boolean
  finished: boolean
  // 끝난 판의 승자와 이유입니다. 진행 중에는 null입니다.
  winnerPlayerId: string | null
  endReason: JumpEndReason | null
}
