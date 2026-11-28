import type { PongState } from './types.ts'

const inRange = (value: unknown, min: number, max: number): value is number =>
  typeof value === 'number' && Number.isFinite(value) && value >= min && value <= max

// 소켓/복구 저장소의 손상된 좌표나 다른 참가자의 상태를 화면에 적용하지 않습니다.
// 물리나 승패를 새로 계산하지 않고 서버 응답의 구조와 범위만 확인합니다.
export function isPongState(value: unknown, playerIds: Set<string>): value is PongState {
  if (!value || typeof value !== 'object') {
    return false
  }
  const game = value as Partial<PongState>
  if (
    !inRange(game.width, 1, 10000) ||
    !inRange(game.height, 1, 10000) ||
    !inRange(game.paddleWidth, 1, game.width / 2) ||
    !inRange(game.paddleHeight, 1, game.height / 4) ||
    !inRange(game.ballRadius, 1, Math.min(game.width, game.height) / 4) ||
    !Number.isSafeInteger(game.winningScore) ||
    !inRange(game.winningScore, 1, 100) ||
    !inRange(game.speed, 1, 10000) ||
    !Number.isInteger(game.serveRemainingMillis) ||
    !inRange(game.serveRemainingMillis, 0, 10000) ||
    typeof game.paused !== 'boolean' ||
    typeof game.finished !== 'boolean' ||
    !playerIds.has(game.servingPlayerId!) ||
    !game.ball ||
    !inRange(game.ball.x, game.ballRadius - 0.001, game.width - game.ballRadius + 0.001) ||
    !inRange(game.ball.y, -game.ballRadius - 0.001, game.height + game.ballRadius + 0.001) ||
    !Array.isArray(game.paddles) ||
    game.paddles.length !== 2 ||
    new Set(game.paddles.map(paddle => paddle?.playerId)).size !== 2
  ) {
    return false
  }
  if (
    !game.paddles.every(
      paddle =>
        paddle &&
        playerIds.has(paddle.playerId) &&
        inRange(paddle.x, game.paddleWidth! / 2, game.width! - game.paddleWidth! / 2) &&
        inRange(paddle.y, game.paddleHeight! / 2, game.height! - game.paddleHeight! / 2) &&
        Number.isInteger(paddle.score) &&
        inRange(paddle.score, 0, game.winningScore!),
    )
  ) {
    return false
  }
  if (!(game.paddles[0].y > game.height / 2 && game.paddles[1].y < game.height / 2)) {
    return false
  }
  return game.finished
    ? playerIds.has(game.winnerPlayerId!) &&
        game.paddles.some(
          paddle => paddle.playerId === game.winnerPlayerId && paddle.score === game.winningScore,
        )
    : game.winnerPlayerId === null &&
        game.paddles.every(paddle => paddle.score < game.winningScore!)
}

// 세로축만 뒤집어 양쪽 모두 내 패들이 아래에 보이고, 마우스의 좌우 방향은 그대로 유지합니다.
export function pongView(game: PongState, playerId: string) {
  const me = game.paddles.find(paddle => paddle.playerId === playerId)!
  const opponent = game.paddles.find(paddle => paddle.playerId !== playerId)!
  const y = (value: number) => (me.y > game.height / 2 ? value : game.height - value)
  return {
    me: { ...me, y: y(me.y) },
    opponent: { ...opponent, y: y(opponent.y) },
    ball: { ...game.ball, y: y(game.ball.y) },
  }
}

export function pointerTarget(
  clientX: number,
  left: number,
  screenWidth: number,
  courtWidth: number,
) {
  return Math.max(0, Math.min(courtWidth, ((clientX - left) / screenWidth) * courtWidth))
}
