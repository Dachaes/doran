import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import type { MoleState } from './types'
import { MoleHole } from './components/MoleHole'
import { GAME_SECONDS, moleClock } from './model'
import { MoleScoreCard } from './components/MoleScoreCard'
import { useMoleInput } from './hooks/useMoleInput'
import { useServerClock } from '../room/hooks/useServerClock'
import styles from './MoleGame.module.scss'

// 점수와 두더지는 서버 상태를 그대로 표시하고, 화면용 시계와 클릭 효과만 로컬에서 관리합니다.
export function MoleGame({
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
}: GameProps<MoleState>) {
  const { now, serverNow } = useServerClock(serverOffset, 80)
  const { countdown, remaining, active } = moleClock(game, serverNow)
  const closed = room.status === 'closed'
  const finished = game.finished
  const canPlay = active && connected && bothConnected && !closed && !leaving
  const { whack, miss, error } = useMoleInput(room, session, game, canPlay)
  const me = game.scores.find(score => score.playerId === session.playerId)!
  const opponent = game.scores.find(score => score.playerId !== session.playerId)!
  const nickname = (id: string) =>
    room.players.find(player => player.playerId === id)?.nickname ?? '친구'
  // 승패는 서버가 정한 winnerPlayerId를 그대로 보여 줍니다. null이면 동점(무승부)입니다.
  // 기권으로 끝난 판도 서버가 기권하지 않은 사람을 승자로 보냅니다. 기권 여부는 안내 문구에만 씁니다.
  const forfeit = forfeitMessage(room, session.playerId)
  let result = '무승부예요!'
  if (game.winnerPlayerId === session.playerId) {
    result = '내가 이겼어요!'
  } else if (game.winnerPlayerId !== null) {
    result = `${nickname(game.winnerPlayerId)}님이 이겼어요!`
  }

  // 여러 상태가 겹칠 때는 결과 → 종료 → 연결 대기 → 준비 순으로 안내합니다.
  let message = '먼저 잡으면 내 점수!'
  if (finished) {
    message = forfeit ?? '30초 대결이 끝났어요'
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected || game.pausedAt) {
    message = '연결을 기다리며 잠시 쉬어요'
  } else if (countdown > 0) {
    message = '준비됐나요? 곧 시작해요!'
  } else if (remaining <= 0) {
    message = '점수를 확인하고 있어요'
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <div>
          <p>둘이서, 30초 승부</p>
          <h1>두더지 잡기</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <div className={styles.scores}>
        <MoleScoreCard name={nickname(me.playerId)} score={me} mine />
        <span className={styles.versus} aria-hidden="true">
          VS
        </span>
        <MoleScoreCard name={nickname(opponent.playerId)} score={opponent} mine={false} />
      </div>
      <div className={`${styles.timer} ${remaining <= 5 && active ? styles.urgent : ''}`}>
        <div>
          <span>남은 시간</span>
          <strong role="timer" aria-label="남은 시간">
            {Math.ceil(remaining)}
            <small>초</small>
          </strong>
        </div>
        <progress value={remaining} max={GAME_SECONDS} aria-label="남은 시간 비율" />
      </div>
      <p className={styles.message} role="status">
        {message}
      </p>
      {error && !closed && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      <div className={styles.field}>
        <div className={styles.board} role="group" aria-label="4×4 두더지 구멍">
          {game.holes.map((target, hole) => (
            <MoleHole
              key={hole}
              hole={hole}
              target={target}
              playerId={session.playerId}
              now={serverNow}
              paused={!!game.pausedAt}
              finished={finished}
              canPlay={canPlay}
              missed={miss?.hole === hole && now - miss.at < 250}
              nickname={nickname}
              onWhack={(index, clickedAt) => void whack(index, clickedAt)}
            />
          ))}
        </div>
        {countdown > 0 && !closed && !finished && (
          <div className={styles.overlay}>
            <p>{bothConnected && connected ? '준비!' : '친구와 연결 중'}</p>
            <strong key={countdown}>{bothConnected && connected ? countdown : '…'}</strong>
            <span>같은 두더지를 먼저 잡아보세요</span>
          </div>
        )}
      </div>
      {finished && (
        <section className={styles.result} aria-label="게임 결과">
          <p className={styles.eyebrow}>수고했어요, 두더지 사냥꾼!</p>
          <h2>{result}</h2>
          {/* 기권 안내는 다른 게임과 같이 결과 제목 아래 공통 문구로 보여 줍니다. */}
          <ForfeitNotice message={forfeit} />
          <div className={styles.stats}>
            <span>
              잡은 두더지 <strong>{me.hits}마리</strong>
            </span>
            <span>
              최고 콤보 <strong>{me.bestCombo}회</strong>
            </span>
          </div>
          {finishedActions}
        </section>
      )}
      <GameRules className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <p>두더지를 누르면 100점! 같은 두더지는 먼저 잡은 한 사람만 점수를 받아요.</p>
        <p>연속 3회마다 보너스가 25점씩 늘어나요. 한 마리당 최대 200점까지 받을 수 있어요.</p>
        <p>
          빈 구멍을 누르면 콤보가 끊겨요. 친구가 먼저 잡았거나 이미 숨은 두더지를 늦게 눌러도 손해는
          없어요.
        </p>
        <p>
          뒤로 갈수록 두더지가 빨라져요. 연결이 끊기면 시간을 멈추고, 두 사람이 돌아오면 이어서
          해요.
        </p>
      </GameRules>
      {!finished && (
        <>
          {forfeitAction}
          <LeaveButton className={styles.leave} leaving={leaving} onLeave={onLeave} />
        </>
      )}
    </main>
  )
}
