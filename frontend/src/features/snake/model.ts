import type { SnakeDirection, SnakePoint, SnakeState } from './types.ts'

export const SNAKE_DIRECTIONS: readonly SnakeDirection[] = ['UP', 'DOWN', 'LEFT', 'RIGHT']

const isInteger = (value: unknown, min: number, max: number): value is number =>
  Number.isSafeInteger(value) && (value as number) >= min && (value as number) <= max

// 판 안의 정수 칸인지 확인합니다.
const isCell = (value: unknown, width: number, height: number): value is SnakePoint =>
  !!value &&
  typeof value === 'object' &&
  isInteger((value as SnakePoint).x, 0, width - 1) &&
  isInteger((value as SnakePoint).y, 0, height - 1)

// 소켓/복구 저장소의 손상된 좌표나 다른 참가자의 상태를 화면에 적용하지 않습니다.
// 이동이나 승패를 새로 계산하지 않고 서버 응답의 구조와 범위, 결과 표시의 앞뒤만 확인합니다.
export function isSnakeState(value: unknown, playerIds: Set<string>): value is SnakeState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<SnakeState>
  if (
    !isInteger(game.width, 5, 100) ||
    !isInteger(game.height, 5, 100) ||
    !isInteger(game.tickMillis, 10, 5000) ||
    !isInteger(game.countdownRemainingMillis, 0, 60000) ||
    typeof game.paused !== 'boolean' ||
    typeof game.finished !== 'boolean' ||
    typeof game.draw !== 'boolean' ||
    !Array.isArray(game.foods) ||
    game.foods.length > game.width * game.height ||
    !Array.isArray(game.snakes) ||
    game.snakes.length !== 2 ||
    new Set(game.snakes.map(snake => snake?.playerId)).size !== 2
  ) {
    return false
  }
  const { width, height } = game
  if (!game.foods.every(food => isCell(food, width, height))) {
    return false
  }
  if (
    !game.snakes.every(
      snake =>
        snake &&
        playerIds.has(snake.playerId) &&
        Array.isArray(snake.body) &&
        snake.body.length >= 1 &&
        snake.body.length <= width * height &&
        snake.body.every(cell => isCell(cell, width, height)) &&
        SNAKE_DIRECTIONS.includes(snake.direction) &&
        typeof snake.alive === 'boolean' &&
        isInteger(snake.score, 0, width * height),
    )
  ) {
    return false
  }
  // 진행 중에는 두 뱀이 모두 살아 있고 승자가 없습니다.
  // 끝났다면 무승부(둘 다 쓰러짐)이거나, 살아남은 한 명이 승자입니다.
  if (!game.finished) {
    return game.winnerPlayerId === null && !game.draw && game.snakes.every(snake => snake.alive)
  }
  if (game.draw) {
    return game.winnerPlayerId === null && game.snakes.every(snake => !snake.alive)
  }
  return game.snakes.every(snake => snake.alive === (snake.playerId === game.winnerPlayerId))
}

// 내 뱀과 상대 뱀을 나눕니다. 판은 두 사람에게 같은 방향으로 보이므로 좌표는 바꾸지 않습니다.
export function snakeView(game: SnakeState, playerId: string) {
  return {
    me: game.snakes.find(snake => snake.playerId === playerId)!,
    opponent: game.snakes.find(snake => snake.playerId !== playerId)!,
  }
}

// 방향키와 WASD를 방향으로 바꿉니다. 한글 자판에서도 같은 자리의 키(ㅈㅁㄴㅇ)를 받습니다.
const KEY_DIRECTIONS: Record<string, SnakeDirection> = {
  ArrowUp: 'UP',
  ArrowDown: 'DOWN',
  ArrowLeft: 'LEFT',
  ArrowRight: 'RIGHT',
  w: 'UP',
  s: 'DOWN',
  a: 'LEFT',
  d: 'RIGHT',
  ㅈ: 'UP',
  ㄴ: 'DOWN',
  ㅁ: 'LEFT',
  ㅇ: 'RIGHT',
}

export function directionFromKey(key: string): SnakeDirection | null {
  // Object.hasOwn으로 'toString' 같은 기본 속성 이름을 방향으로 착각하지 않게 합니다.
  const normalized = key.length === 1 ? key.toLowerCase() : key
  return Object.hasOwn(KEY_DIRECTIONS, normalized) ? KEY_DIRECTIONS[normalized] : null
}

// 손가락이 움직인 거리로 스와이프 방향을 정합니다. 짧은 터치는 무시하고, 더 많이 움직인 축을 따릅니다.
export const SWIPE_MIN_PX = 24
export function swipeDirection(dx: number, dy: number, minDistance = SWIPE_MIN_PX) {
  if (
    !Number.isFinite(dx) ||
    !Number.isFinite(dy) ||
    Math.max(Math.abs(dx), Math.abs(dy)) < minDistance
  ) {
    return null
  }
  if (Math.abs(dx) >= Math.abs(dy)) {
    return dx > 0 ? 'RIGHT' : 'LEFT'
  }
  return dy > 0 ? 'DOWN' : 'UP'
}

// 남은 카운트다운을 초 단위로 올림합니다. 서버도 초가 바뀔 때마다 상태를 보냅니다.
export const countdownSeconds = (game: SnakeState) =>
  Math.ceil(game.countdownRemainingMillis / 1000)

// 결과 문구입니다. 무승부는 점수와 상관없이 무승부로 표시합니다.
export function snakeResult(game: SnakeState, playerId: string, opponentName: string) {
  if (!game.finished) {
    return null
  }
  if (game.draw) {
    return '동시에 부딪혀 무승부예요!'
  }
  return game.winnerPlayerId === playerId ? '내가 이겼어요!' : `${opponentName}님이 이겼어요!`
}
