// 진행 중에는 입력 여부만 공개하고, 시간과 오차는 서버가 판을 끝낸 뒤 전달합니다.
export interface BellResult {
  playerId: string
  rang: boolean
  elapsedMillis: number | null
  errorMillis: number | null
}

// 안내·카운트다운·일시정지와 최종 승패를 표시하는 서버 상태입니다.
export interface BellState {
  targetSeconds: number
  startsAt: string | null
  endsAt: string | null
  pausedAt: string | null
  finished: boolean
  winnerPlayerId: string | null
  results: BellResult[]
}
