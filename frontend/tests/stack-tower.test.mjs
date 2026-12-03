import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  cakeStackNotice,
  cakeStackResult,
  cameraProgress,
  fallingPiece,
  isCakeStackState,
  isMovingNow,
  layerY,
  movingLeft,
  PLAYBACK_MILLIS,
  TOP_Y,
} from '../src/features/cake-stack/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { gameInfo, gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

// 서버 CakeStackMatch 상수와 같은 고정 크기입니다.
const world = { width: 100, layerHeight: 8, startWidth: 50, perfectTolerance: 1.2 }
const playerIds = new Set(['host', 'guest'])
const startsAt = '2026-12-03T00:00:01.500Z'
const startMs = Date.parse(startsAt)

// 서버가 첫 상태로 보내는 형태입니다. 받침만 있고 1P(방장) 차례입니다.
const moving = {
  level: 1,
  width: 50,
  minLeft: 0,
  maxLeft: 50,
  sweepMillis: 1600,
  startFromMax: true,
  startsAt,
}
const first = {
  world,
  tower: [{ level: 0, left: 25, width: 50, playerId: null }],
  height: 0,
  builders: [
    { playerId: 'host', placed: 0, perfects: 0 },
    { playerId: 'guest', placed: 0, perfects: 0 },
  ],
  currentPlayerId: 'host',
  moving,
  combo: 0,
  dropCount: 0,
  lastDrop: null,
  finished: false,
  winnerPlayerId: null,
  endReason: null,
}
const cutDrop = {
  number: 1,
  playerId: 'host',
  outcome: 'cut',
  level: 1,
  droppedLeft: 35,
  droppedWidth: 50,
  placedLeft: 35,
  placedWidth: 40,
  cutLeft: 75,
  cutWidth: 10,
}
// 1P가 10만큼 어긋나게 쌓은 뒤 2P 차례입니다.
const afterCut = {
  ...first,
  tower: [
    { level: 0, left: 25, width: 50, playerId: null },
    { level: 1, left: 35, width: 40, playerId: 'host' },
  ],
  height: 1,
  builders: [
    { playerId: 'host', placed: 1, perfects: 0 },
    { playerId: 'guest', placed: 0, perfects: 0 },
  ],
  currentPlayerId: 'guest',
  moving: { ...moving, level: 2, width: 40, maxLeft: 60, startFromMax: false },
  dropCount: 1,
  lastDrop: cutDrop,
}
const missDrop = {
  number: 2,
  playerId: 'guest',
  outcome: 'miss',
  level: 2,
  droppedLeft: 0,
  droppedWidth: 40,
  placedLeft: 0,
  placedWidth: 0,
  cutLeft: 0,
  cutWidth: 40,
}
const lost = {
  ...afterCut,
  currentPlayerId: null,
  moving: null,
  dropCount: 2,
  lastDrop: missDrop,
  finished: true,
  winnerPlayerId: 'host',
  endReason: 'miss',
}

test('accepts waiting, stacked, missed and forfeited states', () => {
  assert.equal(isCakeStackState(first, playerIds), true)
  // 판이 막 시작해 출발 시각이 정해지기 전입니다.
  assert.equal(
    isCakeStackState({ ...first, moving: { ...moving, startsAt: null } }, playerIds),
    true,
  )
  assert.equal(isCakeStackState(afterCut, playerIds), true)
  assert.equal(isCakeStackState(lost, playerIds), true)
  const forfeited = {
    ...first,
    currentPlayerId: null,
    moving: null,
    finished: true,
    winnerPlayerId: 'guest',
    endReason: 'forfeit',
  }
  assert.equal(isCakeStackState(forfeited, playerIds, 'host'), true)
  // 기권으로 끝난 판은 기권한 사람이 이길 수 없습니다.
  assert.equal(isCakeStackState(forfeited, playerIds, 'guest'), false)
})

