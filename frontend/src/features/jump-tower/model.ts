import type {
  JumpDirection,
  JumpTowerJump,
  JumpTowerPlatform,
  JumpTowerPoint,
  JumpTowerState,
  JumpTowerWorld,
} from './types.ts'

// 점프 타워 화면에서 쓰는 순수 함수 모음입니다. 물리 계산·발판 생성·승패 판정은 백엔드가 하고,
// 여기서는 서버가 보낸 궤적을 시간에 맞춰 이어 그리고(재생), 그 시점의 화면·안내 값을 고르기만 합니다.

// "가시 등장!", "발판이 좁아졌어요" 안내를 안착 뒤 얼마나 보여 줄지입니다.
export const NOTICE_MILLIS = 2500

const OUTCOMES = ['next', 'same', 'spike', 'fall']
const DIRECTIONS: readonly unknown[] = ['LEFT', 'RIGHT']
// 서버 좌표의 소수 오차를 허용하는 범위입니다.
const EPSILON = 1e-6

const isNumber = (value: unknown): value is number =>
  typeof value === 'number' && Number.isFinite(value)
const isCount = (value: unknown): value is number => Number.isInteger(value) && Number(value) >= 0
const isPositive = (value: unknown): value is number => isNumber(value) && value > 0

function isWorld(value: unknown): value is JumpTowerWorld {
  if (!value || typeof value !== 'object') {
    return false
  }
  const world = value as Partial<JumpTowerWorld>
  return [
    world.width,
    world.viewHeight,
    world.cameraBelow,
    world.playerWidth,
    world.playerHeight,
    world.platformThickness,
    world.spikeHeight,
    world.maxChargeMillis,
  ].every(isPositive)
}

function isPoint(value: unknown): value is JumpTowerPoint {
  if (!value || typeof value !== 'object') {
    return false
  }
  const point = value as Partial<JumpTowerPoint>
  return isNumber(point.x) && isNumber(point.y)
}

// 발판은 벽 사이에 있어야 하고, 가시는 발판보다 좁아야 합니다(가시가 없으면 너비 0).
function isPlatform(value: unknown, world: JumpTowerWorld): value is JumpTowerPlatform {
  if (!value || typeof value !== 'object') {
    return false
  }
  const platform = value as Partial<JumpTowerPlatform>
  if (
    !isCount(platform.level) ||
    !isNumber(platform.left) ||
    !isNumber(platform.top) ||
    !isPositive(platform.width) ||
    platform.left < -EPSILON ||
    platform.left + platform.width > world.width + EPSILON ||
    !isNumber(platform.spikeWidth)
  ) {
    return false
  }
  if (platform.spikeSide === null) {
    return platform.spikeWidth === 0
  }
  return (
    DIRECTIONS.includes(platform.spikeSide) &&
    platform.spikeWidth > 0 &&
    platform.spikeWidth < platform.width
  )
}

// 화면의 두 발판은 [지금 발판, 바로 다음 발판] 순서입니다.
function isPlatformPair(value: unknown, world: JumpTowerWorld): value is JumpTowerPlatform[] {
  return (
    Array.isArray(value) &&
    value.length === 2 &&
    value.every(platform => isPlatform(platform, world)) &&
    value[1].level === value[0].level + 1
  )
}

function isJump(value: unknown, world: JumpTowerWorld, climberIds: Set<string>) {
  if (!value || typeof value !== 'object') {
    return false
  }
  const jump = value as Partial<JumpTowerJump>
  return (
    isCount(jump.number) &&
    jump.number >= 1 &&
    typeof jump.playerId === 'string' &&
    climberIds.has(jump.playerId) &&
    DIRECTIONS.includes(jump.direction) &&
    isNumber(jump.chargeMillis) &&
    jump.chargeMillis >= 0 &&
    jump.chargeMillis <= world.maxChargeMillis &&
    isNumber(jump.power) &&
    jump.power >= 0 &&
    jump.power <= 1 &&
    OUTCOMES.includes(jump.outcome as string) &&
    Array.isArray(jump.frames) &&
    jump.frames.length > 0 &&
    jump.frames.every(isPoint) &&
    isPositive(jump.frameMillis) &&
    isCount(jump.durationMillis) &&
    isCount(jump.settleMillis) &&
    isPlatformPair(jump.platforms, world) &&
    typeof jump.spikesBegan === 'boolean' &&
    typeof jump.narrowed === 'boolean'
  )
}

