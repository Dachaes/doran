import type {
  StackTowerBlock,
  StackTowerDrop,
  StackTowerMoving,
  StackTowerState,
  StackTowerWorld,
} from './types.ts'
import { isCount, isDate, isNumber, isPositive } from '../room/model/validation.ts'

// 스택 타워 화면에서 쓰는 순수 함수 모음입니다. 잘림·완벽·승패 판정은 백엔드가 하고,
// 여기서는 서버가 보낸 상태의 형태를 검사하고, 움직이는 층의 위치를 서버와 같은 식으로 그리고,
// 떨어뜨린 뒤 장면(카메라 이동, 잘려 떨어지는 조각)의 값을 고릅니다.

// 서버가 응답에 담는 위쪽 층 수입니다(StackTowerMatch.TOWER_WINDOW).
export const TOWER_WINDOW = 12
// 떨어뜨린 뒤 장면을 재생하는 시간입니다. 서버의 SETTLE_MILLIS(900)보다 짧아 다음 층이 움직이기 전에 끝납니다.
export const PLAYBACK_MILLIS = 850
// 장면 좌표입니다. 맨 위 층 윗면이 놓이는 높이와 장면 전체 높이이며, 가로는 서버 무대 너비를 그대로 씁니다.
export const STAGE_HEIGHT = 130
export const TOP_Y = 62
// 잘린 조각이 떨어지는 가속도(논리 길이/초²)입니다.
const GRAVITY = 260

const OUTCOMES: readonly unknown[] = ['perfect', 'cut', 'miss']
// 서버 좌표의 소수 오차를 허용하는 범위입니다.
const EPSILON = 1e-6

function isWorld(value: unknown): value is StackTowerWorld {
  if (!value || typeof value !== 'object') {
    return false
  }
  const world = value as Partial<StackTowerWorld>
  return [world.width, world.layerHeight, world.startWidth, world.perfectTolerance].every(
    isPositive,
  )
}

// 층은 무대 안에 있어야 합니다.
function isBlock(value: unknown, world: StackTowerWorld): value is StackTowerBlock {
  if (!value || typeof value !== 'object') {
    return false
  }
  const block = value as Partial<StackTowerBlock>
  return (
    isCount(block.level) &&
    isNumber(block.left) &&
    isPositive(block.width) &&
    block.left >= -EPSILON &&
    block.left + block.width <= world.width + EPSILON &&
    (block.playerId === null || typeof block.playerId === 'string')
  )
}

function isMoving(value: unknown, world: StackTowerWorld): value is StackTowerMoving {
  if (!value || typeof value !== 'object') {
    return false
  }
  const moving = value as Partial<StackTowerMoving>
  return (
    isCount(moving.level) &&
    isPositive(moving.width) &&
    moving.width <= world.width &&
    isNumber(moving.minLeft) &&
    isNumber(moving.maxLeft) &&
    moving.minLeft <= moving.maxLeft &&
    Number.isInteger(moving.sweepMillis) &&
    isPositive(moving.sweepMillis) &&
    typeof moving.startFromMax === 'boolean' &&
    (moving.startsAt === null || isDate(moving.startsAt))
  )
}

function isDrop(value: unknown, playerIds: Set<string>): value is StackTowerDrop {
  if (!value || typeof value !== 'object') {
    return false
  }
  const drop = value as Partial<StackTowerDrop>
  return (
    isCount(drop.number) &&
    typeof drop.playerId === 'string' &&
    playerIds.has(drop.playerId) &&
    OUTCOMES.includes(drop.outcome) &&
    isCount(drop.level) &&
    isNumber(drop.droppedLeft) &&
    isPositive(drop.droppedWidth) &&
    isNumber(drop.placedLeft) &&
    isNumber(drop.placedWidth) &&
    drop.placedWidth >= 0 &&
    isNumber(drop.cutLeft) &&
    isNumber(drop.cutWidth) &&
    drop.cutWidth >= 0 &&
    // 완벽은 잘린 조각이 없고, 못 걸치면 층 전체가 떨어지며 쌓인 너비가 0입니다.
    (drop.outcome !== 'perfect' || drop.cutWidth === 0) &&
    (drop.outcome === 'miss') === (drop.placedWidth === 0)
  )
}

