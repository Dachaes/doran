export interface BellResult {
  playerId: string
  rang: boolean
  elapsedMillis: number | null
  errorMillis: number | null
}

export interface BellState {
  targetSeconds: number
  startsAt: string | null
  endsAt: string | null
  pausedAt: string | null
  finished: boolean
  winnerPlayerId: string | null
  results: BellResult[]
}
