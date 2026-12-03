import { useRef } from 'react'
import { directionFromPointer, screenY, spikePath, zoneBounds, type JumpTowerScene } from '../model'
import type { JumpDirection, JumpTowerWorld } from '../types'
import styles from '../JumpTowerGame.module.scss'

interface JumpTowerStageProps {
  world: JumpTowerWorld
  scene: JumpTowerScene
  // 캐릭터 머리 위에 표시할 지금 뛰는 사람(1P/2P)입니다. 끝난 판이면 null입니다.
  jumperLabel: string | null
  // 지금 뛰는 사람이 올라갈 존(0: 1P 존, 1: 2P 존)입니다. 그 존을 밝게 표시합니다. 끝난 판이면 null입니다.
  activeZone: number | null
  // 캐릭터가 바라보는 방향과, 누르고 있는 동안의 힘 비율(0~1)입니다.
  facing: JumpDirection
  charge: { direction: JumpDirection | null; ratio: number }
  // 내 차례라 누를 수 있으면 왼쪽·오른쪽 절반 안내를 보여 줍니다.
  enabled: boolean
  // 누르기 시작하면 방향을 넘깁니다. 받아들이지 않으면(차례 아님 등) false를 돌려줍니다.
  onPress: (direction: JumpDirection) => boolean
  onRelease: () => void
  onCancel: () => void
}

