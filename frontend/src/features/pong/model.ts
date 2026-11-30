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

// 서버가 상태를 만든 시각(밀리초)과 함께 보관하는 표시용 프레임입니다.
export interface PongFrame {
  serverTime: number
  game: PongState
}

// 서버는 약 20ms마다 상태를 보내지만 도착 간격은 네트워크에 따라 흔들립니다.
// 화면은 이만큼 과거 시점을 그려, 그 사이에 도착한 두 상태를 항상 이어 그릴 수 있게 합니다.
export const PONG_RENDER_DELAY_MS = 60
// 이 시간보다 벌어진 두 상태는 일시정지·재연결 등으로 끊긴 것으로 보고 잇지 않습니다.
const MAX_FRAME_GAP_MS = 250
const MAX_FRAMES = 12

// 새 서버 상태를 시간순 버퍼에 넣습니다. 시각이 뒤로 가거나 오래 끊겼다면 버퍼를 새로 시작합니다.
export function pushPongFrame(frames: PongFrame[], frame: PongFrame): PongFrame[] {
  const last = frames.at(-1)
  if (last && frame.serverTime === last.serverTime) {
    // 같은 밀리초에 만든 상태는 더 나중에 받은(최신 revision) 상태로 바꿉니다.
    return [...frames.slice(0, -1), frame]
  }
  // NaN도 이 비교가 false가 되어 버퍼를 새로 시작합니다.
  if (
    !last ||
    !(frame.serverTime > last.serverTime && frame.serverTime - last.serverTime <= MAX_FRAME_GAP_MS)
  ) {
    return [frame]
  }
  return [...frames.slice(-(MAX_FRAMES - 1)), frame]
}

// 기기 시각을 서버 시각으로 바꾸는 차이(서버 - 기기)를 추정합니다.
// 가장 빨리 도착한 상태를 기준(최댓값)으로 삼아 네트워크 지연의 흔들림을 걸러 냅니다.
// 기기나 서버 시계가 조정될 수 있으므로 상태마다 조금씩 낮춰 새 기준에 다시 맞춥니다.
export function nextServerOffset(previous: number | null, sample: number, decayMs = 0.5) {
  if (!Number.isFinite(sample)) {
    return previous
  }
  return previous === null ? sample : Math.max(sample, previous - decayMs)
}

// 주어진 서버 시각의 공·패들 위치를 앞뒤 두 상태 사이에서 계산합니다. 표시 전용이며 판정에 쓰지 않습니다.
// 점수·서브·종료 같은 다른 값은 앞 상태를 그대로 사용합니다.
export function pongStateAt(frames: PongFrame[], time: number): PongState {
  const last = frames[frames.length - 1]
  if (!(time < last.serverTime)) {
    // 가장 최근 상태보다 뒤라면 예측하지 않고 마지막 서버 상태에 멈춥니다.
    return last.game
  }
  let index = frames.length - 1
  while (index > 0 && frames[index - 1].serverTime > time) {
    index--
  }
  if (index === 0) {
    return frames[0].game
  }
  const before = frames[index - 1]
  const after = frames[index]
  const ratio = (time - before.serverTime) / (after.serverTime - before.serverTime)
  const between = (from: number, to: number) => from + (to - from) * ratio
  // 득점하면 공이 서브 위치로 순간 이동합니다. 이 구간은 잇지 않고 다음 상태 시각에 바로 바꿉니다.
  const scored = before.game.paddles.some(
    (paddle, i) => paddle.score !== after.game.paddles[i].score,
  )
  return {
    ...before.game,
    paddles: before.game.paddles.map((paddle, i) => ({
      ...paddle,
      x: between(paddle.x, after.game.paddles[i].x),
    })),
    ball: scored
      ? before.game.ball
      : {
          x: between(before.game.ball.x, after.game.ball.x),
          y: between(before.game.ball.y, after.game.ball.y),
        },
  }
}

// 서버와 같은 범위로 패들 중심을 제한합니다. 내 패들을 입력 위치에 바로 그릴 때 사용합니다.
export function clampPaddle(x: number, game: Pick<PongState, 'width' | 'paddleWidth'>) {
  return Math.max(game.paddleWidth / 2, Math.min(game.width - game.paddleWidth / 2, x))
}
