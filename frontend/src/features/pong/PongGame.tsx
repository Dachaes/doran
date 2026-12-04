import { PongCourt } from './components/PongCourt'
import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import type { PongState } from './types'
import { pongView } from './model'
import { usePongInput } from './hooks/usePongInput'
import styles from './PongGame.module.scss'

// 서버 좌표를 내 시점으로 표시합니다. 입력 전송은 전용 훅이, 부드러운 그리기는 경기장 컴포넌트가 맡습니다.
export function PongGame({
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
}: GameProps<PongState>) {
  const { me, opponent } = pongView(game, session.playerId)
  const closed = room.status === 'closed'
  const enabled =
    room.status === 'playing' && connected && bothConnected && !game.paused && !leaving
  const move = usePongInput(room.gameNumber, enabled, send)

  const opponentName = room.players.find(player => player.playerId === opponent.playerId)!.nickname
  // 다른 게임과 같이 결과 → 방 종료 → 연결 대기 → 준비 순으로 안내합니다.
  let message = '아래가 내 패들이에요'
  if (game.finished) {
    message =
      game.winnerPlayerId === session.playerId ? '내가 이겼어요!' : `${opponentName}님이 이겼어요!`
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!enabled) {
    message = '연결을 기다리며 경기를 멈췄어요'
  } else if (game.serveRemainingMillis > 0) {
    message = `${game.servingPlayerId === session.playerId ? '내' : '상대'} 서브 · 곧 출발해요`
  }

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
      <PongCourt
        game={game}
        serverTime={room.serverTime}
        playerId={session.playerId}
        enabled={enabled}
        onMove={move}
      />
      <p id="pong-controls" className={styles.hint}>
        마우스를 좌우로 움직이세요. 모바일은 경기장 아래쪽을 누른 채 움직이세요. 키보드는 좌우
        방향키로 조작해요.
      </p>
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{message}</h2>
          {/* 기권으로 끝난 판은 점수와 관계없이 기권하지 않은 사람이 이깁니다. 승자는 서버가 정합니다. */}
          <ForfeitNotice message={forfeitMessage(room, session.playerId)} />
          {finishedActions}
        </section>
      )}
      <GameRules>
        <summary>어떻게 하나요?</summary>
        <p>
          위는 상대, 아래는 내 패들이에요. 공을 받아치며 {game.winningScore}점을 먼저 얻으면 이겨요.
          패들은 속도 제한 없이 손가락이나 마우스를 바로 따라가요.
        </p>
        <p>
          첫 서브는 방장, 득점 후에는 득점자가 서브해요. 공은 서브할 패들을 따라가다가 잠시 뒤
          자동으로 출발해요.
        </p>
        <p>
          패들 끝으로 칠수록 비스듬히 튀어요. 패들에 맞을 때마다 공이 2% 빨라지며 최고 속도가
          있어요. 벽에서는 속도가 같고, 새 서브는 처음 속도로 돌아가요.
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
