import assert from 'node:assert/strict'
import { test } from 'node:test'
import { canSelectCard, cardLabel, fruits, isMemoryState } from '../src/features/memory/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { gameName, isGameType } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

const ids = new Set(['one', 'two'])
const game = {
  cards: Array.from({ length: 16 }, (_, index) => ({
    index,
    fruitId: null,
    matched: false,
    revealedByPlayerId: null,
  })),
  scores: [...ids].map(playerId => ({ playerId, score: 0 })),
  startingPlayerId: 'one',
  currentPlayerId: 'one',
  remainingPairs: 8,
  resolving: false,
  finished: false,
  winnerPlayerId: null,
}
const revealed = {
  ...game,
  resolving: true,
  cards: game.cards.map((card, i) => ({
    ...card,
    fruitId: i === 0 ? 'apple' : i === 1 ? 'lemon' : null,
    revealedByPlayerId: i < 2 ? 'one' : null,
  })),
}
const matched = {
  ...game,
  remainingPairs: 7,
  scores: [{ playerId: 'one', score: 1 }, game.scores[1]],
  cards: game.cards.map((card, i) =>
    i < 2 ? { ...card, fruitId: 'apple', matched: true, revealedByPlayerId: 'one' } : card,
  ),
}
const room = {
  code: 'ABCDEF',
  gameType: 'card-match',
  status: 'playing',
  revision: 1,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  memory: game,
  players: [...ids].map((playerId, i) => ({
    playerId,
    nickname: playerId,
    color: i ? 'white' : 'black',
  })),
  presence: [...ids].map(playerId => ({ playerId, connected: true, reconnectDeadline: null })),
  expiresAt: '2026-11-29T06:00:00Z',
  serverTime: '2026-11-29T00:00:00Z',
  closeReason: null,
}

test('fruit IDs display the requested emoji and hidden cards have no fruit label', () => {
  assert.deepEqual(
    Object.values(fruits).map(fruit => fruit.emoji),
    ['🍎', '🍋', '🍇', '🍓', '🍉', '🍒', '🍑', '🍍'],
  )
  assert.equal(cardLabel(game.cards[0]), '1번 카드, 뒷면')
  assert.equal(cardLabel(revealed.cards[0]), '1번 카드, 사과')
  assert.equal(cardLabel(matched.cards[0]), '1번 카드, 사과, 짝 찾음')
  assert.equal(cardLabel(matched.cards[0], '민서'), '1번 카드, 사과, 짝 찾음, 민서님이 뒤집음')
})

test('only hidden cards in my active turn can be selected', () => {
  assert.equal(canSelectCard(game, game.cards[0], 'one', true), true)
  assert.equal(canSelectCard(game, game.cards[0], 'two', true), false)
  assert.equal(canSelectCard(game, game.cards[0], 'one', false), false)
  assert.equal(canSelectCard(game, revealed.cards[0], 'one', true), false)
  assert.equal(canSelectCard(matched, matched.cards[0], 'one', true), false)
  assert.equal(canSelectCard(matched, matched.cards[2], 'one', true), true)
  assert.equal(canSelectCard(revealed, revealed.cards[2], 'one', true), false)
  assert.equal(canSelectCard({ ...game, finished: true }, game.cards[0], 'one', true), false)
})

test('snapshots validate card indices, IDs, scores, turns and revealing phases', () => {
  for (const valid of [game, revealed, matched]) assert.equal(isMemoryState(valid, ids), true)
  for (const invalid of [
    null,
    {},
    { ...game, cards: [] },
    { ...game, cards: [null, ...game.cards.slice(1)] },
    { ...game, cards: [{ ...game.cards[0], fruitId: 'banana' }, ...game.cards.slice(1)] },
    { ...game, cards: [game.cards[1], ...game.cards.slice(1)] },
    { ...game, cards: [{ ...game.cards[0], matched: true }, ...game.cards.slice(1)] },
    { ...game, cards: [{ ...game.cards[0], revealedByPlayerId: 'one' }, ...game.cards.slice(1)] },
    {
      ...revealed,
      cards: [{ ...revealed.cards[0], revealedByPlayerId: 'outsider' }, ...revealed.cards.slice(1)],
    },
    {
      ...revealed,
      cards: [{ ...revealed.cards[0], revealedByPlayerId: 'two' }, ...revealed.cards.slice(1)],
    },
    {
      ...matched,
      cards: [{ ...matched.cards[0], revealedByPlayerId: 'two' }, ...matched.cards.slice(1)],
    },
    {
      ...matched,
      cards: matched.cards.map((card, i) =>
        i < 2 ? { ...card, revealedByPlayerId: 'two' } : card,
      ),
    },
    { ...game, currentPlayerId: 'outsider' },
    { ...game, startingPlayerId: 'outsider' },
    { ...game, scores: [game.scores[0], game.scores[0]] },
    { ...matched, remainingPairs: 8 },
    { ...matched, scores: game.scores },
    { ...revealed, resolving: false },
    { ...game, resolving: true },
    { ...game, finished: true },
    { ...game, winnerPlayerId: 'one' },
  ])
    assert.equal(isMemoryState(invalid, ids), false)
})

test('completed scores support winner and draw, recovery uses the same protocol', () => {
  const finished = {
    ...game,
    remainingPairs: 0,
    finished: true,
    // 끝난 판에는 차례가 없습니다.
    currentPlayerId: null,
    winnerPlayerId: 'two',
    scores: [
      { playerId: 'one', score: 3 },
      { playerId: 'two', score: 5 },
    ],
    cards: game.cards.map((card, i) => ({
      ...card,
      fruitId: Object.keys(fruits)[i % 8],
      matched: true,
      revealedByPlayerId: i % 8 < 3 ? 'one' : 'two',
    })),
  }
  assert.equal(isMemoryState(finished, ids), true)
  assert.equal(isMemoryState({ ...finished, winnerPlayerId: 'one' }, ids), false)
  // 끝난 판에 차례가 남아 있거나, 진행 중인 판에 차례가 없으면 잘못된 응답입니다.
  assert.equal(isMemoryState({ ...finished, currentPlayerId: 'one' }, ids), false)
  assert.equal(isMemoryState({ ...game, currentPlayerId: null }, ids), false)
  assert.equal(
    isMemoryState(
      {
        ...finished,
        scores: [...ids].map(playerId => ({ playerId, score: 4 })),
        cards: finished.cards.map(card => ({
          ...card,
          revealedByPlayerId: card.index % 8 < 4 ? 'one' : 'two',
        })),
        winnerPlayerId: null,
      },
      ids,
    ),
    true,
  )
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished', memory: finished }), true)
  assert.equal(
    isRoomSnapshot({ ...room, status: 'closed', closeReason: 'left', memory: revealed }),
    true,
  )
  assert.equal(
    isRoomSnapshot({
      ...room,
      status: 'waiting',
      memory: null,
      players: room.players.slice(0, 1),
      presence: room.presence.slice(0, 1),
    }),
    true,
  )
  assert.equal(isRoomSnapshot({ ...room, memory: null }), false)
  assert.deepEqual(
    decodeRoomMessage(JSON.stringify({ type: 'room', room: { ...room, memory: revealed } })).room
      .memory,
    revealed,
  )
})

test('card matching is appended after pong in the catalog and supports its own game type', () => {
  const ids = games.map(game => game.id)
  assert.equal(ids.indexOf('card-match'), ids.indexOf('pong') + 1)
  assert.equal(isGameType('card-match'), true)
  assert.equal(gameName('card-match'), '카드 짝 맞추기')
})
