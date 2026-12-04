import { useEffect } from 'react'
import type { CSSProperties } from 'react'
import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { isTypingOrInDialog } from '../room/game/keyboard'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import { StackTowerStage } from './components/StackTowerStage'
import { useStackTowerInput } from './hooks/useStackTowerInput'
import { useDropPlayback } from './hooks/useDropPlayback'
import { useFrameClock } from './hooks/useFrameClock'
import {
  STAGE_HEIGHT,
  blockDrawTime,
  stackTowerNotice,
  stackTowerResult,
  isMovingNow,
  needsFrameClock,
} from './model'
import type { StackTowerState } from './types'
import styles from './StackTowerGame.module.scss'

// 다른 게임과 같은 방 문맥을 받아 HUD·장면·결과를 조합합니다.
// 화면은 서버가 계산한 결과(잘림·완벽·차례·승패)를 보여 줄 뿐이며, 움직이는 층의 위치만 서버와 같은 식으로 그립니다.
export function StackTowerGame({
  game,
  finishedActions,
  forfeitAction,
  room,
  session,
  connected,
  bothConnected,
  serverOffset,
  leaving,
  onLeave,
}: GameProps<StackTowerState>) {
  const closed = room.status === 'closed'
  const playing = room.status === 'playing' && !game.finished && connected && bothConnected
  // 떨어뜨리기 장면은 재생 훅이 재생하는 동안 스스로 매 프레임 다시 그립니다.
  // 프레임 시계는 열린 방에서 층이 움직이는 동안만 돌립니다. 결과 화면·닫힌 방에서는 멈춥니다.
  const elapsed = useDropPlayback(game.lastDrop)
  const now = useFrameClock(needsFrameClock(game.moving, closed))
  const serverNow = now + serverOffset
  const nameOf = (playerId: string) =>
    room.players.find(player => player.playerId === playerId)?.nickname ?? '상대'
  const labelOf = (playerId: string) =>
    `${game.builders.findIndex(builder => builder.playerId === playerId) + 1}P`

  // 연결된 진행 중 판에서 내 차례이고 층이 움직이는 중일 때만 떨어뜨릴 수 있습니다. 서버도 같은 조건을 다시 확인합니다.
  const myTurn = game.currentPlayerId === session.playerId
  const canDrop = playing && !leaving && myTurn && isMovingNow(game.moving, serverNow)
  const { drop, pending, error, held } = useStackTowerInput(
    room,
    session,
    game.dropCount,
    canDrop,
    serverOffset,
  )

  // 스페이스바로도 떨어뜨릴 수 있게 합니다. 버튼·입력창·확인창에 포커스가 있으면 그쪽 동작을 우선합니다.
  useEffect(() => {
    if (!canDrop || pending) {
      return
    }
    const onKey = (event: KeyboardEvent) => {
      const target = event.target as HTMLElement | null
      if (
        event.key !== ' ' ||
        isTypingOrInDialog(target) ||
        target?.closest('button, [role="button"]')
      ) {
        return
      }
      event.preventDefault()
      void drop()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [canDrop, pending, drop])

  const result = stackTowerResult(game, session.playerId, nameOf)
  const notice = stackTowerNotice(game.lastDrop, game.combo, elapsed)
  // 결과 → 방 종료 → 연결 대기 → 시작 대기 → 차례 순으로 안내합니다.
  let message: string
  if (result) {
    message = result.title
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected) {
    message = '연결을 기다리며 게임을 멈췄어요'
  } else if (!isMovingNow(game.moving, serverNow)) {
    message = '다음 층을 준비하고 있어요…'
  } else if (myTurn) {
    message = '내 차례예요. 화면을 누르거나 스페이스바로 층을 떨어뜨려요!'
  } else {
    message = game.currentPlayerId ? `${nameOf(game.currentPlayerId)}님의 차례예요.` : ''
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <h1>스택 타워</h1>
        <span>{room.gameNumber}번째 대결 · 케이크를 놓치면 패배</span>
      </div>
      <section className={styles.hud} aria-label="현재 상황">
        <p className={styles.height} aria-live="polite" aria-atomic="true">
          <strong>{game.height}</strong>층
        </p>
        {game.combo >= 2 && !result && <p className={styles.combo}>완벽 {game.combo}연속</p>}
        <ol className={styles.builders} aria-label="참가자별 쌓은 층">
          {game.builders.map((builder, index) => {
            const current = builder.playerId === game.currentPlayerId && !result
            return (
              <li
                key={builder.playerId}
                className={current ? styles.current : undefined}
                aria-current={current ? 'true' : undefined}
              >
                <b>{index + 1}P</b>
                <span className={styles.name}>
                  {nameOf(builder.playerId)}
                  {builder.playerId === session.playerId && ' (나)'}
                </span>
                <span className={styles.placed}>
                  {builder.placed}층 · 완벽 {builder.perfects}
                </span>
              </li>
            )
          })}
        </ol>
      </section>
      <p className={styles.message} role="status">
        {message}
      </p>
      <div
        className={styles.stageWrap}
        style={{ '--stage-ratio': game.world.width / STAGE_HEIGHT } as CSSProperties}
      >
        {/* 누른 뒤 결과를 기다리는 동안에는 누른 순간의 시각으로 그려 층이 그 자리에 멈춰 보이게 합니다. */}
        <StackTowerStage
          game={game}
          serverNow={blockDrawTime(held, game.dropCount, serverNow)}
          elapsed={elapsed}
          labelOf={labelOf}
          enabled={canDrop && !pending}
          onDrop={() => void drop()}
        />
        {notice && (
          <div className={styles.notices} role="status">
            <p key={game.lastDrop?.number}>{notice}</p>
          </div>
        )}
      </div>
      <button
        type="button"
        className={styles.dropButton}
        disabled={!canDrop || pending}
        onPointerDown={event => {
          // 누르는 순간 떨어뜨립니다. 손을 뗄 때 오는 click을 기다리면 그만큼 늦은 위치로 판정됩니다.
          if (event.button === 0) {
            void drop()
          }
        }}
        onClick={event => {
          // 키보드와 보조 기술의 클릭만 처리합니다. 포인터 뒤에 이어지는 클릭은 이미 보낸 입력이라 다시 보내지 않습니다.
          if (event.detail === 0) {
            void drop()
          }
        }}
      >
        {myTurn && !result ? '떨어뜨리기' : '상대 차례'}
      </button>
      {error && room.status === 'playing' && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {game.finished && result && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{result.title}</h2>
          <p className={styles.finalHeight}>{result.height}</p>
          {result.reason && <p>{result.reason}</p>}
          {/* 기권으로 끝난 판은 마지막 떨어뜨리기와 관계없이 기권하지 않은 사람이 이깁니다. 승자는 서버가 정합니다. */}
          <ForfeitNotice message={forfeitMessage(room, session.playerId)} />
          {finishedActions}
        </section>
      )}
      <GameRules>
        <summary>어떻게 하나요?</summary>
        <ul>
          <li>좌우로 움직이는 층을 1P부터 번갈아 떨어뜨려 케이크를 높이 쌓아요.</li>
          <li>화면을 누르거나 스페이스바·떨어뜨리기 버튼을 누르면 그 자리에 떨어져요.</li>
          <li>아래 층보다 삐져나온 부분은 잘려 떨어지고, 남은 만큼만 다음 층의 너비가 돼요.</li>
          <li>아래 층에 거의 정확히 맞추면 완벽! 잘리지 않고 너비를 지켜요.</li>
          <li>
            층이 쌓일수록 점점 빨라져요. 시작 시각은 서버가 정하므로 화면과 서버가 같은 움직임을
            봐요.
          </li>
          <li>자기 차례에 아래 층에 하나도 걸치지 못하면 져요.</li>
          <li>재대결하면 1P·2P를 바꿔, 직전 판의 2P가 먼저 쌓아요.</li>
        </ul>
      </GameRules>
      {/* 판이 끝나면 결과와 재대결 버튼으로 바뀝니다. */}
      {!result && (
        <>
          {forfeitAction}
          <LeaveButton leaving={leaving} onLeave={onLeave} />
        </>
      )}
    </main>
  )
}
