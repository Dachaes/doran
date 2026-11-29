export type FruitId =
  | 'apple'
  | 'lemon'
  | 'grape'
  | 'strawberry'
  | 'watermelon'
  | 'cherry'
  | 'peach'
  | 'pineapple'

export interface MemoryCard {
  index: number
  // 서버가 공개한 카드만 과일 ID를 갖습니다. 뒷면은 null이며 별도 덱을 받지 않습니다.
  fruitId: FruitId | null
  matched: boolean
  // 카드가 다시 뒷면이 되면 null, 짝을 찾은 카드는 뒤집은 참여자 ID를 유지합니다.
  revealedByPlayerId: string | null
}

export interface MemoryState {
  cards: MemoryCard[]
  scores: { playerId: string; score: number }[]
  startingPlayerId: string
  currentPlayerId: string
  remainingPairs: number
  resolving: boolean
  finished: boolean
  winnerPlayerId: string | null
}