// 서버·복구 저장소에서 받은 스택 타워 상태의 형태만 검사합니다. 판정은 서버가 합니다.
// forfeitPlayerId가 있으면 기권으로 끝난 판입니다. 마지막 떨어뜨리기와 관계없이 기권하지 않은 사람이 이깁니다.
export function isStackTowerState(
  value: unknown,
  playerIds: Set<string>,
  forfeitPlayerId: string | null = null,
): value is StackTowerState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<StackTowerState>
  if (
    !isWorld(game.world) ||
    !isCount(game.height) ||
    !Array.isArray(game.tower) ||
    game.tower.length !== Math.min(TOWER_WINDOW, game.height + 1) ||
    !game.tower.every(block => isBlock(block, game.world!)) ||
    !isCount(game.combo) ||
    !isCount(game.dropCount) ||
    typeof game.finished !== 'boolean' ||
    !Array.isArray(game.builders) ||
    game.builders.length !== 2
  ) {
    return false
  }
  // 층 번호는 1씩 늘며 맨 위 층 번호가 쌓은 층 수입니다.
  const top = game.tower[game.tower.length - 1]
  if (
    top.level !== game.height ||
    !game.tower.every((block, i) => block.level === top.level - (game.tower!.length - 1 - i))
  ) {
    return false
  }
  // 1P·2P는 이 방의 서로 다른 참가자이고, 두 사람이 쌓은 층을 더하면 높이입니다.
  const builderIds = new Set(game.builders.map(builder => builder?.playerId))
  if (
    builderIds.size !== 2 ||
    !game.builders.every(
      builder =>
        builder &&
        playerIds.has(builder.playerId) &&
        isCount(builder.placed) &&
        isCount(builder.perfects) &&
        builder.perfects <= builder.placed,
    ) ||
    game.builders[0].placed + game.builders[1].placed !== game.height
  ) {
    return false
  }
  const ids = builderIds as Set<string>
  // 첫 떨어뜨리기 전에는 마지막 결과가 없고, 그 뒤로는 마지막 결과 번호가 횟수와 같습니다.
  if (
    game.lastDrop === null
      ? game.dropCount !== 0
      : !isDrop(game.lastDrop, ids) || game.lastDrop.number !== game.dropCount
  ) {
    return false
  }
  if (!game.finished) {
    return (
      typeof game.currentPlayerId === 'string' &&
      ids.has(game.currentPlayerId) &&
      isMoving(game.moving, game.world) &&
      game.moving.level === game.height + 1 &&
      Math.abs(game.moving.width - top.width) < EPSILON &&
      game.winnerPlayerId === null &&
      game.endReason === null
    )
  }
  if (
    game.currentPlayerId !== null ||
    game.moving !== null ||
    typeof game.winnerPlayerId !== 'string' ||
    !ids.has(game.winnerPlayerId)
  ) {
    return false
  }
  if (forfeitPlayerId !== null) {
    return game.endReason === 'forfeit' && game.winnerPlayerId !== forfeitPlayerId
  }
  // 기권이 아니면 마지막 떨어뜨리기가 못 걸쳐 끝났습니다. 떨어뜨린 사람이 집니다.
  return (
    game.endReason === 'miss' &&
    game.lastDrop?.outcome === 'miss' &&
    game.lastDrop.playerId !== game.winnerPlayerId
  )
}

// 움직이는 층의 왼쪽 끝 위치입니다. 서버 StackTowerMatch.leftAt과 같은 식입니다.
//   phase = (경과ms ÷ sweepMillis + (startFromMax ? 1 : 0)) mod 2
//   frac  = phase ≤ 1 ? phase : 2 − phase   (0→1→0 삼각파)
//   left  = minLeft + frac × (maxLeft − minLeft)
// serverNow는 서버 기준 시각(밀리초)입니다. 출발 시각 전이나 아직 정해지지 않았을 때는 출발 가장자리에 멈춥니다.
export function movingLeft(moving: StackTowerMoving, serverNow: number) {
  const elapsed =
    moving.startsAt === null ? 0 : Math.max(0, serverNow - Date.parse(moving.startsAt))
  const phase = (elapsed / moving.sweepMillis + (moving.startFromMax ? 1 : 0)) % 2
  const fraction = phase <= 1 ? phase : 2 - phase
  return moving.minLeft + fraction * (moving.maxLeft - moving.minLeft)
}

// 떨어뜨리기를 누른 뒤 서버 결과를 기다리는 동안의 기록입니다.
// dropCount는 누를 때 화면이 본 떨어뜨린 횟수, pressedAt은 누른 순간의 서버 기준 시각(밀리초)입니다.
export interface HeldDrop {
  dropCount: number
  pressedAt: number
}

// 움직이는 층을 그릴 서버 기준 시각입니다.
// 누른 뒤 결과가 아직 오지 않았으면(떨어뜨린 횟수가 그대로면) 누른 시각을 돌려줘 층이 누른 자리에 멈춰 보이게 합니다.
// 이렇게 하지 않으면 요청이 오가는 동안 층이 계속 움직이다가 결과가 온 뒤 누른 자리로 되돌아가 늦게 반응하는 것처럼 보입니다.
// 화면 표현만 바꿀 뿐 판정은 서버가 같은 누른 시각으로 합니다. 결과가 오면(횟수가 바뀌면) 다시 지금 시각으로 그립니다.
export const blockDrawTime = (held: HeldDrop | null, dropCount: number, serverNow: number) =>
  held !== null && held.dropCount === dropCount ? held.pressedAt : serverNow

// 층이 움직이는 중이라 지금 떨어뜨릴 수 있는지입니다. 서버도 같은 조건을 다시 확인합니다.
export const isMovingNow = (moving: StackTowerMoving | null, serverNow: number) =>
  moving !== null && moving.startsAt !== null && serverNow >= Date.parse(moving.startsAt)

