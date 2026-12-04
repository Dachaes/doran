import type { FruitId, MemoryCard, MemoryState } from './types.ts'

// 서버 MemoryMatch와 같은 규칙 값입니다(PAIR_COUNT, CARD_COUNT). 서버 값을 바꾸면 여기도 함께 바꿔야 상태 검증을 통과합니다.
export const PAIR_COUNT = 8
export const CARD_COUNT = PAIR_COUNT * 2

export const fruits: Record<FruitId, { emoji: string; name: string }> = {
  apple: { emoji: '🍎', name: '사과' },
  lemon: { emoji: '🍋', name: '레몬' },
  grape: { emoji: '🍇', name: '포도' },
  strawberry: { emoji: '🍓', name: '딸기' },
  watermelon: { emoji: '🍉', name: '수박' },
  cherry: { emoji: '🍒', name: '체리' },
  peach: { emoji: '🍑', name: '복숭아' },
  pineapple: { emoji: '🍍', name: '파인애플' },
}

export const cardLabel = (card: MemoryCard, revealedByName?: string) => {
  const face = card.fruitId === null ? '뒷면' : fruits[card.fruitId].name
  const match = card.matched ? ', 짝 찾음' : ''
  const owner = revealedByName ? `, ${revealedByName}님이 뒤집음` : ''
  return `${card.index + 1}번 카드, ${face}${match}${owner}`
}

// 선택 가능 여부는 표시용입니다. 같은 조건을 서버가 다시 검증합니다.
export const canSelectCard = (
  game: MemoryState,
  card: MemoryCard,
  playerId: string,
  enabled: boolean,
) =>
  enabled &&
  !game.finished &&
  !game.resolving &&
  game.currentPlayerId === playerId &&
  !card.matched &&
  card.fruitId === null

// forfeitPlayerId가 있으면 기권으로 끝난 판입니다. 남은 짝이 있어도 끝나며 점수와 관계없이 상대가 이깁니다.
export function isMemoryState(
  value: unknown,
  playerIds: Set<string>,
  forfeitPlayerId: string | null = null,
): value is MemoryState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as MemoryState
  if (
    !Array.isArray(game.cards) ||
    game.cards.length !== CARD_COUNT ||
    !game.cards.every(
      (card, index) =>
        card &&
        card.index === index &&
        typeof card.matched === 'boolean' &&
        (card.fruitId === null ||
          (typeof card.fruitId === 'string' && Object.hasOwn(fruits, card.fruitId))) &&
        (card.fruitId === null
          ? card.revealedByPlayerId === null
          : typeof card.revealedByPlayerId === 'string' &&
            playerIds.has(card.revealedByPlayerId)) &&
        (!card.matched || card.fruitId !== null),
    ) ||
    !Array.isArray(game.scores) ||
    game.scores.length !== 2 ||
    new Set(game.scores.map(score => score?.playerId)).size !== 2 ||
    !game.scores.every(
      score =>
        score &&
        playerIds.has(score.playerId) &&
        Number.isInteger(score.score) &&
        score.score >= 0 &&
        score.score <= PAIR_COUNT,
    ) ||
    !playerIds.has(game.startingPlayerId) ||
    // 진행 중이면 차례인 참가자가 있어야 하고, 끝난 판은 차례가 없습니다.
    (game.finished === true
      ? game.currentPlayerId !== null
      : typeof game.currentPlayerId !== 'string' || !playerIds.has(game.currentPlayerId)) ||
    !Number.isInteger(game.remainingPairs) ||
    game.remainingPairs < 0 ||
    game.remainingPairs > PAIR_COUNT ||
    typeof game.resolving !== 'boolean' ||
    typeof game.finished !== 'boolean'
  ) {
    return false
  }

  const matched = game.cards.filter(card => card.matched)
  const revealed = game.cards.filter(card => !card.matched && card.fruitId !== null)
  // 한 번에 공개되는 두 장은 같은 차례에서 선택되며, 찾은 짝도 같은 사람이 소유합니다.
  if (
    revealed.some(card => card.revealedByPlayerId !== game.currentPlayerId) ||
    game.scores.some(
      score =>
        matched.filter(card => card.revealedByPlayerId === score.playerId).length !==
        score.score * 2,
    ) ||
    game.cards.some(
      card =>
        card.matched &&
        game.cards
          .filter(other => other.matched && other.fruitId === card.fruitId)
          .some(other => other.revealedByPlayerId !== card.revealedByPlayerId),
    )
  ) {
    return false
  }
  const scoreTotal = game.scores.reduce((total, score) => total + score.score, 0)
  // 완료된 짝·점수·남은 짝 수가 일치해야 잘못된 상태를 복구 캐시에 저장하지 않습니다.
  if (
    matched.length !== scoreTotal * 2 ||
    game.remainingPairs !== 8 - scoreTotal ||
    (forfeitPlayerId === null
      ? game.finished !== (game.remainingPairs === 0)
      : !game.finished || game.resolving || revealed.length > 0) ||
    (game.resolving
      ? revealed.length !== 2 || revealed[0].fruitId === revealed[1].fruitId
      : revealed.length > 1) ||
    Object.keys(fruits).some(id => {
      const count = matched.filter(card => card.fruitId === id).length
      return count !== 0 && count !== 2
    })
  ) {
    return false
  }
  if (forfeitPlayerId !== null) {
    return playerIds.has(game.winnerPlayerId!) && game.winnerPlayerId !== forfeitPlayerId
  }
  const [one, two] = game.scores
  const winner =
    game.finished && one.score !== two.score
      ? one.score > two.score
        ? one.playerId
        : two.playerId
      : null
  return game.winnerPlayerId === winner
}