// 서버 좌표(위로 증가)의 장면을 SVG(아래로 증가)로 그리고, 화면 왼쪽/오른쪽 절반 누르기를 점프 입력으로 바꿉니다.
// SVG viewBox가 서버의 고정 논리 크기(world.width × world.viewHeight)이므로 화면 크기에 맞춰 자동으로 확대·축소됩니다.
export function JumpTowerStage({
  world,
  scene,
  jumperLabel,
  activeZone,
  facing,
  charge,
  enabled,
  onPress,
  onRelease,
  onCancel,
}: JumpTowerStageProps) {
  // 지금 누르고 있는 포인터입니다. 다른 손가락의 입력은 무시합니다.
  const pointer = useRef<number | null>(null)
  const { cameraBottom, player } = scene
  const toY = (y: number) => screenY(y, cameraBottom, world)
  const sign = facing === 'LEFT' ? -1 : 1
  // 누르는 동안 캐릭터를 눌린 모양으로 그려 힘을 모으는 느낌을 줍니다.
  const squash = charge.direction ? charge.ratio : 0

  function finish(pointerId: number, jump: boolean) {
    if (pointer.current !== pointerId) {
      return
    }
    pointer.current = null
    if (jump) {
      onRelease()
    } else {
      onCancel()
    }
  }

  return (
    <svg
      className={styles.stage}
      viewBox={`0 0 ${world.width} ${world.viewHeight}`}
      style={{ aspectRatio: `${world.width} / ${world.viewHeight}` }}
      role="group"
      aria-label="점프 타워 게임 화면"
      aria-describedby="jump-tower-controls"
      onPointerDown={event => {
        if (pointer.current !== null || (event.pointerType === 'mouse' && event.button !== 0)) {
          return
        }
        const bounds = event.currentTarget.getBoundingClientRect()
        if (!onPress(directionFromPointer(event.clientX, bounds.left, bounds.width))) {
          return
        }
        // 손가락을 화면 밖으로 옮겨도 뗄 때까지 같은 누르기로 받습니다.
        event.preventDefault()
        pointer.current = event.pointerId
        event.currentTarget.setPointerCapture(event.pointerId)
      }}
      onPointerUp={event => finish(event.pointerId, true)}
      onPointerCancel={event => finish(event.pointerId, false)}
      onLostPointerCapture={event => finish(event.pointerId, false)}
      // 길게 누를 때 모바일 메뉴가 뜨지 않게 합니다.
      onContextMenu={event => event.preventDefault()}
    >
      {/* 1P 존(왼쪽 절반)과 2P 존(오른쪽 절반)입니다. 각자 올라갈 발판은 자기 존 안에만 생깁니다. */}
      <g aria-hidden="true">
        {['1P', '2P'].map((label, index) => {
          const zone = zoneBounds(index, world)
          const active = activeZone === index
          return (
            <g key={label}>
              <rect
                x={zone.left}
                y="0"
                width={zone.right - zone.left}
                height={world.viewHeight}
                className={active ? styles.activeZone : styles.zone}
              />
              <text
                x={(zone.left + zone.right) / 2}
                y={world.viewHeight - 0.6}
                textAnchor="middle"
                className={active ? styles.activeZoneLabel : styles.zoneLabel}
              >
                {label} 존
              </text>
            </g>
          )
        })}
        <line
          x1={world.width / 2}
          x2={world.width / 2}
          y1="0"
          y2={world.viewHeight}
          className={styles.midline}
        />
      </g>
      {/* 왼쪽·오른쪽 절반 누르기 안내입니다. 누르는 쪽은 밝게 표시합니다. */}
      {enabled && (
        <g className={styles.halves} aria-hidden="true">
          <rect
            x="0"
            y="0"
            width={world.width / 2}
            height={world.viewHeight}
            className={charge.direction === 'LEFT' ? styles.pressedHalf : styles.half}
          />
          <rect
            x={world.width / 2}
            y="0"
            width={world.width / 2}
            height={world.viewHeight}
            className={charge.direction === 'RIGHT' ? styles.pressedHalf : styles.half}
          />
          <text x={0.9} y={world.viewHeight - 0.6} className={styles.halfLabel}>
            ◀
          </text>
          <text
            x={world.width - 0.9}
            y={world.viewHeight - 0.6}
            className={styles.halfLabel}
            textAnchor="end"
          >
            ▶
          </text>
        </g>
      )}
      {scene.platforms.map(({ platform, opacity }) => {
        const spikes = spikePath(platform, cameraBottom, world)
        return (
          <g key={platform.level} opacity={opacity} data-testid={`platform-${platform.level}`}>
            <rect
              x={platform.left}
              y={toY(platform.top)}
              width={platform.width}
              height={world.platformThickness}
              rx="0.12"
              className={styles.platform}
            />
            <rect
              x={platform.left}
              y={toY(platform.top)}
              width={platform.width}
              height={world.platformThickness * 0.3}
              rx="0.08"
              className={styles.platformTop}
            />
            {spikes && <path d={spikes} className={styles.spike} />}
          </g>
        )
      })}
      {/* 캐릭터는 발밑 가운데가 서버의 player 좌표입니다. 이 점을 기준으로 몸을 그립니다. */}
      <g
        data-testid="jump-tower-player"
        transform={`translate(${player.x} ${toY(player.y)}) scale(${1 + squash * 0.12} ${1 - squash * 0.25})`}
      >
        <rect
          x={-world.playerWidth / 2}
          y={-world.playerHeight}
          width={world.playerWidth}
          height={world.playerHeight}
          rx="0.38"
          className={styles.body}
        />
        <rect
          x={-world.playerWidth / 2 + 0.12}
          y={-0.18}
          width={world.playerWidth - 0.24}
          height="0.18"
          rx="0.09"
          className={styles.feet}
        />
        {[-0.2, 0.2].map(offset => (
          <g key={offset}>
            <circle
              cx={offset + sign * 0.08}
              cy={-world.playerHeight * 0.66}
              r="0.13"
              className={styles.eye}
            />
            <circle
              cx={offset + sign * 0.13}
              cy={-world.playerHeight * 0.66}
              r="0.065"
              className={styles.pupil}
            />
          </g>
        ))}
      </g>
      {jumperLabel && (
        <text
          x={player.x}
          y={toY(player.y + world.playerHeight) - 0.35}
          textAnchor="middle"
          className={styles.jumperLabel}
        >
          {jumperLabel}
        </text>
      )}
    </svg>
  )
}
