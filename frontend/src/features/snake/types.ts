// 서버 Direction 이름과 같습니다. x는 오른쪽, y는 아래쪽으로 커지는 화면 좌표 기준입니다.
export type SnakeDirection = 'UP' | 'DOWN' | 'LEFT' | 'RIGHT'

// 격자 칸 좌표입니다. (0, 0)이 왼쪽 위입니다.
export interface SnakePoint {
  x: number
  y: number
}

// body[0]이 머리, 마지막 칸이 꼬리입니다. score는 먹은 먹이 수입니다.
export interface SnakePlayer {
  playerId: string
  body: SnakePoint[]
  direction: SnakeDirection
  alive: boolean
  score: number
}

// 서버가 계산한 뱀 한 판의 상태입니다. 화면은 이 값을 그대로 그리며 이동·충돌을 예측하지 않습니다.
export interface SnakeState {
  width: number
  height: number
  // 한 칸 전진하는 간격(밀리초)입니다.
  tickMillis: number
  snakes: SnakePlayer[]
  foods: SnakePoint[]
  countdownRemainingMillis: number
  paused: boolean
  finished: boolean
  winnerPlayerId: string | null
  // 두 뱀이 같은 틱에 쓰러져 승자 없이 끝났는지입니다.
  draw: boolean
}
