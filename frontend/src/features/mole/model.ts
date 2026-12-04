import type { MoleScore, MoleState, MoleTarget } from './types.ts'
import { isCount, isDate } from '../room/model/validation.ts'

// 서버 MoleMatch와 같은 규칙 값입니다. 서버 값을 바꾸면 여기도 함께 바꿔야 상태 검증을 통과합니다.
// 구멍 수(MoleMatch.HOLE_COUNT)와 한 판의 길이(MoleMatch.GAME_SECONDS)입니다.
export const HOLE_COUNT = 16
export const GAME_SECONDS = 30

// 두더지 ID, 위치, 시각, 득점자가 유효한지 확인합니다. null은 정상적인 빈 구멍입니다.
function isValidTarget(target: MoleTarget | null, hole: number, playerIds: Set<string>) {
  if (target === null) {
    return true
  }
  return (
    !!target &&
    Number.isSafeInteger(target.id) &&
    target.id > 0 &&
    target.hole === hole &&
    isDate(target.appearedAt) &&
    isDate(target.expiresAt) &&
    (target.claimedBy === null || playerIds.has(target.claimedBy)) &&
    isCount(target.points)
  )
}

// 점수는 음수가 될 수 없고, 현재 콤보 ≤ 최고 콤보 ≤ 성공 횟수 관계를 지켜야 합니다.
function isValidScore(score: MoleScore, playerIds: Set<string>) {
  return (
    !!score &&
    playerIds.has(score.playerId) &&
    [score.score, score.hits, score.misses, score.combo, score.bestCombo].every(isCount) &&
    score.combo <= score.bestCombo &&
    score.bestCombo <= score.hits
  )
}

// 외부 JSON은 타입 선언만으로 검증되지 않습니다. 시간, 구멍, 점수, 승자를 각각 확인한 후 화면에 적용합니다.
// forfeitPlayerId가 있으면 기권으로 끝난 판입니다. 점수와 관계없이 기권하지 않은 참가자가 승자여야 합니다.
export function isMoleState(
  value: unknown,
  playerIds: Set<string>,
  forfeitPlayerId: string | null = null,
): value is MoleState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<MoleState>
  // 승자는 진행 중이면 없고, 끝난 판이면 참가자 중 한 명이거나 무승부(null)입니다.
  // 승자 필드가 없는 예전 형식(복구 저장소의 상태)은 무승부로 잘못 보이지 않도록 거절합니다.
  if (
    !(game.winnerPlayerId === null || playerIds.has(game.winnerPlayerId!)) ||
    (!game.finished && game.winnerPlayerId !== null) ||
    (forfeitPlayerId !== null &&
      (game.winnerPlayerId === null || game.winnerPlayerId === forfeitPlayerId))
  ) {
    return false
  }
  if (
    typeof game.finished !== 'boolean' ||
    !(game.startsAt === null || isDate(game.startsAt)) ||
    !(game.endsAt === null || isDate(game.endsAt)) ||
    (game.startsAt === null) !== (game.endsAt === null) ||
    (game.startsAt !== null &&
      Date.parse(game.endsAt!) - Date.parse(game.startsAt!) !== GAME_SECONDS * 1000) ||
    !(game.pausedAt === null || isDate(game.pausedAt))
  ) {
    return false
  }

  if (
    !Array.isArray(game.holes) ||
    game.holes.length !== HOLE_COUNT ||
    !game.holes.every((target, hole) => isValidTarget(target, hole, playerIds))
  ) {
    return false
  }

  // 모든 참가자의 점수가 정확히 한 번씩 있어야 합니다. Set으로 중복 ID도 검사합니다.
  return (
    Array.isArray(game.scores) &&
    game.scores.length === playerIds.size &&
    new Set(game.scores.map(score => score?.playerId)).size === playerIds.size &&
    game.scores.every(score => isValidScore(score, playerIds))
  )
}

// 화면 표시용 시간 계산입니다. 서버의 종료 판단을 대신하지 않으며, 일시정지 시에는 시각을 고정합니다.
export function moleClock(game: MoleState, now: number) {
  const effectiveNow = game.pausedAt ? Date.parse(game.pausedAt) : now
  const countdown = game.startsAt
    ? Math.max(0, Math.ceil((Date.parse(game.startsAt) - effectiveNow) / 1000))
    : 3
  let remaining = 30
  if (game.finished) {
    remaining = 0
  } else if (game.endsAt) {
    remaining = Math.max(0, Math.min(30, (Date.parse(game.endsAt) - effectiveNow) / 1000))
  }
  return {
    countdown,
    remaining,
    active:
      game.startsAt !== null &&
      countdown === 0 &&
      remaining > 0 &&
      !game.pausedAt &&
      !game.finished,
  }
}