// 서버·복구 저장소에서 받은 점프 타워 상태의 형태만 검사합니다. 물리와 승패는 서버가 판정합니다.
// forfeitPlayerId가 있으면 기권으로 끝난 판입니다. 마지막 점프와 관계없이 기권하지 않은 사람이 이깁니다.
export function isJumpTowerState(
  value: unknown,
  playerIds: Set<string>,
  forfeitPlayerId: string | null = null,
): value is JumpTowerState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<JumpTowerState>
  if (
    !isWorld(game.world) ||
    !isPoint(game.player) ||
    !isPlatformPair(game.platforms, game.world) ||
    !isCount(game.height) ||
    game.platforms[0].level !== game.height ||
    !Array.isArray(game.climbers) ||
    game.climbers.length !== 2 ||
    !isCount(game.jumpCount) ||
    typeof game.spikesActive !== 'boolean' ||
    typeof game.finished !== 'boolean'
  ) {
    return false
  }
  // 1P·2P는 이 방의 서로 다른 참가자이고, 두 사람의 안착 횟수를 더하면 높이 단계입니다.
  const climberIds = new Set(game.climbers.map(climber => climber?.playerId))
  if (
    climberIds.size !== 2 ||
    !game.climbers.every(
      climber => climber && playerIds.has(climber.playerId) && isCount(climber.landings),
    ) ||
    game.climbers[0].landings + game.climbers[1].landings !== game.height
  ) {
    return false
  }
  const ids = climberIds as Set<string>
  // 첫 점프 전에는 마지막 점프가 없고, 그 뒤로는 마지막 점프 번호가 점프 횟수와 같습니다.
  if (
    game.lastJump === null
      ? game.jumpCount !== 0
      : !isJump(game.lastJump, game.world, ids) || game.lastJump!.number !== game.jumpCount
  ) {
    return false
  }
  if (!game.finished) {
    return (
      typeof game.currentPlayerId === 'string' &&
      ids.has(game.currentPlayerId) &&
      game.winnerPlayerId === null &&
      game.endReason === null
    )
  }
  if (
    game.currentPlayerId !== null ||
    typeof game.winnerPlayerId !== 'string' ||
    !ids.has(game.winnerPlayerId)
  ) {
    return false
  }
  if (forfeitPlayerId !== null) {
    return game.endReason === 'forfeit' && game.winnerPlayerId !== forfeitPlayerId
  }
  // 기권이 아니면 마지막 점프로 끝났습니다. 뛴 사람이 지고, 끝난 이유는 그 점프의 결과입니다.
  return (
    (game.endReason === 'spike' || game.endReason === 'fall') &&
    game.lastJump?.outcome === game.endReason &&
    game.lastJump.playerId !== game.winnerPlayerId
  )
}

// 재생 시작 후 elapsed 밀리초 시점의 캐릭터 위치입니다. 서버 궤적 점 사이를 직선으로 이어 부드럽게 그립니다.
// i번째 점은 i × frameMillis 시각, 마지막 점은 durationMillis 시각의 위치입니다.
export function framePosition(
  jump: Pick<JumpTowerJump, 'frames' | 'frameMillis' | 'durationMillis'>,
  elapsed: number,
): JumpTowerPoint {
  const { frames, frameMillis, durationMillis } = jump
  const last = frames.length - 1
  if (last === 0 || elapsed <= 0) {
    return frames[0]
  }
  if (elapsed >= durationMillis) {
    return frames[last]
  }
  const index = Math.min(Math.floor(elapsed / frameMillis), last - 1)
  const start = index * frameMillis
  const end = index + 1 === last ? durationMillis : (index + 1) * frameMillis
  const ratio = end > start ? Math.min(1, (elapsed - start) / (end - start)) : 1
  const from = frames[index]
  const to = frames[index + 1]
  return { x: from.x + (to.x - from.x) * ratio, y: from.y + (to.y - from.y) * ratio }
}

// 점프 재생의 단계입니다. 날아가는 중(flying) → 안착 뒤 카메라 이동(settling) → 끝(done)입니다.
// elapsed가 null이면 재생할 점프가 없다는 뜻으로, 서버 최신 상태를 그대로 보여 줍니다.
export type JumpPhase = 'flying' | 'settling' | 'done'

export function jumpPhase(jump: JumpTowerJump | null, elapsed: number | null): JumpPhase {
  if (!jump || elapsed === null) {
    return 'done'
  }
  if (elapsed < jump.durationMillis) {
    return 'flying'
  }
  return elapsed < jump.durationMillis + jump.settleMillis ? 'settling' : 'done'
}

