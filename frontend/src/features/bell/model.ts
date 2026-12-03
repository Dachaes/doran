import type { BellState } from './types.ts'

const isDate = (value: unknown): value is string =>
  typeof value === 'string' && Number.isFinite(Date.parse(value))
const nonnegative = (value: unknown): value is number =>
  Number.isSafeInteger(value) && (value as number) >= 0

// HTTP와 소켓에서 받은 상태를 같은 기준으로 검사합니다. 승자는 서버가 보낸 값만 사용합니다.
// forfeitPlayerId가 있으면 기권으로 끝난 판입니다. 시작 전에도 끝날 수 있고, 종을 치지 않은 상대도 이깁니다.
export function isBellState(
  value: unknown,
  playerIds: Set<string>,
  forfeitPlayerId: string | null = null,
): value is BellState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<BellState>
  if (
    !Number.isInteger(game.targetSeconds) ||
    game.targetSeconds! < 3 ||
    game.targetSeconds! > 15 ||
    typeof game.finished !== 'boolean' ||
    !(game.startsAt === null || isDate(game.startsAt)) ||
    !(game.endsAt === null || isDate(game.endsAt)) ||
    (game.startsAt === null) !== (game.endsAt === null) ||
    (game.startsAt !== null &&
      Date.parse(game.endsAt!) - Date.parse(game.startsAt!) !== (game.targetSeconds! + 5) * 1000) ||
    !(game.pausedAt === null || isDate(game.pausedAt)) ||
    (game.pausedAt !== null && (game.startsAt === null || game.finished)) ||
    (game.finished && game.startsAt === null && forfeitPlayerId === null) ||
    !(game.winnerPlayerId === null || (game.finished && playerIds.has(game.winnerPlayerId!))) ||
    !Array.isArray(game.results) ||
    game.results.length !== playerIds.size ||
    new Set(game.results.map(result => result?.playerId)).size !== playerIds.size
  ) {
    return false
  }

  return (
    game.results.every(result => {
      if (!result || !playerIds.has(result.playerId) || typeof result.rang !== 'boolean') {
        return false
      }
      if (!game.finished || !result.rang) {
        return (
          result.elapsedMillis === null &&
          result.errorMillis === null &&
          (game.startsAt !== null || !result.rang)
        )
      }
      return (
        nonnegative(result.elapsedMillis) &&
        result.elapsedMillis < (game.targetSeconds! + 5) * 1000 &&
        result.errorMillis === Math.abs(result.elapsedMillis - game.targetSeconds! * 1000)
      )
    }) &&
    (forfeitPlayerId !== null
      ? game.finished && game.winnerPlayerId !== null && game.winnerPlayerId !== forfeitPlayerId
      : game.winnerPlayerId === null ||
        game.results.some(result => result.playerId === game.winnerPlayerId && result.rang))
  )
}

// 로컬 시계는 안내와 버튼 활성화에만 씁니다. 기록·종료·승패는 서버에서 확정합니다.
export function bellClock(game: BellState, now: number) {
  if (game.finished) {
    return { phase: 'finished', countdown: 0, active: false } as const
  }
  if (game.pausedAt) {
    return { phase: 'paused', countdown: 0, active: false } as const
  }
  if (!game.startsAt) {
    return { phase: 'waiting', countdown: 0, active: false } as const
  }
  const untilStart = Date.parse(game.startsAt) - now
  if (untilStart > 3000) {
    return { phase: 'preview', countdown: 0, active: false } as const
  }
  if (untilStart > 0) {
    return { phase: 'countdown', countdown: Math.ceil(untilStart / 1000), active: false } as const
  }
  if (now >= Date.parse(game.endsAt!)) {
    return { phase: 'ending', countdown: 0, active: false } as const
  }
  return { phase: untilStart > -800 ? 'start' : 'playing', countdown: 0, active: true } as const
}

export const secondsLabel = (millis: number) => `${(millis / 1000).toFixed(3)}초`
