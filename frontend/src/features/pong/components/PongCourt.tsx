import { useEffect, useRef, type PointerEvent } from 'react'
import type { PongState } from '../types'
import { pointerTarget, pongView } from '../model'
import styles from '../PongGame.module.scss'

interface PongCourtProps {
  game: PongState
  playerId: string
  enabled: boolean
  onMove: (x: number) => void
}

// 경기장 좌표와 브라우저 입력만 연결합니다. 전송·점수·충돌 판정은 이 컴포넌트가 맡지 않습니다.
export function PongCourt({ game, playerId, enabled, onMove: move }: PongCourtProps) {
  const { me, opponent, ball } = pongView(game, playerId)
  const court = useRef<SVGSVGElement>(null)
  const touch = useRef<number | null>(null)

  useEffect(() => {
    touch.current = null
    if (!enabled) {
      return
    }
    // PC는 클릭이나 드래그 없이 화면 안의 마우스 가로 움직임을 따라갑니다.
    const followMouse = (event: globalThis.PointerEvent) => {
      if (event.pointerType !== 'mouse' || !court.current) {
        return
      }
      const bounds = court.current.getBoundingClientRect()
      move(pointerTarget(event.clientX, bounds.left, bounds.width, game.width))
    }
    window.addEventListener('pointermove', followMouse)
    return () => window.removeEventListener('pointermove', followMouse)
  }, [enabled, game.width, move])

  function moveTouch(event: PointerEvent<SVGSVGElement>) {
    const bounds = event.currentTarget.getBoundingClientRect()
    move(pointerTarget(event.clientX, bounds.left, bounds.width, game.width))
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
          move(Math.max(0, Math.min(game.width, me.x + (event.key === 'ArrowLeft' ? -80 : 80))))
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
        data-testid="opponent-paddle"
        x={opponent.x - game.paddleWidth / 2}
        y={opponent.y - game.paddleHeight / 2}
        width={game.paddleWidth}
        height={game.paddleHeight}
        className={styles.opponent}
      />
      <rect
        data-testid="my-paddle"
        x={me.x - game.paddleWidth / 2}
        y={me.y - game.paddleHeight / 2}
        width={game.paddleWidth}
        height={game.paddleHeight}
        className={styles.mine}
      />
      <circle
        data-testid="pong-ball"
        cx={ball.x}
        cy={ball.y}
        r={game.ballRadius}
        className={styles.ball}
      />
    </svg>
  )
}
