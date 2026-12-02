import { useRef, type PointerEvent } from 'react'
import type { SnakeDirection, SnakePlayer, SnakeState } from '../types'
import { countdownSeconds, swipeDirection } from '../model'
import styles from '../SnakeGame.module.scss'

interface SnakeBoardProps {
  game: SnakeState
  playerId: string
  enabled: boolean
  onTurn: (direction: SnakeDirection) => void
}

// 판 표시와 스와이프 입력을 연결합니다. 이동·충돌·먹이 판정은 이 컴포넌트가 맡지 않습니다.
// 뱀은 칸 단위로 150ms마다 한 번 움직이므로, 퐁과 달리 사이 위치를 이어 그리지 않고 받은 상태를 그대로 그립니다.
export function SnakeBoard({ game, playerId, enabled, onTurn }: SnakeBoardProps) {
  // 스와이프를 시작한 손가락과 위치입니다. 한 번 방향을 정하면 그 자리에서 다시 재기 시작해
  // 손가락을 떼지 않고 ㄱ자로 그어도 두 번 꺾을 수 있습니다.
  const swipe = useRef<{ pointerId: number; x: number; y: number } | null>(null)
  const seconds = countdownSeconds(game)

  function startSwipe(event: PointerEvent<SVGSVGElement>) {
    if (!enabled || event.pointerType === 'mouse' || swipe.current) {
      return
    }
    swipe.current = { pointerId: event.pointerId, x: event.clientX, y: event.clientY }
    event.currentTarget.setPointerCapture(event.pointerId)
  }
  function moveSwipe(event: PointerEvent<SVGSVGElement>) {
    const start = swipe.current
    if (!enabled || !start || start.pointerId !== event.pointerId) {
      return
    }
    const direction = swipeDirection(event.clientX - start.x, event.clientY - start.y)
    if (direction) {
      onTurn(direction)
      swipe.current = { ...start, x: event.clientX, y: event.clientY }
    }
  }
  function endSwipe(event: PointerEvent<SVGSVGElement>) {
    if (swipe.current?.pointerId !== event.pointerId) {
      return
    }
    swipe.current = null
    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId)
    }
  }

  // 몸통 한 칸을 그립니다. 머리는 조금 크게 그려 진행 방향을 알아보기 쉽게 합니다.
  function renderSnake(snake: SnakePlayer, mine: boolean) {
    const owner = mine ? 'my' : 'opponent'
    return (
      <g
        key={snake.playerId}
        className={`${mine ? styles.mine : styles.opponent} ${snake.alive ? '' : styles.crashed}`}
        data-testid={`${owner}-snake`}
      >
        {snake.body.map((cell, index) =>
          index === 0 ? (
            <rect
              key="head"
              data-testid={`${owner}-snake-head`}
              x={cell.x + 0.04}
              y={cell.y + 0.04}
              width={0.92}
              height={0.92}
              rx={0.3}
              className={styles.head}
            />
          ) : (
            <rect
              key={index}
              x={cell.x + 0.12}
              y={cell.y + 0.12}
              width={0.76}
              height={0.76}
              rx={0.22}
            />
          ),
        )}
      </g>
    )
  }

  // 내 뱀을 나중에 그려, 두 뱀이 맞닿는 칸에서 내 뱀이 위에 보이게 합니다.
  const mine = game.snakes.find(snake => snake.playerId === playerId)!
  const opponent = game.snakes.find(snake => snake.playerId !== playerId)!

  return (
    <div className={styles.boardWrap}>
      <svg
        className={styles.board}
        viewBox={`0 0 ${game.width} ${game.height}`}
        style={{ aspectRatio: `${game.width} / ${game.height}` }}
        role="group"
        aria-label="뱀 경기장"
        aria-describedby="snake-controls"
        onPointerDown={startSwipe}
        onPointerMove={moveSwipe}
        onPointerUp={endSwipe}
        onPointerCancel={endSwipe}
        onLostPointerCapture={endSwipe}
      >
        {/* 칸을 구분하는 옅은 격자입니다. 한 칸이 SVG 좌표 1입니다. */}
        <defs>
          <pattern id="snake-grid" width="1" height="1" patternUnits="userSpaceOnUse">
            <path d="M1 0H0V1" className={styles.grid} />
          </pattern>
        </defs>
        <rect width={game.width} height={game.height} fill="url(#snake-grid)" />
        {game.foods.map(food => (
          <circle
            key={`${food.x}:${food.y}`}
            data-testid="snake-food"
            cx={food.x + 0.5}
            cy={food.y + 0.5}
            r={0.32}
            className={styles.food}
          />
        ))}
        {renderSnake(opponent, false)}
        {renderSnake(mine, true)}
      </svg>
      {/* 카운트다운은 판 위에 크게 겹쳐 보여 줍니다. 스크린리더는 위쪽 안내 문장으로 같은 내용을 듣습니다. */}
      {seconds > 0 && !game.paused && !game.finished && (
        <span className={styles.countdown} aria-hidden="true">
          {seconds}
        </span>
      )}
    </div>
  )
}
