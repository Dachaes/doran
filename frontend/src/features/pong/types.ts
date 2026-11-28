export interface PongPaddle {
  playerId: string
  x: number
  y: number
  score: number
}

// 모든 좌표는 서버 경기장 단위입니다. 브라우저 크기는 표시와 입력 좌표 변환에만 사용합니다.
export interface PongState {
  width: number
  height: number
  paddleWidth: number
  paddleHeight: number
  ballRadius: number
  winningScore: number
  paddles: PongPaddle[]
  ball: { x: number; y: number }
  speed: number
  servingPlayerId: string
  serveRemainingMillis: number
  paused: boolean
  finished: boolean
  winnerPlayerId: string | null
}
