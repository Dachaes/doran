import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  blockDrawTime,
  stackTowerNotice,
  stackTowerResult,
  cameraProgress,
  fallingPiece,
  isStackTowerState,
  isMovingNow,
  layerY,
  movingLeft,
  needsFrameClock,
  PLAYBACK_MILLIS,
  TOP_Y,
} from '../src/features/stack-tower/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { gameInfo, gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

// 서버 StackTowerMatch 상수와 같은 고정 크기입니다.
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
  assert.equal(isStackTowerState(first, playerIds), true)
  // 판이 막 시작해 출발 시각이 정해지기 전입니다.
  assert.equal(
    isStackTowerState({ ...first, moving: { ...moving, startsAt: null } }, playerIds),
    true,
  )
  assert.equal(isStackTowerState(afterCut, playerIds), true)
  assert.equal(isStackTowerState(lost, playerIds), true)
  const forfeited = {
    ...first,
    currentPlayerId: null,
    moving: null,
    finished: true,
    winnerPlayerId: 'guest',
    endReason: 'forfeit',
  }
  assert.equal(isStackTowerState(forfeited, playerIds, 'host'), true)
  // 기권으로 끝난 판은 기권한 사람이 이길 수 없습니다.
  assert.equal(isStackTowerState(forfeited, playerIds, 'guest'), false)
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
    assert.equal(isStackTowerState(invalid, playerIds), false)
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

test('a pressed block stays where it was pressed until the server result arrives', () => {
  const now = startMs + 1200
  // 아직 누르지 않았으면 지금 시각으로 그려 층이 계속 움직입니다.
  assert.equal(blockDrawTime(null, 0, now), now)
  // 누른 뒤 결과가 오기 전(떨어뜨린 횟수가 그대로)에는 누른 시각으로 그려 그 자리에 멈춥니다.
  const held = { dropCount: 0, pressedAt: startMs + 800 }
  assert.equal(blockDrawTime(held, 0, now), startMs + 800)
  assert.equal(movingLeft(moving, blockDrawTime(held, 0, now)), 25)
  // 결과가 와서 횟수가 바뀌면 남은 기록과 상관없이 다음 층을 지금 시각으로 그립니다.
  assert.equal(blockDrawTime(held, 1, now), now)
})

test('frame clock runs only while a layer is moving in an open room', () => {
  // 진행 중인 판은 움직이는 층을 그려야 하므로 시계를 돌립니다. 출발 대기 중에도 출발 순간을 알아채야 합니다.
  assert.equal(needsFrameClock(first.moving, false), true)
  assert.equal(needsFrameClock(afterCut.moving, false), true)
  // 끝난 판은 마지막 떨어뜨리기(lastDrop)가 남아 있어도 결과 화면에서 시계를 멈춥니다.
  assert.notEqual(lost.lastDrop, null)
  assert.equal(needsFrameClock(lost.moving, false), false)
  // 진행 중에 방이 닫히면 움직이는 층이 남아 있어도 멈춥니다.
  assert.equal(needsFrameClock(afterCut.moving, true), false)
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
  assert.equal(stackTowerResult(afterCut, 'host', nameOf), null)
  assert.deepEqual(stackTowerResult(lost, 'host', nameOf), {
    title: '내가 이겼어요!',
    reason: '손님님이 케이크를 놓쳤어요.',
    height: '1층 케이크',
  })
  assert.equal(stackTowerResult(lost, 'guest', nameOf).reason, '내가 케이크를 놓쳤어요.')
  assert.equal(stackTowerResult(lost, 'guest', nameOf).title, '방장님이 이겼어요!')
  const perfect = { ...cutDrop, outcome: 'perfect', cutWidth: 0 }
  assert.equal(stackTowerNotice(perfect, 1, 100), '완벽!')
  assert.equal(stackTowerNotice(perfect, 3, 100), '완벽! 3연속')
  assert.equal(stackTowerNotice(cutDrop, 0, 100), null)
  assert.equal(stackTowerNotice(perfect, 1, null), null)
  assert.equal(stackTowerNotice(perfect, 1, PLAYBACK_MILLIS * 2), null)
})

test('room snapshots read only the stack tower field of a stack tower room', () => {
  const room = {
    code: 'ABCDEF',
    gameType: 'stack-tower',
    status: 'playing',
    revision: 3,
    gameNumber: 1,
    rematchReadyPlayerIds: [],
    readyPlayerIds: [],
    othello: null,
    stackTower: first,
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
  assert.equal(isRoomSnapshot({ ...room, stackTower: null }), false)
  assert.equal(isRoomSnapshot({ ...room, stackTower: { ...first, height: 3 } }), false)
  // 다른 게임의 상태 필드가 채워져 있어도 스택 타워 방은 stackTower만 봅니다.
  assert.equal(isRoomSnapshot({ ...room, stackTower: null, jumpUp: first }), false)
})

test('stack tower is appended last in the catalog with its own route and texts', () => {
  assert.equal(games.at(-1).id, 'stack-tower')
  assert.equal(games.at(-1).path, '/games/stack-tower')
  assert.equal(games.at(-2).id, 'jump-up')
  assert.equal(isGameType('stack-tower'), true)
  assert.equal(gameName('stack-tower'), '스택 타워')
  assert.equal(gameInfo['stack-tower'].stones, false)
  assert.ok(gameInfo['stack-tower'].genres.includes('순발력'))
  assert.equal(roomPath('stack-tower', 'ABCDEF'), '/games/stack-tower/room/ABCDEF')
})
