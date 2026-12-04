import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import type { BellState } from './types'
import { BellIcon } from './components/BellIcon'
import { bellClock, secondsLabel } from './model'
import { useBellInput } from './hooks/useBellInput'
import { useServerClock } from '../room/hooks/useServerClock'
import styles from './BellGame.module.scss'

// 목표·카운트다운·기록은 서버 상태로 표시하고 입력은 전용 훅에 위임합니다.
export function BellGame({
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
}: GameProps<BellState>) {
  const { serverNow } = useServerClock(serverOffset, 40)
  const { phase, countdown, active } = bellClock(game, serverNow)
  const closed = room.status === 'closed'
  const me = game.results.find(result => result.playerId === session.playerId)!
  const enabled = active && connected && bothConnected && !closed && !leaving && !me.rang
  const { ring, error, pending } = useBellInput(room, session, enabled)
  const canRing = enabled && !pending
  const nickname = (id: string) =>
    room.players.find(player => player.playerId === id)?.nickname ?? '친구'
  const resultTitle =
    game.winnerPlayerId === null
      ? '무승부예요!'
      : game.winnerPlayerId === session.playerId
        ? '내가 이겼어요!'
        : `${nickname(game.winnerPlayerId)}님이 이겼어요!`

  // 기권으로 끝난 판이면 기록과 관계없이 기권하지 않은 사람이 이깁니다. 승자는 서버가 정합니다.
  const forfeit = forfeitMessage(room, session.playerId)

  let message = '마음속으로 시간을 세어보세요'
  if (game.finished) {
    message = forfeit ?? '두 사람의 기록을 확인해 보세요'
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected || phase === 'paused') {
    message = '연결을 기다리며 시간을 멈췄어요'
  } else if (phase === 'waiting') {
    message = '친구와 연결 중이에요'
  } else if (phase === 'preview') {
    message = '목표 시간을 기억하세요'
  } else if (phase === 'countdown') {
    message = `${countdown}초`
  } else if (phase === 'ending') {
    message = '기록을 확인하고 있어요'
  } else if (me.rang) {
    message = '종을 쳤어요! 친구의 도전을 기다려요'
  } else if (phase === 'start') {
    message = '시작!'
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <div>
          <p>둘이서, 시간 감각 대결</p>
          <h1>타이밍 벨</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <section className={styles.target} aria-label="목표 시간">
        <p>이번 목표 시간</p>
        <strong>
          {game.targetSeconds}
          <small>초</small>
        </strong>
        <p>시작부터 이만큼 지났다고 느끼면, 딩!</p>
      </section>
      <p
        className={`${styles.message} ${phase === 'countdown' || phase === 'start' ? styles.countdown : ''}`}
        role="status"
        aria-live="polite"
        aria-atomic="true"
      >
        {message}
      </p>
      {!game.finished && (
        <div className={styles.play}>
          <button
            type="button"
            className={`${styles.bell} ${me.rang ? styles.rang : ''}`}
            aria-label="종 치기"
            disabled={!canRing}
            onPointerDown={event => {
              // 누르는 순간 전송해 터치/마우스를 떼는 속도가 기록에 영향을 주지 않게 합니다.
              if (event.button === 0) {
                void ring()
              }
            }}
            onClick={event => {
              // 키보드와 보조 기술의 클릭도 지원하고 포인터의 후속 클릭은 중복 전송하지 않습니다.
              if (event.detail === 0) {
                void ring()
              }
            }}
          >
            <BellIcon />
            <span>{me.rang ? '딩! 입력 완료' : pending ? '기록 확인 중…' : '종 치기'}</span>
          </button>
          <p className={styles.hint}>한 번의 기회 · 시계 없이 내 감각으로</p>
        </div>
      )}
      {error && !me.rang && !game.finished && !closed && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{resultTitle}</h2>
          <ForfeitNotice message={forfeit} />
          <div className={styles.records}>
            {game.results.map(result => (
              <section
                key={result.playerId}
                className={result.playerId === game.winnerPlayerId ? styles.winner : ''}
                aria-label={`${nickname(result.playerId)} 기록`}
              >
                <h3>
                  {nickname(result.playerId)}
                  {result.playerId === session.playerId ? ' (나)' : ''}
                </h3>
                <strong>
                  {result.elapsedMillis === null ? '미입력' : secondsLabel(result.elapsedMillis)}
                </strong>
                <p>
                  {result.errorMillis === null
                    ? '종을 치지 않았어요'
                    : `오차 ${secondsLabel(result.errorMillis)}`}
                </p>
                {result.playerId === game.winnerPlayerId && <span>승리</span>}
              </section>
            ))}
          </div>
          {finishedActions}
        </section>
      )}
      <GameRules className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <p>3~15초 중 정수 하나가 목표로 정해져요. 목표를 확인하고 3초, 2초, 1초, 시작!</p>
        <p>
          시작부터 목표 시간만큼 지났다고 느껴질 때 종을 한 번 누르세요. 목표와의 오차가 작은 사람이
          이겨요. 오차가 같으면 무승부예요.
        </p>
        <p>
          목표 시간보다 5초가 더 지나면 마감해요. 혼자만 눌렀다면 그 사람이 이기고, 둘 다 누르지
          않으면 무승부예요.
        </p>
        <p>
          기록은 서버에 입력이 도착한 시각으로 측정해요. 연결이 끊기면 시간을 멈추고, 두 사람이
          돌아오면 이어가요.
        </p>
      </GameRules>
      {!game.finished && (
        <>
          {forfeitAction}
          <LeaveButton className={styles.leave} leaving={leaving} onLeave={onLeave} />
        </>
      )}
    </main>
  )
}
