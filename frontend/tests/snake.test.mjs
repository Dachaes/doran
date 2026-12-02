import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  countdownSeconds,
  directionFromKey,
  isSnakeState,
  snakeResult,
  snakeView,
  swipeDirection,
} from '../src/features/snake/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { shouldSaveSnapshot, snapshotRecord } from '../src/features/room/model/roomCache.ts'
import { gameInfo, gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

const ids = new Set(['host', 'guest'])
const game = {
  width: 20,
  height: 20,
  tickMillis: 150,
  snakes: [
    {
      playerId: 'host',
      body: [
        { x: 4, y: 5 },
        { x: 3, y: 5 },
        { x: 2, y: 5 },
      ],
      direction: 'RIGHT',
      alive: true,
      score: 0,
    },
    {
      playerId: 'guest',
      body: [
        { x: 15, y: 14 },
        { x: 16, y: 14 },
        { x: 17, y: 14 },
      ],
      direction: 'LEFT',
      alive: true,
      score: 2,
    },
  ],
  foods: [
    { x: 8, y: 3 },
    { x: 11, y: 16 },
  ],
  countdownRemainingMillis: 3000,
  paused: false,
  finished: false,
  winnerPlayerId: null,
  draw: false,
}
const room = {
  code: 'ABCDEF',
  gameType: 'snake',
  status: 'playing',
  revision: 4,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  snake: game,
  players: [...ids].map((playerId, index) => ({
    playerId,
    nickname: playerId,
    color: index ? 'white' : 'black',
  })),
  presence: [...ids].map(playerId => ({ playerId, connected: true, reconnectDeadline: null })),
  expiresAt: '2026-12-02T06:00:00Z',
  serverTime: '2026-12-02T00:00:00Z',
  closeReason: null,
}
// 한 뱀의 일부 필드만 바꾼 상태를 만듭니다.
const withSnake = (index, changes, rest = {}) => ({
  ...game,
  ...rest,
  snakes: game.snakes.map((snake, i) => (i === index ? { ...snake, ...changes } : snake)),
})
const guestWon = withSnake(0, { alive: false }, { finished: true, winnerPlayerId: 'guest' })
const draw = {
  ...game,
  finished: true,
  draw: true,
  snakes: game.snakes.map(snake => ({ ...snake, alive: false })),
}

test('snake state guard accepts server shapes and consistent results only', () => {
  assert.equal(isSnakeState(game, ids), true)
  assert.equal(isSnakeState(guestWon, ids), true)
  assert.equal(isSnakeState(draw, ids), true)
  for (const invalid of [
    null,
    {},
    { ...game, width: 0 },
    { ...game, height: 20.5 },
    { ...game, tickMillis: Infinity },
    { ...game, countdownRemainingMillis: -1 },
    { ...game, paused: null },
    { ...game, foods: [{ x: 20, y: 0 }] },
    { ...game, foods: [{ x: 1.5, y: 0 }] },
    { ...game, snakes: [game.snakes[0]] },
    { ...game, snakes: [game.snakes[0], game.snakes[0]] },
    withSnake(0, { playerId: 'outsider' }),
    withSnake(0, { body: [] }),
    withSnake(0, { body: [{ x: -1, y: 0 }] }),
    withSnake(0, { direction: 'NORTH' }),
    withSnake(0, { score: -1 }),
    // 진행 중에는 승자·무승부·쓰러진 뱀이 있을 수 없습니다.
    { ...game, winnerPlayerId: 'host' },
    { ...game, draw: true },
    withSnake(1, { alive: false }),
    // 결과와 생존 여부가 맞지 않는 종료 상태입니다.
    { ...guestWon, winnerPlayerId: 'host' },
    { ...guestWon, draw: true },
    { ...draw, winnerPlayerId: 'host' },
    { ...draw, snakes: game.snakes },
  ]) {
    assert.equal(isSnakeState(invalid, ids), false, JSON.stringify(invalid)?.slice(0, 80))
  }
})

test('each player finds their own snake and the board is shown in the same orientation', () => {
  const host = snakeView(game, 'host')
  const guest = snakeView(game, 'guest')
  assert.equal(host.me.playerId, 'host')
  assert.equal(host.opponent.playerId, 'guest')
  assert.equal(guest.me, host.opponent)
  assert.deepEqual(guest.me.body[0], { x: 15, y: 14 })
})

test('arrow keys, WASD and their Korean keyboard positions map to directions', () => {
  for (const [key, direction] of [
    ['ArrowUp', 'UP'],
    ['ArrowDown', 'DOWN'],
    ['ArrowLeft', 'LEFT'],
    ['ArrowRight', 'RIGHT'],
    ['w', 'UP'],
    ['W', 'UP'],
    ['a', 'LEFT'],
    ['s', 'DOWN'],
    ['d', 'RIGHT'],
    ['ㅈ', 'UP'],
    ['ㅁ', 'LEFT'],
    ['ㄴ', 'DOWN'],
    ['ㅇ', 'RIGHT'],
  ]) {
    assert.equal(directionFromKey(key), direction, key)
  }
  for (const key of ['Enter', ' ', 'q', 'toString', 'constructor', '']) {
    assert.equal(directionFromKey(key), null, key)
  }
})

test('swipes follow the dominant axis and ignore short or invalid movements', () => {
  assert.equal(swipeDirection(40, 5), 'RIGHT')
  assert.equal(swipeDirection(-40, 10), 'LEFT')
  assert.equal(swipeDirection(3, 30), 'DOWN')
  assert.equal(swipeDirection(-20, -30), 'UP')
  // 같은 거리면 가로를 우선합니다.
  assert.equal(swipeDirection(30, 30), 'RIGHT')
  assert.equal(swipeDirection(10, 10), null)
  assert.equal(swipeDirection(NaN, 50), null)
  assert.equal(swipeDirection(30, 0, 40), null)
})

test('countdown rounds up and results distinguish win, loss and draw', () => {
  assert.equal(countdownSeconds(game), 3)
  assert.equal(countdownSeconds({ ...game, countdownRemainingMillis: 2001 }), 3)
  assert.equal(countdownSeconds({ ...game, countdownRemainingMillis: 2000 }), 2)
  assert.equal(countdownSeconds({ ...game, countdownRemainingMillis: 0 }), 0)
  assert.equal(snakeResult(game, 'host', '지훈'), null)
  assert.equal(snakeResult(guestWon, 'guest', '민서'), '내가 이겼어요!')
  assert.equal(snakeResult(guestWon, 'host', '지훈'), '지훈님이 이겼어요!')
  // 무승부는 먹이를 더 먹은 쪽이 있어도 무승부입니다.
  assert.equal(snakeResult(draw, 'host', '지훈'), '동시에 부딪혀 무승부예요!')
})

test('socket and recovery snapshots accept the snake lifecycle', () => {
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(
    decodeRoomMessage(JSON.stringify({ type: 'room', room })).room.snake.snakes[1].score,
    2,
  )
  const waiting = {
    ...room,
    status: 'waiting',
    snake: null,
    players: room.players.slice(0, 1),
    presence: room.presence.slice(0, 1),
  }
  assert.equal(isRoomSnapshot(waiting), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'waiting' }), false)
  assert.equal(isRoomSnapshot({ ...room, snake: null }), false)
  // 방 상태와 판의 종료 여부가 맞아야 합니다. 퇴장으로 닫힌 방은 판 도중이어도 됩니다.
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished', snake: guestWon }), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'closed', closeReason: 'left' }), true)
  // 다른 게임의 상태가 있어도 뱀 방은 snake 필드만 봅니다.
  assert.equal(isRoomSnapshot({ ...room, snake: undefined, pong: game }), false)
})

