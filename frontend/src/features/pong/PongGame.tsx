import { useEffect, useRef } from 'react'
import type { PointerEvent } from 'react'
import type { Room, RoomSession } from '../room/types'
import { RematchPanel } from '../room/rematch/RematchPanel'
import { pointerTarget, pongView } from './model'
import { usePongInput } from './usePongInput'
import styles from './PongGame.module.scss'

interface PongGameProps {
  room: Room
  session: RoomSession
  connected: boolean
  bothConnected: boolean
  leaving: boolean
  onLeave: () => void
}

export function PongGame({
  room,
  session,
  connected,
  bothConnected,
  leaving,
  onLeave,
}: PongGameProps) {
  const game = room.pong!
  const { me, opponent, ball } = pongView(game, session.playerId)
  const court = useRef<SVGSVGElement>(null)
  const touch = useRef<number | null>(null)
  const closed = room.status === 'closed'
  const enabled =
    room.status === 'playing' && connected && bothConnected && !game.paused && !leaving
  const { move, error } = usePongInput(room.code, session, room.gameNumber, enabled)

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
  const opponentName = room.players.find(player => player.playerId === opponent.playerId)!.nickname
  const message = game.finished
    ? game.winnerPlayerId === session.playerId
      ? '내가 이겼어요!'
      : `${opponentName}님이 이겼어요!`
    : closed
      ? '대결이 종료됐어요'
      : !enabled
        ? '연결을 기다리며 경기를 멈췄어요'
        : game.serveRemainingMillis > 0
          ? `${game.servingPlayerId === session.playerId ? '내' : '상대'} 서브 · 곧 출발해요`
          : '아래가 내 패들이에요'

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <h1>퐁</h1>
        <span>
          {room.gameNumber}번째 대결 · {game.winningScore}점 선취
        </span>
      </div>
      <div
        className={styles.score}
        aria-label="점수 (나:상대)"
        aria-live="polite"
        aria-atomic="true"
      >
        <span>
          나 <strong>{me.score}</strong>
        </span>
        <b>:</b>
        <span>
          <strong>{opponent.score}</strong> 상대
        </span>
      </div>
      <p className={styles.message} role="status">
        {message}
      </p>
      {/* 위치 예측이나 CSS 이동 애니메이션 없이 최신 서버 좌표를 그대로 그립니다. */}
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
      <p id="pong-controls" className={styles.hint}>
        마우스를 좌우로 움직이세요. 모바일은 경기장 아래쪽을 누른 채 움직이세요. 키보드는 좌우
        방향키로 조작해요.
      </p>
      {enabled && error && (
        <p className={styles.error} role="alert">
          {error}
        </p>
      )}
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{message}</h2>
          <RematchPanel
            room={room}
            session={session}
            connected={connected}
            closed={closed}
            leaving={leaving}
            onLobby={onLeave}
          />
        </section>
      )}
      <details className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <p>
          위는 상대, 아래는 내 패들이에요. 공을 받아치며 {game.winningScore}점을 먼저 얻으면 이겨요.
          패들은 일정한 최고 속도로 움직여요.
        </p>
        <p>
          첫 서브는 방장, 득점 후에는 득점자가 서브해요. 공은 서브할 패들을 따라가다가 잠시 뒤
          자동으로 출발해요.
        </p>
        <p>
          패들 끝으로 칠수록 비스듬히 튀어요. 패들에 맞을 때마다 공이 2% 빨라지며 최고 속도가
          있어요. 벽에서는 속도가 같고, 새 서브는 처음 속도로 돌아가요.
        </p>
      </details>
      {!game.finished && (
        <button type="button" className={styles.leave} disabled={leaving} onClick={onLeave}>
          {leaving ? '나가는 중…' : '방 나가기'}
        </button>
      )}
    </main>
  )
}
