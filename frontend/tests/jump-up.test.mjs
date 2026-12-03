import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  chargeRatio,
  directionFromKey,
  directionFromPointer,
  framePosition,
  isJumpTowerState,
  jumpPhase,
  jumpTowerHud,
  jumpTowerNotices,
  jumpTowerResult,
  jumpTowerScene,
  NOTICE_MILLIS,
  screenY,
  spikePath,
  zoneBounds,
} from '../src/features/jump-tower/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { gameInfo, gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

// 서버 JumpTowerPhysics 상수와 같은 고정 크기입니다(플레이어 너비 = 1).
const world = {
  width: 18,
  viewHeight: 16,
  cameraBelow: 3,
  playerWidth: 1,
  playerHeight: 1.2,
  platformThickness: 0.6,
  spikeHeight: 0.48,
  maxChargeMillis: 600,
}
const playerIds = new Set(['host', 'guest'])
const start = { level: 0, left: 4.5, top: 0, width: 5, spikeSide: null, spikeWidth: 0 }
const first = { level: 1, left: 8, top: 3, width: 5, spikeSide: null, spikeWidth: 0 }
const second = { level: 2, left: 2, top: 6.5, width: 5, spikeSide: 'LEFT', spikeWidth: 1 }

// 서버가 첫 상태로 보내는 형태입니다. 1P(방장) 차례, 아직 뛴 적 없음.
const game = {
  world,
  player: { x: 7, y: 0 },
  platforms: [start, first],
  height: 0,
  climbers: [
    { playerId: 'host', landings: 0 },
    { playerId: 'guest', landings: 0 },
  ],
  currentPlayerId: 'host',
  jumpCount: 0,
  lastJump: null,
  spikesActive: false,
  finished: false,
  winnerPlayerId: null,
  endReason: null,
}
// 1P가 다음 발판에 안착한 점프입니다. 궤적 점은 0·50·100ms, 마지막 점은 130ms의 위치입니다.
const jump = {
  number: 1,
  playerId: 'host',
  direction: 'RIGHT',
  chargeMillis: 300,
  power: 0.5,
  outcome: 'next',
  frames: [
    { x: 7, y: 0 },
    { x: 7.5, y: 2 },
    { x: 8.5, y: 4 },
    { x: 9.5, y: 3 },
  ],
  frameMillis: 50,
  durationMillis: 130,
  settleMillis: 500,
  platforms: [start, first],
  spikesBegan: false,
  narrowed: false,
}
const landed = {
  ...game,
  player: { x: 9.5, y: 3 },
  platforms: [first, second],
  height: 1,
  climbers: [
    { playerId: 'host', landings: 1 },
    { playerId: 'guest', landings: 0 },
  ],
  currentPlayerId: 'guest',
  jumpCount: 1,
  lastJump: jump,
}
// 2P가 떨어져 1P가 이긴 종료 상태입니다. 떨어지면 발판은 그대로이고 위치만 화면 아래로 내려갑니다.
const fell = {
  ...landed,
  player: { x: 12, y: -4.5 },
  currentPlayerId: null,
  jumpCount: 2,
  lastJump: {
    ...jump,
    number: 2,
    playerId: 'guest',
    direction: 'LEFT',
    outcome: 'fall',
    frames: [
      { x: 9.5, y: 3 },
      { x: 12, y: -4.5 },
    ],
    durationMillis: 50,
    settleMillis: 0,
    platforms: [first, second],
  },
  finished: true,
  winnerPlayerId: 'host',
  endReason: 'fall',
}
const room = {
  code: 'ABCDEF',
  gameType: 'jump-tower',
  status: 'playing',
  revision: 3,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  jumpTower: game,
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

test('server jump tower states are accepted only with consistent platforms, turns and results', () => {
  assert.equal(isJumpTowerState(game, playerIds), true)
  assert.equal(isJumpTowerState(landed, playerIds), true)
  assert.equal(isJumpTowerState(fell, playerIds), true)
  for (const invalid of [
    null,
    { ...game, world: { ...world, width: 0 } },
    { ...game, player: { x: Number.NaN, y: 0 } },
    { ...game, platforms: [start] },
    // 화면의 두 발판은 지금 발판과 바로 다음 발판이며, 지금 발판의 번호가 높이 단계입니다.
    { ...game, platforms: [start, second] },
    { ...game, height: 1 },
    { ...game, platforms: [start, { ...first, left: 14 }] },
    { ...game, platforms: [start, { ...first, spikeSide: 'LEFT', spikeWidth: 0 }] },
    { ...game, platforms: [start, { ...first, spikeSide: 'LEFT', spikeWidth: 5 }] },
    { ...game, platforms: [start, { ...first, spikeSide: 'UP', spikeWidth: 1 }] },
    { ...game, platforms: [start, { ...first, spikeWidth: 1 }] },
    // 1P·2P는 이 방의 서로 다른 참가자이고, 안착 횟수의 합이 높이 단계입니다.
    { ...game, climbers: [game.climbers[0], game.climbers[0]] },
    { ...game, climbers: [game.climbers[0], { playerId: 'stranger', landings: 0 }] },
    { ...landed, climbers: [{ playerId: 'host', landings: 0 }, landed.climbers[1]] },
    { ...game, currentPlayerId: 'stranger' },
    { ...game, currentPlayerId: null },
    { ...game, winnerPlayerId: 'host' },
    // 마지막 점프 번호는 점프 횟수와 같고, 첫 점프 전에는 마지막 점프가 없습니다.
    { ...game, jumpCount: 1 },
    { ...landed, jumpCount: 2 },
    { ...landed, lastJump: { ...jump, outcome: 'fly' } },
    { ...landed, lastJump: { ...jump, direction: 'UP' } },
    { ...landed, lastJump: { ...jump, chargeMillis: 601 } },
    { ...landed, lastJump: { ...jump, power: 1.5 } },
    { ...landed, lastJump: { ...jump, frames: [] } },
    { ...landed, lastJump: { ...jump, playerId: 'stranger' } },
    { ...landed, lastJump: { ...jump, platforms: [start] } },
    // 끝난 판은 차례가 없고, 마지막으로 뛴 사람이 그 점프의 결과(가시·추락)로 집니다.
    { ...fell, currentPlayerId: 'guest' },
    { ...fell, winnerPlayerId: null },
    { ...fell, winnerPlayerId: 'guest' },
    { ...fell, endReason: 'spike' },
    { ...fell, endReason: 'forfeit' },
  ]) {
    assert.equal(isJumpTowerState(invalid, playerIds), false, JSON.stringify(invalid)?.slice(0, 80))
  }
})

test('forfeited jump tower states are won by the player who did not forfeit', () => {
  const forfeited = {
    ...landed,
    currentPlayerId: null,
    finished: true,
    winnerPlayerId: 'host',
    endReason: 'forfeit',
  }
  assert.equal(isJumpTowerState(forfeited, playerIds, 'guest'), true)
  assert.equal(isJumpTowerState(forfeited, playerIds), false)
  assert.equal(
    isJumpTowerState({ ...forfeited, winnerPlayerId: 'guest' }, playerIds, 'guest'),
    false,
  )
  assert.equal(isJumpTowerState({ ...forfeited, endReason: 'fall' }, playerIds, 'guest'), false)
  // 첫 점프 전에도 기권할 수 있습니다.
  assert.equal(
    isJumpTowerState({ ...forfeited, ...game, ...forfeitFields('guest') }, playerIds, 'host'),
    true,
  )
})

// 처음 상태에서 기권했을 때의 종료 필드입니다.
function forfeitFields(winnerPlayerId) {
  return { currentPlayerId: null, finished: true, winnerPlayerId, endReason: 'forfeit' }
}

test('playback interpolates between server trajectory points and ends on the last point', () => {
  assert.deepEqual(framePosition(jump, -10), { x: 7, y: 0 })
  assert.deepEqual(framePosition(jump, 0), { x: 7, y: 0 })
  assert.deepEqual(framePosition(jump, 25), { x: 7.25, y: 1 })
  assert.deepEqual(framePosition(jump, 50), { x: 7.5, y: 2 })
  // 마지막 구간은 100ms의 점에서 durationMillis(130ms)의 마지막 점까지입니다.
  assert.deepEqual(framePosition(jump, 115), { x: 9, y: 3.5 })
  assert.deepEqual(framePosition(jump, 130), { x: 9.5, y: 3 })
  assert.deepEqual(framePosition(jump, 999), { x: 9.5, y: 3 })
  assert.deepEqual(framePosition({ ...jump, frames: [{ x: 1, y: 2 }] }, 50), { x: 1, y: 2 })

  assert.equal(jumpPhase(null, 10), 'done')
  assert.equal(jumpPhase(jump, null), 'done')
  assert.equal(jumpPhase(jump, 0), 'flying')
  assert.equal(jumpPhase(jump, 129), 'flying')
  assert.equal(jumpPhase(jump, 130), 'settling')
  assert.equal(jumpPhase(jump, 629), 'settling')
  assert.equal(jumpPhase(jump, 630), 'done')
})

test('the scene flies over the old platforms, then raises the camera onto the new pair', () => {
  // 재생할 점프가 없으면 서버 최신 상태 그대로입니다. 화면 아래 끝은 지금 발판보다 cameraBelow만큼 아래입니다.
  const still = jumpTowerScene(landed, null)
  assert.equal(still.cameraBottom, 0)
  assert.deepEqual(still.player, landed.player)
  assert.deepEqual(
    still.platforms.map(view => [view.platform.level, view.opacity]),
    [
      [1, 1],
      [2, 1],
    ],
  )
  // 날아가는 동안에는 점프를 시작할 때의 발판·카메라를 씁니다.
  const flying = jumpTowerScene(landed, 50)
  assert.equal(flying.cameraBottom, -3)
  assert.deepEqual(flying.player, { x: 7.5, y: 2 })
  assert.deepEqual(
    flying.platforms.map(view => view.platform.level),
    [0, 1],
  )
  // 안착 뒤에는 카메라가 올라가며 지나온 발판이 흐려지고 새 발판이 나타납니다.
  const settling = jumpTowerScene(landed, 130 + 250)
  assert.ok(settling.cameraBottom > -3 && settling.cameraBottom < 0)
  assert.deepEqual(settling.player, { x: 9.5, y: 3 })
  const [old, stand, fresh] = settling.platforms
  assert.deepEqual([old.platform.level, stand.platform.level, fresh.platform.level], [0, 1, 2])
  assert.ok(old.opacity > 0 && old.opacity < 1)
  assert.equal(stand.opacity, 1)
  assert.ok(Math.abs(old.opacity + fresh.opacity - 1) < 1e-9)
  assert.deepEqual(jumpTowerScene(landed, 630), still)
  // 떨어진 판은 발판을 그대로 두고 캐릭터만 화면 아래로 사라집니다.
  const fallen = jumpTowerScene(fell, 50)
  assert.equal(fallen.cameraBottom, 0)
  assert.ok(
    screenY(fallen.player.y + world.playerHeight, fallen.cameraBottom, world) > world.viewHeight,
  )
})

test('the HUD shows pre-jump values while flying and reveals the server result on landing', () => {
  const flying = jumpTowerHud(landed, 60)
  assert.deepEqual(flying, {
    height: 0,
    currentPlayerId: 'host',
    landings: [0, 0],
    revealed: false,
    busy: true,
  })
  // 착지 순간부터 서버 값(높이·차례·안착 횟수)을 보여 주고, 카메라가 멈출 때까지 입력은 막습니다.
  assert.deepEqual(jumpTowerHud(landed, 130), {
    height: 1,
    currentPlayerId: 'guest',
    landings: [1, 0],
    revealed: true,
    busy: true,
  })
  assert.equal(jumpTowerHud(landed, 630).busy, false)
  assert.equal(jumpTowerHud(landed, null).busy, false)
  assert.equal(jumpTowerHud(game, null).currentPlayerId, 'host')
  // 같은 발판에 다시 내려앉은 점프는 높이와 차례가 그대로입니다.
  const hopped = {
    ...game,
    player: { x: 6, y: 0 },
    jumpCount: 1,
    lastJump: { ...jump, outcome: 'same', settleMillis: 0 },
  }
  assert.equal(isJumpTowerState(hopped, playerIds), true)
  assert.equal(jumpTowerHud(hopped, 60).height, 0)
  assert.equal(jumpTowerHud(hopped, 60).currentPlayerId, 'host')
  // 마지막 점프로 끝난 판은 떨어지는 장면이 끝난 뒤 결과를 보여 줍니다.
  assert.equal(jumpTowerHud(fell, 10).revealed, false)
  assert.equal(jumpTowerHud(fell, 10).currentPlayerId, 'guest')
  assert.equal(jumpTowerHud(fell, 50).revealed, true)
  assert.equal(jumpTowerHud(fell, 50).currentPlayerId, null)
})

test('stage notices appear for a short while after the landing that changed the course', () => {
  const special = { ...jump, spikesBegan: true, narrowed: true }
  assert.deepEqual(jumpTowerNotices(special, null), [])
  assert.deepEqual(jumpTowerNotices(special, 60), [])
  assert.deepEqual(jumpTowerNotices(special, 130), ['가시 등장!', '발판이 좁아졌어요'])
  assert.deepEqual(jumpTowerNotices(special, 130 + NOTICE_MILLIS), [])
  assert.deepEqual(jumpTowerNotices(jump, 200), [])
  assert.deepEqual(jumpTowerNotices({ ...jump, narrowed: true }, 200), ['발판이 좁아졌어요'])
})

test('charge, pointer halves and arrow keys become jump inputs', () => {
  assert.equal(chargeRatio(-5, 600), 0)
  assert.equal(chargeRatio(Number.NaN, 600), 0)
  assert.equal(chargeRatio(150, 600), 0.25)
  assert.equal(chargeRatio(5000, 600), 1)
  assert.equal(directionFromPointer(10, 0, 100), 'LEFT')
  assert.equal(directionFromPointer(49.9, 0, 100), 'LEFT')
  assert.equal(directionFromPointer(50, 0, 100), 'RIGHT')
  assert.equal(directionFromPointer(260, 200, 100), 'RIGHT')
  assert.equal(directionFromKey('ArrowLeft'), 'LEFT')
  assert.equal(directionFromKey('ArrowRight'), 'RIGHT')
  assert.equal(directionFromKey('ArrowUp'), null)
  assert.equal(directionFromKey('a'), null)
})

test('the left half is the 1P zone and the right half is the 2P zone', () => {
  assert.deepEqual(zoneBounds(0, world), { left: 0, right: 9 })
  assert.deepEqual(zoneBounds(1, world), { left: 9, right: 18 })
})

test('spikes are drawn as teeth over the covered end of a platform', () => {
  assert.equal(spikePath(start, 0, world), null)
  // 왼쪽 가시 1칸은 발판 왼쪽 끝(2)에서 시작하는 톱니 두 개입니다. 화면 y는 아래로 증가합니다.
  const left = spikePath(second, 3.5, world)
  assert.ok(left.startsWith(`M2 ${world.viewHeight - 3}`))
  assert.equal(left.match(/L/g).length, 4)
  assert.ok(left.endsWith('Z'))
  const right = spikePath({ ...second, spikeSide: 'RIGHT', spikeWidth: 1.5 }, 3.5, world)
  assert.ok(right.startsWith('M5.5 '))
  assert.equal(right.match(/L/g).length, 6)
})

test('results name the winner and why the jumper lost, with the final height', () => {
  const nameOf = id => (id === 'host' ? '민서' : '지훈')
  assert.equal(jumpTowerResult(game, 'host', nameOf), null)
  assert.deepEqual(jumpTowerResult(fell, 'host', nameOf), {
    title: '내가 이겼어요!',
    reason: '지훈님이 떨어졌어요.',
    height: '최종 높이 1',
  })
  assert.deepEqual(jumpTowerResult({ ...fell, endReason: 'spike' }, 'guest', nameOf), {
    title: '민서님이 이겼어요!',
    reason: '내가 가시에 닿았어요.',
    height: '최종 높이 1',
  })
  const forfeited = { ...landed, ...forfeitFields('guest') }
  assert.equal(jumpTowerResult(forfeited, 'guest', nameOf).reason, null)
})

test('room snapshots require jump tower state only after the host starts the game', () => {
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, jumpTower: null }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished', jumpTower: fell }), true)
  assert.equal(isRoomSnapshot({ ...room, jumpTower: fell }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'waiting', jumpTower: null }), true)
  // 다른 게임의 상태 필드가 채워져 있어도 점프 타워 방은 jumpTower만 봅니다.
  assert.equal(isRoomSnapshot({ ...room, jumpTower: null, connectFour: game }), false)
  // 기권으로 끝난 방은 기권하지 않은 사람이 승자여야 합니다.
  const forfeited = {
    ...room,
    status: 'finished',
    forfeitPlayerId: 'guest',
    jumpTower: { ...landed, ...forfeitFields('host') },
  }
  assert.equal(isRoomSnapshot(forfeited), true)
  assert.equal(
    isRoomSnapshot({ ...forfeited, jumpTower: { ...landed, ...forfeitFields('guest') } }),
    false,
  )
  const moved = { ...room, revision: 4, jumpTower: landed }
  assert.deepEqual(
    decodeRoomMessage(JSON.stringify({ type: 'room', room: moved })).room.jumpTower,
    landed,
  )
})

test('jump tower is appended after connect four in the catalog with its own route and texts', () => {
  const index = games.findIndex(game => game.id === 'jump-tower')
  assert.equal(games[index].path, '/games/jump-tower')
  assert.equal(games[index - 1].id, 'connect-four')
  assert.equal(isGameType('jump-tower'), true)
  assert.equal(gameName('jump-tower'), '점프 타워')
  assert.equal(gameInfo['jump-tower'].stones, false)
  assert.ok(gameInfo['jump-tower'].genres.includes('순발력'))
  assert.equal(roomPath('jump-tower', room.code), '/games/jump-tower/room/ABCDEF')
})