// 화면에 그릴 발판 하나와 그 투명도(0~1)입니다. 카메라가 올라갈 때 지나온 발판은 흐려지고 새 발판이 나타납니다.
export interface PlatformView {
  platform: JumpTowerPlatform
  opacity: number
}

export interface JumpTowerScene {
  // 화면 아래쪽 끝의 서버 y 좌표입니다. 이 값이 클수록 위쪽을 보고 있습니다.
  cameraBottom: number
  player: JumpTowerPoint
  platforms: PlatformView[]
}

// 카메라가 처음엔 빠르게, 끝에서는 천천히 멈추도록 하는 곡선입니다.
const easeOut = (ratio: number) => 1 - (1 - ratio) ** 3

// 재생 시점에 맞는 장면입니다. 날아가는 동안은 점프를 시작할 때의 발판·카메라를 쓰고,
// 다음 발판에 안착하면 settleMillis 동안 카메라를 올리며 지나온 발판을 지우고 새 발판을 보여 줍니다.
export function jumpTowerScene(game: JumpTowerState, elapsed: number | null): JumpTowerScene {
  const { cameraBelow } = game.world
  const jump = game.lastJump
  const phase = jumpPhase(jump, elapsed)
  if (!jump || elapsed === null || phase === 'done') {
    return {
      cameraBottom: game.platforms[0].top - cameraBelow,
      player: game.player,
      platforms: game.platforms.map(platform => ({ platform, opacity: 1 })),
    }
  }
  const [from, landed] = jump.platforms
  if (phase === 'flying') {
    return {
      cameraBottom: from.top - cameraBelow,
      player: framePosition(jump, elapsed),
      platforms: jump.platforms.map(platform => ({ platform, opacity: 1 })),
    }
  }
  const ratio = easeOut((elapsed - jump.durationMillis) / jump.settleMillis)
  const before = from.top - cameraBelow
  const after = game.platforms[0].top - cameraBelow
  return {
    cameraBottom: before + (after - before) * ratio,
    player: jump.frames[jump.frames.length - 1],
    platforms: [
      { platform: from, opacity: 1 - ratio },
      { platform: landed, opacity: 1 },
      { platform: game.platforms[1], opacity: ratio },
    ],
  }
}

// HUD(높이·차례·안착 횟수)와 결과에 쓸 값입니다. 서버 상태는 점프 결과가 이미 반영된 값이므로,
// 캐릭터가 날아가는 동안에는 점프 직전 값(높이 -1, 뛴 사람의 차례)을 보여 주고 결과는 착지 순간에 공개합니다.
export interface JumpTowerHud {
  height: number
  currentPlayerId: string | null
  // [1P, 2P] 순서의 안착 횟수입니다.
  landings: number[]
  // 판이 끝났다면 결과를 보여 줘도 되는지입니다. 날아가는 동안에는 false입니다.
  revealed: boolean
  // 점프 재생(비행·카메라 이동)이 끝나지 않아 다음 점프를 받을 수 없는 동안 true입니다.
  busy: boolean
}

export function jumpTowerHud(game: JumpTowerState, elapsed: number | null): JumpTowerHud {
  const jump = game.lastJump
  const phase = jumpPhase(jump, elapsed)
  const landings = game.climbers.map(climber => climber.landings)
  if (!jump || phase !== 'flying') {
    return {
      height: game.height,
      currentPlayerId: game.currentPlayerId,
      landings,
      revealed: true,
      busy: phase === 'settling',
    }
  }
  const landedNext = jump.outcome === 'next'
  return {
    height: landedNext ? game.height - 1 : game.height,
    currentPlayerId: jump.playerId,
    landings: game.climbers.map((climber, index) =>
      landedNext && climber.playerId === jump.playerId ? landings[index] - 1 : landings[index],
    ),
    revealed: false,
    busy: true,
  }
}

// 안착 뒤 잠시 보여 줄 짧은 안내입니다. 재생 중인 점프가 가시 단계를 열었거나 발판을 좁혔을 때만 나옵니다.
export function jumpTowerNotices(jump: JumpTowerJump | null, elapsed: number | null): string[] {
  if (
    !jump ||
    elapsed === null ||
    elapsed < jump.durationMillis ||
    elapsed >= jump.durationMillis + NOTICE_MILLIS
  ) {
    return []
  }
  const notices: string[] = []
  if (jump.spikesBegan) {
    notices.push('가시 등장!')
  }
  if (jump.narrowed) {
    notices.push('발판이 좁아졌어요')
  }
  return notices
}