test('snake recovery snapshots skip move-only frames but save results at once', () => {
  const saved = snapshotRecord(room, 1000)
  const moved = { ...room, revision: 5, snake: withSnake(0, { body: game.snakes[0].body }) }
  assert.equal(shouldSaveSnapshot(moved, 1500, saved), false)
  assert.equal(shouldSaveSnapshot(moved, 2000, saved), true)
  const ate = { ...room, revision: 5, snake: withSnake(0, { score: 1 }) }
  assert.equal(shouldSaveSnapshot(ate, 1100, saved), true)
  assert.equal(
    shouldSaveSnapshot({ ...room, status: 'finished', snake: guestWon }, 1100, saved),
    true,
  )
  assert.equal(shouldSaveSnapshot({ ...room, snake: { ...game, paused: true } }, 1100, saved), true)
})

test('snake is appended after omok in the catalog with its own route and texts', () => {
  const catalogIds = games.map(game => game.id)
  assert.equal(catalogIds.indexOf('snake'), catalogIds.indexOf('omok') + 1)
  assert.equal(games.find(game => game.id === 'snake').path, '/games/snake')
  assert.equal(isGameType('snake'), true)
  assert.equal(gameName('snake'), '뱀 게임')
  assert.equal(gameInfo.snake.stones, false)
  assert.equal(roomPath('snake', room.code), '/games/snake/room/ABCDEF')
})
