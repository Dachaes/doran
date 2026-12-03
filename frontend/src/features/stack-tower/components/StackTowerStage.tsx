import type { CSSProperties } from 'react'
import {
  STAGE_HEIGHT,
  TOP_Y,
  cameraProgress,
  cameraShift,
  fallingPiece,
  layerColor,
  layerShade,
  layerY,
  movingLeft,
} from '../model'
import type { StackTowerState } from '../types'
import styles from '../StackTowerGame.module.scss'

interface Props {
  game: StackTowerState
  // 서버 기준 현재 시각(밀리초)입니다. 움직이는 층의 위치를 서버와 같은 식으로 계산하는 데 씁니다.
  serverNow: number
  // 떨어뜨리기 장면의 재생 시간(밀리초)입니다. 재생할 장면이 없으면 null입니다.
  elapsed: number | null
  // 참가자 ID → 1P/2P 표시입니다.
  labelOf: (playerId: string) => string
  enabled: boolean
  onDrop: () => void
}

// 케이크 장면입니다. 가로는 서버 무대 너비(world.width)를 그대로 쓰고, 맨 위 층의 윗면을 항상 같은 높이(TOP_Y)에 둡니다.
// 층이 쌓이면 카메라가 한 층씩 내려와 탑이 아무리 높아져도 맨 위가 화면 안에 머뭅니다.
export function StackTowerStage({ game, serverNow, elapsed, labelOf, enabled, onDrop }: Props) {
  const { world, tower } = game
  const topLevel = tower[tower.length - 1].level
  const drop = game.lastDrop
  // 재생 중에는 떨어뜨린 층이 막 자리 잡은 높이에서 시작해 카메라가 내려옵니다.
  const shift = cameraShift(world, cameraProgress(drop, elapsed))
  const piece = fallingPiece(drop, elapsed)
  // 못 걸친 층은 쌓이지 않으므로 떨어뜨린 높이(맨 위 층 위)를 기준으로 떨어집니다.
  const pieceLevel = drop?.outcome === 'miss' ? topLevel + 1 : topLevel
  const moving = game.moving
  const movingX = moving ? movingLeft(moving, serverNow) : 0
  const ready =
    moving !== null && moving.startsAt !== null && serverNow >= Date.parse(moving.startsAt)
  const base = tower[0].level === 0 ? tower[0] : null

  function handleKey(event: React.KeyboardEvent) {
    if (event.key === ' ' || event.key === 'Enter') {
      event.preventDefault()
      onDrop()
    }
  }

  return (
    <svg
      className={`${styles.stage} ${enabled ? styles.active : ''}`}
      viewBox={`0 0 ${world.width} ${STAGE_HEIGHT}`}
      role="button"
      tabIndex={0}
      aria-label="화면을 누르면 움직이는 층을 떨어뜨려요"
      aria-disabled={!enabled}
      style={{ '--stage-ratio': world.width / STAGE_HEIGHT } as CSSProperties}
      onPointerDown={event => {
        event.preventDefault()
        if (enabled) {
          onDrop()
        }
      }}
      onKeyDown={handleKey}
    >
      <g transform={`translate(0 ${shift})`}>
        {/* 받침이 화면에 보일 때만 접시를 그립니다. 탑이 높아지면 받침은 화면 아래로 사라집니다. */}
        {base && (
          <rect
            className={styles.plate}
            x={0}
            y={layerY(0, topLevel, world) + world.layerHeight}
            width={world.width}
            height={STAGE_HEIGHT}
          />
        )}
        {tower.map(block => {
          const y = layerY(block.level, topLevel, world)
          return (
            <g key={block.level}>
              <rect
                x={block.left}
                y={y}
                width={block.width}
                height={world.layerHeight}
                rx={0.8}
                fill={layerShade(block.level)}
              />
              {/* 윗면의 크림 띠로 층이 구분되어 보이게 합니다. */}
              <rect
                x={block.left}
                y={y}
                width={block.width}
                height={world.layerHeight - 1.4}
                rx={0.8}
                fill={layerColor(block.level)}
              />
              {block.playerId && block.width >= 8 && (
                <text
                  className={styles.layerLabel}
                  x={block.left + block.width / 2}
                  y={y + world.layerHeight / 2 + 0.4}
                >
                  {labelOf(block.playerId)}
                </text>
              )}
            </g>
          )
        })}
        {/* 잘려 떨어지는 조각입니다. 같은 층에서 시작해 기울며 떨어지고 투명해집니다. */}
        {piece && (
          <g
            opacity={piece.opacity}
            transform={`translate(0 ${piece.dy}) rotate(${piece.rotate} ${piece.left + piece.width / 2} ${layerY(pieceLevel, topLevel, world) + world.layerHeight / 2})`}
          >
            <rect
              x={piece.left}
              y={layerY(pieceLevel, topLevel, world)}
              width={piece.width}
              height={world.layerHeight}
              rx={0.8}
              fill={layerShade(pieceLevel)}
            />
            <rect
              x={piece.left}
              y={layerY(pieceLevel, topLevel, world)}
              width={piece.width}
              height={world.layerHeight - 1.4}
              rx={0.8}
              fill={layerColor(pieceLevel)}
            />
          </g>
        )}
      </g>
      {/* 움직이는 층은 카메라 이동과 상관없이 맨 위 층 바로 위에 그립니다. 출발 전에는 반투명으로 멈춰 있습니다. */}
      {moving && (
        <rect
          x={movingX}
          y={TOP_Y - world.layerHeight}
          width={moving.width}
          height={world.layerHeight}
          rx={0.8}
          fill={layerColor(moving.level)}
          stroke={layerShade(moving.level)}
          strokeWidth={0.6}
          opacity={ready ? 1 : 0.55}
        />
      )}
    </svg>
  )
}