// 누른 시간을 0~1 힘 비율로 바꿉니다. 화면 게이지 표시용이며 실제 힘은 서버가 다시 보정해 계산합니다.
export function chargeRatio(heldMillis: number, maxChargeMillis: number) {
  if (!Number.isFinite(heldMillis) || heldMillis <= 0) {
    return 0
  }
  return Math.min(1, heldMillis / maxChargeMillis)
}

// 게임 화면의 왼쪽 절반을 누르면 왼쪽, 오른쪽 절반을 누르면 오른쪽으로 뜁니다.
export function directionFromPointer(clientX: number, left: number, width: number): JumpDirection {
  return clientX < left + width / 2 ? 'LEFT' : 'RIGHT'
}

// 키보드는 ←/→ 방향키로 뜁니다. 다른 키는 null입니다.
export function directionFromKey(key: string): JumpDirection | null {
  if (key === 'ArrowLeft') {
    return 'LEFT'
  }
  return key === 'ArrowRight' ? 'RIGHT' : null
}

// [1P, 2P] 중 index번째 사람의 존(가로 범위)입니다. 서버(JumpTowerCourse.zoneLeft/zoneRight)와 같은 규칙으로,
// 화면을 반으로 나눠 왼쪽 절반이 1P 존, 오른쪽 절반이 2P 존입니다. 각자가 올라갈 발판은 자기 존 안에만 생깁니다.
export function zoneBounds(index: number, world: Pick<JumpTowerWorld, 'width'>) {
  const middle = world.width / 2
  return index === 0 ? { left: 0, right: middle } : { left: middle, right: world.width }
}

// 서버 y(위로 증가)를 SVG y(아래로 증가)로 바꿉니다. 화면 아래 끝(cameraBottom)이 SVG의 viewHeight입니다.
export const screenY = (y: number, cameraBottom: number, world: JumpTowerWorld) =>
  world.viewHeight - (y - cameraBottom)

// 발판 위 가시를 톱니 모양 SVG 경로로 만듭니다. 가시 한 개의 너비는 약 0.5(플레이어 너비의 절반)입니다.
export function spikePath(
  platform: JumpTowerPlatform,
  cameraBottom: number,
  world: JumpTowerWorld,
): string | null {
  if (platform.spikeSide === null || platform.spikeWidth <= 0) {
    return null
  }
  const start =
    platform.spikeSide === 'RIGHT'
      ? platform.left + platform.width - platform.spikeWidth
      : platform.left
  const count = Math.max(1, Math.round(platform.spikeWidth / 0.5))
  const tooth = platform.spikeWidth / count
  const base = screenY(platform.top, cameraBottom, world)
  const tip = screenY(platform.top + world.spikeHeight, cameraBottom, world)
  const round = (value: number) => Math.round(value * 1000) / 1000
  let path = `M${round(start)} ${round(base)}`
  for (let index = 0; index < count; index++) {
    const left = start + tooth * index
    path += `L${round(left + tooth / 2)} ${round(tip)}L${round(left + tooth)} ${round(base)}`
  }
  return `${path}Z`
}

// 참가자 이름에 "님"·"(나)"를 붙이는 방식을 한곳에 둡니다.
type NameOf = (playerId: string) => string

// 판이 끝났을 때의 결과 제목과 설명입니다. 기권 안내는 공통 ForfeitNotice가 따로 보여 줍니다.
export function jumpTowerResult(game: JumpTowerState, myPlayerId: string, nameOf: NameOf) {
  if (!game.finished || game.winnerPlayerId === null) {
    return null
  }
  const loser = game.climbers.find(climber => climber.playerId !== game.winnerPlayerId)!.playerId
  const loserSubject = loser === myPlayerId ? '내가' : `${nameOf(loser)}님이`
  const reason =
    game.endReason === 'spike'
      ? `${loserSubject} 가시에 닿았어요.`
      : game.endReason === 'fall'
        ? `${loserSubject} 떨어졌어요.`
        : null
  return {
    title:
      game.winnerPlayerId === myPlayerId
        ? '내가 이겼어요!'
        : `${nameOf(game.winnerPlayerId)}님이 이겼어요!`,
    reason,
    height: `최종 높이 ${game.height}`,
  }
}