test('rejects inconsistent states', () => {
  for (const invalid of [
    null,
    { ...first, world: { ...world, width: 0 } },
    // 층 번호와 높이가 어긋남
    { ...first, height: 1 },
    { ...afterCut, tower: [afterCut.tower[1], afterCut.tower[0]] },
    // 무대 밖으로 나간 층
    {
      ...afterCut,
      tower: [afterCut.tower[0], { level: 1, left: 80, width: 40, playerId: 'host' }],
    },
    // 쌓은 층 수의 합과 높이가 다름
    { ...afterCut, builders: first.builders },
    // 참가자가 아닌 사람
    { ...first, builders: [first.builders[0], { playerId: 'stranger', placed: 0, perfects: 0 }] },
    // 움직이는 층 너비가 맨 위 층과 다름
    { ...afterCut, moving: { ...afterCut.moving, width: 50 } },
    // 움직이는 층 번호가 다음 층이 아님
    { ...afterCut, moving: { ...afterCut.moving, level: 5 } },
    // 진행 중인데 움직이는 층이 없음
    { ...first, moving: null },
    // 떨어뜨린 횟수와 마지막 결과 번호가 다름
    { ...afterCut, dropCount: 2 },
    { ...first, dropCount: 1 },
    // 완벽인데 잘린 조각이 있음
    { ...afterCut, lastDrop: { ...cutDrop, outcome: 'perfect' } },
    // 끝난 판의 이유와 마지막 결과가 맞지 않음
    { ...lost, endReason: 'forfeit' },
    { ...lost, lastDrop: cutDrop },
    { ...lost, winnerPlayerId: 'guest' },
    { ...lost, moving },
  ]) {
    assert.equal(isCakeStackState(invalid, playerIds), false)
  }
})

test('moving block follows the same triangle wave as the server', () => {
  // 1층은 오른쪽(maxLeft)에서 출발하고 시작 시각 전에는 그 자리에 멈춰 있습니다.
  assert.equal(movingLeft(moving, startMs - 5000), 50)
  assert.equal(movingLeft(moving, startMs), 50)
  assert.equal(movingLeft(moving, startMs + 800), 25)
  assert.equal(movingLeft(moving, startMs + 1600), 0)
  assert.equal(movingLeft(moving, startMs + 3200), 50)
  // 짝수 층은 왼쪽에서 출발합니다.
  const even = { ...moving, startFromMax: false }
  assert.equal(movingLeft(even, startMs), 0)
  assert.equal(movingLeft(even, startMs + 1600), 50)
  // 출발 시각이 정해지기 전에는 출발 가장자리입니다.
  assert.equal(movingLeft({ ...moving, startsAt: null }, startMs + 800), 50)
})

test('block can be dropped only once it starts moving', () => {
  assert.equal(isMovingNow(moving, startMs - 1), false)
  assert.equal(isMovingNow(moving, startMs), true)
  assert.equal(isMovingNow({ ...moving, startsAt: null }, startMs), false)
  assert.equal(isMovingNow(null, startMs), false)
})

test('layers are placed relative to the top layer', () => {
  assert.equal(layerY(1, 1, world), TOP_Y)
  assert.equal(layerY(0, 1, world), TOP_Y + 8)
  assert.equal(layerY(5, 3, world), TOP_Y - 16)
})

