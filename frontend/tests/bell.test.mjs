import assert from 'node:assert/strict'
import { test } from 'node:test'
import { bellClock, isBellState, secondsLabel } from '../src/features/bell/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'

const start = Date.parse('2026-11-28T00:00:05Z')
const ids = new Set(['one', 'two'])
const game = {
  targetSeconds: 7,
  startsAt: new Date(start).toISOString(),
  endsAt: new Date(start + 12000).toISOString(),
  pausedAt: null,
  finished: false,
  winnerPlayerId: null,
  results: [...ids].map(playerId => ({
    playerId,
    rang: false,
    elapsedMillis: null,
    errorMillis: null,
  })),
}

test('preview, 3-2-1 countdown, start cue and deadline follow server timestamps', () => {
  assert.equal(bellClock(game, start - 5000).phase, 'preview')
  assert.deepEqual(bellClock(game, start - 3000), {
    phase: 'countdown',
    countdown: 3,
    active: false,
  })
  assert.equal(bellClock(game, start - 2000).countdown, 2)
  assert.equal(bellClock(game, start - 1000).countdown, 1)
  assert.equal(bellClock(game, start - 1).active, false)
  assert.deepEqual(bellClock(game, start), { phase: 'start', countdown: 0, active: true })
  assert.equal(bellClock(game, start + 800).phase, 'playing')
  assert.equal(bellClock(game, start + 11999).active, true)
  assert.equal(bellClock(game, start + 12000).active, false)
  assert.equal(bellClock(game, start + 12000).phase, 'ending')
})

test('waiting, disconnected and completed games disable input', () => {
  assert.equal(bellClock({ ...game, startsAt: null, endsAt: null }, start).phase, 'waiting')
  assert.equal(bellClock({ ...game, pausedAt: game.startsAt }, start + 3000).active, false)
  assert.equal(bellClock({ ...game, finished: true }, start).phase, 'finished')
  assert.equal(secondsLabel(7012), '7.012초')
  assert.equal(secondsLabel(0), '0.000초')
})

test('bell protocol validates target bounds, records, participants and server winner', () => {
  assert.equal(isBellState(game, ids), true)
  const finished = {
    ...game,
    finished: true,
    winnerPlayerId: 'one',
    results: [
      { playerId: 'one', rang: true, elapsedMillis: 7012, errorMillis: 12 },
      game.results[1],
    ],
  }
  assert.equal(isBellState(finished, ids), true)
  assert.equal(
    isBellState({ ...game, results: [{ ...game.results[0], rang: true }, game.results[1]] }, ids),
    true,
  )
  for (const invalid of [
    null,
    {},
    { ...game, targetSeconds: 2 },
    { ...game, targetSeconds: 16 },
    { ...game, targetSeconds: 7.5 },
    { ...game, startsAt: 'invalid' },
    { ...game, endsAt: null },
    { ...game, endsAt: new Date(start + 13000).toISOString() },
    { ...game, results: [game.results[0], game.results[0]] },
    { ...finished, winnerPlayerId: 'outsider' },
    { ...finished, winnerPlayerId: 'two' },
    { ...finished, finished: false },
    { ...finished, results: [{ ...finished.results[0], errorMillis: 100 }, game.results[1]] },
    { ...finished, results: [{ ...finished.results[0], elapsedMillis: -1 }, game.results[1]] },
    {
      ...finished,
      results: [
        { ...finished.results[0], elapsedMillis: 12000, errorMillis: 5000 },
        game.results[1],
      ],
    },
  ])
    assert.equal(isBellState(invalid, ids), false)
})

test('room snapshots accept bell lifecycle and reject mismatched game status', () => {
  const room = {
    code: 'ABCDEF',
    gameType: 'timing-bell',
    status: 'playing',
    revision: 1,
    gameNumber: 1,
    rematchReadyPlayerIds: [],
    readyPlayerIds: [],
    othello: null,
    bell: game,
    players: [...ids].map((playerId, i) => ({
      playerId,
      nickname: playerId,
      color: i ? 'white' : 'black',
    })),
    presence: [...ids].map(playerId => ({ playerId, connected: true, reconnectDeadline: null })),
    expiresAt: game.endsAt,
    serverTime: game.startsAt,
    closeReason: null,
  }
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, bell: null }), false)
  assert.equal(
    isRoomSnapshot({
      ...room,
      status: 'waiting',
      bell: null,
      players: room.players.slice(0, 1),
      presence: room.presence.slice(0, 1),
    }),
    true,
  )
  assert.equal(isRoomSnapshot({ ...room, status: 'closed', closeReason: 'left' }), true)
  assert.equal(
    isRoomSnapshot({ ...room, status: 'finished', bell: { ...game, finished: true } }),
    true,
  )
  assert.equal(isGameType('timing-bell'), true)
  assert.equal(gameName('timing-bell'), '타이밍 벨')
  assert.equal(roomPath('timing-bell', room.code), '/games/timing-bell/room/ABCDEF')
})
