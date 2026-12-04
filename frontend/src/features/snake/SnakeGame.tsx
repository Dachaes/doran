import { useEffect } from 'react'
import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { isTypingOrInDialog } from '../room/game/keyboard'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import { SnakeBoard } from './components/SnakeBoard'
import { useSnakeInput } from './hooks/useSnakeInput'
import { countdownSeconds, directionFromKey, snakeResult, snakeView } from './model'
import type { SnakeDirection, SnakeState } from './types'
import styles from './SnakeGame.module.scss'

// 화면 방향 버튼입니다. 터치 기기와 키보드 없이 마우스만 쓰는 사람도 조작할 수 있게 합니다.
const PAD_BUTTONS: { direction: SnakeDirection; label: string; symbol: string }[] = [
  { direction: 'UP', label: '위로', symbol: '▲' },
  { direction: 'LEFT', label: '왼쪽으로', symbol: '◀' },
  { direction: 'RIGHT', label: '오른쪽으로', symbol: '▶' },
  { direction: 'DOWN', label: '아래로', symbol: '▼' },
]

// 다른 게임과 같은 방 문맥을 받아 점수·안내·판·방향 입력·결과를 조합합니다.
// 이동, 먹이, 충돌, 승패는 모두 서버가 보낸 최신 상태를 그대로 표시합니다.
export function SnakeGame({
  game,
  finishedActions,
  forfeitAction,
  room,
  session,
  connected,
  bothConnected,
  send,
  leaving,
  onLeave,
}: GameProps<SnakeState>) {
  const { me, opponent } = snakeView(game, session.playerId)
  const closed = room.status === 'closed'
  // 카운트다운 중에도 방향을 미리 정할 수 있습니다. 서버도 같은 조건에서만 입력을 받습니다.
  const enabled =
    room.status === 'playing' &&
    connected &&
    bothConnected &&
    !game.paused &&
    !game.finished &&
    !leaving
  const turn = useSnakeInput(room.gameNumber, room.revision, enabled, send)
  const opponentName =
    room.players.find(player => player.playerId === opponent.playerId)?.nickname ?? '상대'
  const seconds = countdownSeconds(game)

  // PC는 판을 먼저 누르지 않아도 방향키·WASD로 바로 조작합니다. 방향키의 페이지 스크롤은 막습니다.
  useEffect(() => {
    if (!enabled) {
      return
    }
    const onKeyDown = (event: KeyboardEvent) => {
      // 입력란에 글자를 쓰는 중이거나 확인창이 떠 있으면 방향키·WASD를 가로채지 않습니다.
      if (event.altKey || event.ctrlKey || event.metaKey || isTypingOrInDialog(event.target)) {
        return
      }
      const direction = directionFromKey(event.key)
      if (direction) {
        event.preventDefault()
        turn(direction)
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [enabled, turn])

  // 다른 게임과 같이 결과 → 방 종료 → 연결 대기 → 카운트다운 순으로 안내합니다.
  const result = snakeResult(game, session.playerId, opponentName)
  let message = '초록색이 내 뱀이에요. 벽과 몸통을 피해 먹이를 먹어요!'
  if (result) {
    message = result
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!enabled) {
    message = '연결을 기다리며 경기를 멈췄어요'
  } else if (seconds > 0) {
    message = `${seconds}초 뒤 출발해요 · 방향을 미리 정할 수 있어요`
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <h1>뱀 게임</h1>
        <span>{room.gameNumber}번째 대결 · 먼저 부딪히면 패배</span>
      </div>
      <div
        className={styles.score}
        aria-label="먹은 먹이 (나:상대)"
        aria-live="polite"
        aria-atomic="true"
      >
        <span>
          <i className={styles.mineChip} aria-hidden="true" />나 <strong>{me.score}</strong>
        </span>
        <b>:</b>
        <span>
          <strong>{opponent.score}</strong> {opponentName}
          <i className={styles.opponentChip} aria-hidden="true" />
        </span>
      </div>
      <p className={styles.message} role="status">
        {message}
      </p>
      <SnakeBoard game={game} playerId={session.playerId} enabled={enabled} onTurn={turn} />
      <div className={styles.pad} role="group" aria-label="방향 버튼">
        {PAD_BUTTONS.map(button => (
          <button
            key={button.direction}
            type="button"
            className={styles[`pad${button.direction}`]}
            aria-label={button.label}
            disabled={!enabled}
            onPointerDown={event => {
              // 누르는 순간 방향을 보냅니다. 손을 뗄 때 오는 click을 기다리면 그 시간만큼 늦게 꺾입니다.
              if (event.button === 0) {
                turn(button.direction)
              }
            }}
            onClick={event => {
              // 키보드와 보조 기술의 클릭만 처리합니다. 포인터 뒤에 이어지는 클릭은 이미 보낸 방향이라 다시 보내지 않습니다.
              if (event.detail === 0) {
                turn(button.direction)
              }
            }}
          >
            {button.symbol}
          </button>
        ))}
      </div>
      <p id="snake-controls" className={styles.hint}>
        PC는 방향키나 WASD, 모바일은 판을 밀거나 아래 방향 버튼으로 조작해요.
      </p>
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{message}</h2>
          {/* 기권한 사람의 뱀은 서버가 쓰러진 것으로 표시하고 상대를 승자로 정합니다. */}
          <ForfeitNotice message={forfeitMessage(room, session.playerId)} />
          <p>
            먹은 먹이 · 나 {me.score}개, {opponentName}님 {opponent.score}개
          </p>
          {finishedActions}
        </section>
      )}
      <GameRules>
        <summary>어떻게 하나요?</summary>
        <p>
          두 뱀이 {game.width}×{game.height} 판에서 {game.tickMillis / 1000}초마다 동시에 한 칸씩
          움직여요. 방향만 바꿀 수 있고, 바로 뒤로는 돌 수 없어요.
        </p>
        <p>
          먹이를 먹으면 한 칸 길어져요. 벽, 내 몸, 상대 몸에 먼저 부딪히는 쪽이 져요. 방금 비켜 가는
          꼬리 칸으로는 들어갈 수 있어요.
        </p>
        <p>
          두 머리가 같은 칸으로 들어가거나 같은 순간에 함께 부딪히면, 먹은 먹이 수와 상관없이
          무승부예요.
        </p>
      </GameRules>
      {!game.finished && (
        <>
          {forfeitAction}
          <LeaveButton leaving={leaving} onLeave={onLeave} />
        </>
      )}
    </main>
  )
}