// 화면 주사율마다 시계를 돌려 다시 그려야 하는지입니다. 시계는 움직이는 층의 위치를 그릴 때만 필요합니다.
// - 끝난 판은 서버가 움직이는 층을 비우므로(moving=null) 결과 화면에서는 시계를 멈춥니다.
// - 진행 중에 방이 닫히면 움직이는 층이 남아 있어도 판이 더 진행되지 않으므로 그 자리에 멈춥니다.
// 떨어뜨린 뒤 장면은 재생 훅(usePlayback)이 스스로 매 프레임 다시 그리므로 여기서 따지지 않습니다.
export const needsFrameClock = (moving: StackTowerMoving | null, closed: boolean) =>
  moving !== null && !closed

// 층 번호가 level인 층의 윗면 높이(장면 y)입니다. 맨 위 층 윗면이 TOP_Y이고 아래로 갈수록 커집니다.
export const layerY = (level: number, topLevel: number, world: StackTowerWorld) =>
  TOP_Y + (topLevel - level) * world.layerHeight

const ease = (t: number) => 1 - (1 - t) * (1 - t)
const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, value))

// 떨어뜨린 직후 카메라가 한 층만큼 내려오는 진행도(0~1)입니다. 재생이 없거나 끝났으면 1입니다.
// 처음 250ms는 층이 자리 잡는 모습을 보여 주고 그 뒤 500ms 동안 부드럽게 내려옵니다.
export function cameraProgress(drop: StackTowerDrop | null, elapsed: number | null) {
  if (elapsed === null || drop === null || drop.outcome === 'miss') {
    return 1
  }
  return ease(clamp((elapsed - 250) / 500, 0, 1))
}

// 장면 전체를 위로 올려 둘 거리입니다. 진행도 0에서 한 층, 1에서 0입니다.
export const cameraShift = (world: StackTowerWorld, progress: number) =>
  -world.layerHeight * (1 - progress)

export interface FallingPiece {
  left: number
  width: number
  // 떨어지기 시작한 자리에서 내려간 거리와 기울기(도), 투명도입니다.
  dy: number
  rotate: number
  opacity: number
}

// 잘려 떨어지는 조각입니다. 완벽이거나 재생이 끝났으면 null입니다.
// 처음엔 자리에서 살짝 흔들리다 중력으로 떨어지며 옆으로 기울고 점점 투명해집니다.
export function fallingPiece(
  drop: StackTowerDrop | null,
  elapsed: number | null,
): FallingPiece | null {
  if (drop === null || elapsed === null || drop.cutWidth <= 0 || elapsed >= PLAYBACK_MILLIS) {
    return null
  }
  const seconds = Math.max(0, elapsed - 80) / 1000
  const side = drop.cutLeft + drop.cutWidth / 2 < drop.placedLeft + drop.placedWidth / 2 ? -1 : 1
  return {
    left: drop.cutLeft,
    width: drop.cutWidth,
    dy: 0.5 * GRAVITY * seconds * seconds,
    rotate: side * 70 * seconds,
    opacity: clamp(1 - (elapsed - 450) / 400, 0, 1),
  }
}

// 층 색입니다. 층마다 색상을 조금씩 돌려 쌓인 모양이 보이게 합니다. 값은 화면 표현용입니다.
export const layerColor = (level: number) => `hsl(${(level * 23 + 12) % 360} 58% 72%)`
export const layerShade = (level: number) => `hsl(${(level * 23 + 12) % 360} 48% 58%)`

type NameOf = (playerId: string) => string

// 판이 끝났을 때의 결과 제목과 설명입니다. 기권 안내는 공통 ForfeitNotice가 따로 보여 줍니다.
export function stackTowerResult(game: StackTowerState, myPlayerId: string, nameOf: NameOf) {
  if (!game.finished || game.winnerPlayerId === null) {
    return null
  }
  const loser = game.builders.find(builder => builder.playerId !== game.winnerPlayerId)!.playerId
  const loserSubject = loser === myPlayerId ? '내가' : `${nameOf(loser)}님이`
  return {
    title:
      game.winnerPlayerId === myPlayerId
        ? '내가 이겼어요!'
        : `${nameOf(game.winnerPlayerId)}님이 이겼어요!`,
    reason: game.endReason === 'miss' ? `${loserSubject} 케이크를 놓쳤어요.` : null,
    height: `${game.height}층 케이크`,
  }
}

// 떨어뜨린 직후 잠깐 보여 줄 안내입니다. 재생이 끝나면 비웁니다.
export function stackTowerNotice(
  drop: StackTowerDrop | null,
  combo: number,
  elapsed: number | null,
) {
  if (drop === null || elapsed === null || elapsed >= PLAYBACK_MILLIS * 2) {
    return null
  }
  if (drop.outcome === 'perfect') {
    return combo >= 2 ? `완벽! ${combo}연속` : '완벽!'
  }
  return null
}
