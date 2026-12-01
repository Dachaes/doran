import { useEffect, useLayoutEffect, useRef, type PointerEvent } from 'react'
import type { PongState } from '../types'
import { nextServerOffset } from '../../room/model/serverClock'
import {
  clampPaddle,
  PONG_RENDER_DELAY_MS,
  pointerTarget,
  pongStateAt,
  pongView,
  pushPongFrame,
  type PongFrame,
} from '../model'
import styles from '../PongGame.module.scss'

interface PongCourtProps {
  game: PongState
  // 이 상태를 서버가 만든 시각(ISO 8601)입니다. 두 상태 사이를 이어 그릴 때 기준으로 씁니다.
  serverTime: string
  playerId: string
  enabled: boolean
  onMove: (x: number) => void
}

// 기기 시각을 밀리초 미만까지 읽습니다. Date.now()보다 촘촘해 프레임마다 위치가 고르게 바뀝니다.
const localNow = () => performance.timeOrigin + performance.now()

// 경기장 표시와 브라우저 입력을 연결합니다. 전송·점수·충돌 판정은 이 컴포넌트가 맡지 않습니다.
// 서버 상태는 약 20ms마다 오지만 화면은 주사율(60~144Hz)마다 그리므로,
// 위치는 React 렌더링 대신 requestAnimationFrame에서 SVG 속성을 직접 바꿉니다.
export function PongCourt({ game, serverTime, playerId, enabled, onMove: move }: PongCourtProps) {
  // 패들 세로 위치는 경기 중 바뀌지 않으므로 React가 그리고, 가로 위치와 공만 애니메이션에서 바꿉니다.
  const { me, opponent } = pongView(game, playerId)
  const { width, paddleWidth } = game
  const court = useRef<SVGSVGElement>(null)
  const myPaddle = useRef<SVGRectElement>(null)
  const opponentPaddle = useRef<SVGRectElement>(null)
  const ball = useRef<SVGCircleElement>(null)
  const touch = useRef<number | null>(null)
  // 받은 서버 상태와 서버 시각 차이 추정값입니다. 렌더링 사이에 유지되지만 화면을 다시 그리게 하지는 않습니다.
  const frames = useRef<PongFrame[]>([])
  const serverOffset = useRef<number | null>(null)
  // 내가 마지막으로 가리킨 패들 위치입니다. 서버 왕복을 기다리지 않고 내 패들을 바로 그립니다.
  // 충돌·득점 판정은 서버가 받은 목표로 계속 계산합니다.
  const localX = useRef<number | null>(null)
  const latest = useRef({ game, playerId })

  // 새 서버 상태가 오면 도착 시각으로 시계 차이를 보정하고 버퍼에 넣습니다.
  // 첫 그리기보다 먼저 실행되도록 레이아웃 효과를 사용합니다.
  useLayoutEffect(() => {
    latest.current = { game, playerId }
    const time = Date.parse(serverTime)
    serverOffset.current = nextServerOffset(serverOffset.current, time - localNow())
    frames.current = pushPongFrame(frames.current, { serverTime: time, game })
  }, [game, serverTime, playerId])

  // 화면 주사율마다 "지금보다 조금 전" 서버 시각의 위치를 계산해 그립니다.
  useLayoutEffect(() => {
    let frame = 0
    const draw = () => {
      const { game: current, playerId: viewer } = latest.current
      const shown =
        serverOffset.current === null || frames.current.length === 0
          ? current
          : pongStateAt(frames.current, localNow() + serverOffset.current - PONG_RENDER_DELAY_MS)
      const view = pongView(shown, viewer)
      const myX = localX.current ?? view.me.x
      // 내 서브를 기다리는 동안 공은 내 패들에 붙어 있으므로, 바로 그린 내 패들 위치를 따라가게 합니다.
      const ballX =
        shown.serveRemainingMillis > 0 &&
        shown.servingPlayerId === viewer &&
        localX.current !== null
          ? myX
          : view.ball.x
      myPaddle.current?.setAttribute('x', String(myX - current.paddleWidth / 2))
      opponentPaddle.current?.setAttribute('x', String(view.opponent.x - current.paddleWidth / 2))
      ball.current?.setAttribute('cx', String(ballX))
      ball.current?.setAttribute('cy', String(view.ball.y))
      frame = requestAnimationFrame(draw)
    }
    draw()
    return () => cancelAnimationFrame(frame)
  }, [])

  // 입력 위치를 화면에 바로 반영하고 서버에도 보냅니다. 서버와 같은 범위로 제한해 화면과 판정이 어긋나지 않게 합니다.
  function steer(x: number) {
    const target = clampPaddle(x, game)
    localX.current = target
    move(target)
  }

  useEffect(() => {
    touch.current = null
    // 입력이 막히면(연결 대기·종료) 내 패들도 서버 위치로 돌아갑니다.
    localX.current = null
    if (!enabled) {
      return
    }
    // PC는 클릭이나 드래그 없이 화면 안의 마우스 가로 움직임을 따라갑니다.
    const followMouse = (event: globalThis.PointerEvent) => {
      if (event.pointerType !== 'mouse' || !court.current) {
        return
      }
      const bounds = court.current.getBoundingClientRect()
      const target = clampPaddle(pointerTarget(event.clientX, bounds.left, bounds.width, width), {
        width,
        paddleWidth,
      })
      localX.current = target
      move(target)
    }
    window.addEventListener('pointermove', followMouse)
    return () => window.removeEventListener('pointermove', followMouse)
  }, [enabled, width, paddleWidth, move])

  function moveTouch(event: PointerEvent<SVGSVGElement>) {
    const bounds = event.currentTarget.getBoundingClientRect()
    steer(pointerTarget(event.clientX, bounds.left, bounds.width, game.width))
  }
  function endTouch(event: PointerEvent<SVGSVGElement>) {
    if (touch.current !== event.pointerId) {
      return
    }
    touch.current = null
    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId)
    }
  }
  return (
    <svg
      ref={court}
      className={styles.court}
      viewBox={`0 0 ${game.width} ${game.height}`}
      style={{ aspectRatio: `${game.width} / ${game.height}` }}
      role="group"
      aria-label="퐁 경기장"
      aria-describedby="pong-controls"
      tabIndex={0}
      onKeyDown={event => {
        if (enabled && (event.key === 'ArrowLeft' || event.key === 'ArrowRight')) {
          event.preventDefault()
          // 화면에 보이는 내 패들 위치에서 한 칸씩 움직입니다.
          steer((localX.current ?? me.x) + (event.key === 'ArrowLeft' ? -80 : 80))
        }
      }}
      onPointerDown={event => {
        if (!enabled || event.pointerType === 'mouse' || touch.current !== null) {
          return
        }
        const bounds = event.currentTarget.getBoundingClientRect()
        if (event.clientY < bounds.top + bounds.height / 2) {
          return
        }
        touch.current = event.pointerId
        event.currentTarget.setPointerCapture(event.pointerId)
        moveTouch(event)
      }}
      onPointerMove={event => {
        if (enabled && touch.current === event.pointerId) {
          moveTouch(event)
        }
      }}
      onPointerUp={endTouch}
      onPointerCancel={endTouch}
      onLostPointerCapture={endTouch}
    >
      <line
        x1="0"
        x2={game.width}
        y1={game.height / 2}
        y2={game.height / 2}
        className={styles.center}
      />
      <rect
        ref={opponentPaddle}
        data-testid="opponent-paddle"
        y={opponent.y - game.paddleHeight / 2}
        width={game.paddleWidth}
        height={game.paddleHeight}
        className={styles.opponent}
      />
      <rect
        ref={myPaddle}
        data-testid="my-paddle"
        y={me.y - game.paddleHeight / 2}
        width={game.paddleWidth}
        height={game.paddleHeight}
        className={styles.mine}
      />
      <circle ref={ball} data-testid="pong-ball" r={game.ballRadius} className={styles.ball} />
    </svg>
  )
}
