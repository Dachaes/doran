import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  clampPaddle,
  isPongState,
  pointerTarget,
  pongStateAt,
  pongView,
  pushPongFrame,
} from '../src/features/pong/model.ts'
import { nextServerOffset } from '../src/features/room/model/serverClock.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import {
  keepNewestRoom,
  shouldSaveSnapshot,
  snapshotRecord,
} from '../src/features/room/model/roomCache.ts'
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
  readyPlayerIds: [],
  othello: null,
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

// 공과 두 패들 x만 바꾼 서버 상태를 만듭니다.
const at = (hostX, guestX, ball, scores = [2, 1]) => ({
  ...game,
  serveRemainingMillis: 0,
  paddles: [
    { ...game.paddles[0], x: hostX, score: scores[0] },
    { ...game.paddles[1], x: guestX, score: scores[1] },
  ],
  ball,
})

test('rendering interpolates ball and paddles between server frames without predicting past the last one', () => {
  const frames = [
    { serverTime: 1000, game: at(200, 600, { x: 400, y: 500 }) },
    { serverTime: 1020, game: at(300, 500, { x: 420, y: 480 }) },
  ]
  const middle = pongStateAt(frames, 1005)
  assert.equal(middle.paddles[0].x, 225)
  assert.equal(middle.paddles[1].x, 575)
  assert.deepEqual(middle.ball, { x: 405, y: 495 })
  assert.equal(middle.paddles[0].score, 2)
  assert.equal(pongStateAt(frames, 900), frames[0].game)
  assert.equal(pongStateAt(frames, 1020), frames[1].game)
  assert.equal(pongStateAt(frames, 5000), frames[1].game)
  // 득점 순간에는 공을 서브 위치로 잇지 않고 다음 상태 시각에 바로 바꿉니다.
  const scored = [frames[1], { serverTime: 1040, game: at(300, 500, { x: 300, y: 920 }, [3, 1]) }]
  assert.deepEqual(pongStateAt(scored, 1030).ball, { x: 420, y: 480 })
  assert.equal(pongStateAt(scored, 1040), scored[1].game)
})

test('frame buffer keeps recent ordered frames and restarts after gaps, clock jumps or invalid times', () => {
  const frame = (serverTime, x = 400) => ({ serverTime, game: at(x, 400, { x: 400, y: 500 }) })
  let frames = []
  for (let time = 0; time <= 400; time += 20) {
    frames = pushPongFrame(frames, frame(time))
  }
  assert.equal(frames.length, 12)
  assert.equal(frames.at(-1).serverTime, 400)
  // 같은 밀리초의 상태는 최신 상태로 바꿉니다.
  frames = pushPongFrame(frames, frame(400, 500))
  assert.equal(frames.length, 12)
  assert.equal(frames.at(-1).game.paddles[0].x, 500)
  assert.equal(pushPongFrame(frames, frame(1000)).length, 1)
  assert.equal(pushPongFrame(frames, frame(100)).length, 1)
  assert.equal(pushPongFrame(frames, frame(NaN)).length, 1)
})

test('server clock offset follows the fastest delivery and slowly adapts to clock changes', () => {
  assert.equal(nextServerOffset(null, -40), -40)
  // 늦게 도착한 상태(-90)는 기준을 크게 낮추지 않고, 더 빠른 상태(-30)는 바로 반영합니다.
  assert.equal(nextServerOffset(-40, -90), -40.5)
  assert.equal(nextServerOffset(-40, -30), -30)
  assert.equal(nextServerOffset(-40, NaN), -40)
  // 퐁은 기본값(resetMs 없음)을 쓰므로 크게 늦은 상태 하나로 기준이 튀지 않습니다.
  assert.equal(nextServerOffset(-40, -5000), -40.5)
})

test('room clock offset jumps to a new value when the device clock clearly changed', () => {
  // 1초 넘게 작아진 표본은 지연이 아니라 기기 시계가 앞으로 바뀐 것으로 보고 바로 따릅니다.
  assert.equal(nextServerOffset(-40, -1100, 0.5, 1000), -1100)
  // 그보다 작은 차이는 지연의 흔들림으로 보고 기준을 조금만 낮춥니다.
  assert.equal(nextServerOffset(-40, -900, 0.5, 1000), -40.5)
  assert.equal(nextServerOffset(-40, 2000, 0.5, 1000), 2000)
})

test('my paddle is drawn inside the same horizontal limits the server applies', () => {
  assert.equal(clampPaddle(0, game), 80)
  assert.equal(clampPaddle(400, game), 400)
  assert.equal(clampPaddle(800, game), 720)
})

test('pong recovery snapshots skip position-only frames but save meaningful changes at once', () => {
  const saved = snapshotRecord(room, 1000)
  const moved = { ...room, revision: 13, pong: at(500, 300, { x: 300, y: 300 }) }
  assert.equal(shouldSaveSnapshot(room, 1000, undefined), true)
  // 위치만 바뀐 상태는 1초가 지나야 다시 저장합니다.
  assert.equal(shouldSaveSnapshot(moved, 1500, saved), false)
  assert.equal(shouldSaveSnapshot(moved, 2000, saved), true)
  // 점수·일시정지·방 상태가 바뀌면 바로 저장합니다.
  const scored = { ...moved, pong: at(500, 300, { x: 300, y: 300 }, [3, 1]) }
  assert.equal(shouldSaveSnapshot(scored, 1100, saved), true)
  assert.equal(shouldSaveSnapshot({ ...room, pong: { ...game, paused: true } }, 1100, saved), true)
  assert.equal(shouldSaveSnapshot({ ...room, status: 'closed' }, 1100, saved), true)
  // 다른 게임은 지금처럼 모든 상태를 저장합니다.
  assert.equal(shouldSaveSnapshot({ ...room, gameType: 'othello' }, 1100, saved), true)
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
    [
      'othello',
      'whack-a-mole',
      'timing-bell',
      'pong',
      'card-match',
      'omok',
      'snake',
      'connect-four',
      'jump-tower',
      'cake-stack',
    ],
  )
  assert.equal(isGameType('pong'), true)
  assert.equal(gameName('pong'), '퐁')
  assert.equal(roomPath('pong', room.code), '/games/pong/room/ABCDEF')
})