test('camera slides after a drop and the cut piece falls then fades', () => {
  // 재생이 없거나 못 걸친 판은 카메라가 움직이지 않습니다.
  assert.equal(cameraProgress(cutDrop, null), 1)
  assert.equal(cameraProgress(missDrop, 100), 1)
  assert.equal(cameraProgress(cutDrop, 0), 0)
  assert.equal(cameraProgress(cutDrop, 250), 0)
  assert.equal(cameraProgress(cutDrop, 750), 1)
  assert.ok(cameraProgress(cutDrop, 500) > 0 && cameraProgress(cutDrop, 500) < 1)

  const start = fallingPiece(cutDrop, 0)
  assert.deepEqual([start.left, start.width, start.dy, start.opacity], [75, 10, 0, 1])
  // 오른쪽으로 삐져나온 조각은 오른쪽으로 기울며 점점 아래로 떨어집니다.
  const later = fallingPiece(cutDrop, 600)
  assert.ok(later.dy > 0 && later.rotate > 0 && later.opacity < 1)
  assert.equal(fallingPiece(cutDrop, PLAYBACK_MILLIS), null)
  assert.equal(fallingPiece(cutDrop, null), null)
  // 왼쪽 조각은 왼쪽으로 기웁니다.
  assert.ok(fallingPiece({ ...cutDrop, cutLeft: 25, placedLeft: 35 }, 600).rotate < 0)
  // 완벽은 떨어지는 조각이 없고, 못 걸친 층은 전체가 떨어집니다.
  assert.equal(fallingPiece({ ...cutDrop, outcome: 'perfect', cutWidth: 0 }, 100), null)
  assert.equal(fallingPiece(missDrop, 100).width, 40)
})

test('shows result text and perfect notice', () => {
  const nameOf = id => (id === 'host' ? '방장' : '손님')
  assert.equal(cakeStackResult(afterCut, 'host', nameOf), null)
  assert.deepEqual(cakeStackResult(lost, 'host', nameOf), {
    title: '내가 이겼어요!',
    reason: '손님님이 케이크를 놓쳤어요.',
    height: '1층 케이크',
  })
  assert.equal(cakeStackResult(lost, 'guest', nameOf).reason, '내가 케이크를 놓쳤어요.')
  assert.equal(cakeStackResult(lost, 'guest', nameOf).title, '방장님이 이겼어요!')
  const perfect = { ...cutDrop, outcome: 'perfect', cutWidth: 0 }
  assert.equal(cakeStackNotice(perfect, 1, 100), '완벽!')
  assert.equal(cakeStackNotice(perfect, 3, 100), '완벽! 3연속')
  assert.equal(cakeStackNotice(cutDrop, 0, 100), null)
  assert.equal(cakeStackNotice(perfect, 1, null), null)
  assert.equal(cakeStackNotice(perfect, 1, PLAYBACK_MILLIS * 2), null)
})

test('room snapshots read only the cake stack field of a cake stack room', () => {
  const room = {
    code: 'ABCDEF',
    gameType: 'cake-stack',
    status: 'playing',
    revision: 3,
    gameNumber: 1,
    rematchReadyPlayerIds: [],
    readyPlayerIds: [],
    othello: null,
    cakeStack: first,
    players: [
      { playerId: 'host', nickname: '민서', color: 'black' },
      { playerId: 'guest', nickname: '지훈', color: 'white' },
    ],
    presence: ['host', 'guest'].map(playerId => ({
      playerId,
      connected: true,
      reconnectDeadline: null,
    })),
    expiresAt: '2026-12-03T06:00:00Z',
    serverTime: '2026-12-03T00:00:00Z',
    closeReason: null,
  }
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, cakeStack: null }), false)
  assert.equal(isRoomSnapshot({ ...room, cakeStack: { ...first, height: 3 } }), false)
  // 다른 게임의 상태 필드가 채워져 있어도 케이크 쌓기 방은 cakeStack만 봅니다.
  assert.equal(isRoomSnapshot({ ...room, cakeStack: null, jumpTower: first }), false)
})

test('cake stack is appended last in the catalog with its own route and texts', () => {
  assert.equal(games.at(-1).id, 'cake-stack')
  assert.equal(games.at(-1).path, '/games/cake-stack')
  assert.equal(games.at(-2).id, 'jump-tower')
  assert.equal(isGameType('cake-stack'), true)
  assert.equal(gameName('cake-stack'), '케이크 쌓기')
  assert.equal(gameInfo['cake-stack'].stones, false)
  assert.ok(gameInfo['cake-stack'].genres.includes('순발력'))
  assert.equal(roomPath('cake-stack', 'ABCDEF'), '/games/cake-stack/room/ABCDEF')
})
