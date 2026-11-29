import assert from 'node:assert/strict'
import { test } from 'node:test'
import { isPongState, pointerTarget, pongView } from '../src/features/pong/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { keepNewestRoom } from '../src/features/room/model/roomCache.ts'
import { gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

const ids = new Set(['host', 'guest'])
const game = {
  width: 800,
  height: 1000,
  paddleWidth: 160,
  paddleHeight: 16,
  ballRadius: 12,
  winningScore: 7,
  speed: 420,
  servingPlayerId: 'host',
  serveRemainingMillis: 1200,
  paused: false,
  finished: false,
  winnerPlayerId: null,
  paddles: [
    { playerId: 'host', x: 300, y: 944, score: 2 },
    { playerId: 'guest', x: 600, y: 56, score: 1 },
  ],
  ball: { x: 400, y: 700 },
}
const room = {
  code: 'ABCDEF',
  gameType: 'pong',
  status: 'playing',
  revision: 12,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  game: null,
  pong: game,
  players: [...ids].map((playerId, index) => ({
    playerId,
    nickname: playerId,
    color: index ? 'white' : 'black',
  })),
  presence: [...ids].map(playerId => ({ playerId, connected: true, reconnectDeadline: null })),
  expiresAt: '2026-11-28T06:00:00Z',
  serverTime: '2026-11-28T00:00:00Z',
  closeReason: null,
}

test('both players see their own paddle below and their score first without changing horizontal direction', () => {
  const host = pongView(game, 'host')
  const guest = pongView(game, 'guest')
  assert.equal(host.me.y, guest.me.y)
  assert.equal(host.opponent.y, guest.opponent.y)
  assert.equal(host.me.x, guest.opponent.x)
  assert.equal(host.me.score, 2)
  assert.equal(guest.me.score, 1)
  assert.equal(host.ball.y + guest.ball.y, game.height)
  assert.equal(host.ball.x, guest.ball.x)
  assert.equal(game.paddles[1].y, 56)
})

test('pointer coordinates scale to the actual court and clamp at the horizontal boundaries', () => {
  assert.equal(pointerTarget(150, 50, 400, 800), 200)
  assert.equal(pointerTarget(300, 50, 400, 800), 500)
  assert.equal(pointerTarget(-100, 50, 400, 800), 0)
  assert.equal(pointerTarget(2000, 50, 400, 800), 800)
})

test('pong protocol rejects nonfinite positions, invalid participants, dimensions and result shapes', () => {
  assert.equal(isPongState(game, ids), true)
  const finished = {
    ...game,
    finished: true,
    winnerPlayerId: 'host',
    paddles: [{ ...game.paddles[0], score: 7 }, game.paddles[1]],
  }
  assert.equal(isPongState(finished, ids), true)
  for (const invalid of [
    null,
    {},
    { ...game, width: 0 },
    { ...game, height: Infinity },
    { ...game, ball: { x: NaN, y: 200 } },
    { ...game, ball: { x: -12, y: 200 } },
    { ...game, paddles: [game.paddles[0], game.paddles[0]] },
    { ...game, paddles: [{ ...game.paddles[0], x: 0 }, game.paddles[1]] },
    { ...game, paddles: [{ ...game.paddles[0], score: -1 }, game.paddles[1]] },
    { ...game, servingPlayerId: 'outsider' },
    { ...game, speed: Infinity },
    { ...game, paused: null },
    { ...game, serveRemainingMillis: -1 },
    { ...game, winnerPlayerId: 'guest' },
    { ...finished, winnerPlayerId: 'guest' },
  ]) {
    assert.equal(isPongState(invalid, ids), false)
  }
})

test('socket and recovery snapshots accept the lifecycle and older HTTP input responses cannot overwrite it', () => {
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(decodeRoomMessage(JSON.stringify({ type: 'room', room })).room.pong.ball.x, 400)
  const waiting = {
    ...room,
    status: 'waiting',
    pong: null,
    players: room.players.slice(0, 1),
    presence: room.presence.slice(0, 1),
  }
  assert.equal(isRoomSnapshot(waiting), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'waiting' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, pong: null }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'closed', closeReason: 'left' }), true)
  const paused = { ...room, revision: 13, pong: { ...game, paused: true } }
  assert.equal(isRoomSnapshot(paused), true)
  assert.equal(keepNewestRoom(paused, room), paused)
})

test('pong is appended after existing games and has its own route and session type', () => {
  assert.deepEqual(
    games.map(game => game.id),
    ['othello', 'whack-a-mole', 'timing-bell', 'pong', 'card-match'],
  )
  assert.equal(isGameType('pong'), true)
  assert.equal(gameName('pong'), '퐁')
  assert.equal(roomPath('pong', room.code), '/games/pong/room/ABCDEF')
})
