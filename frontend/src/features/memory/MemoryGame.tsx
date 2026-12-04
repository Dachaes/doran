import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { GameRules } from '../room/components/GameRules'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import type { MemoryState } from './types'
import { useMemoryInput } from './hooks/useMemoryInput'
import { MemoryBoard } from './components/MemoryBoard'
import styles from './MemoryGame.module.scss'

export function MemoryGame({
  game,
  room,
  session,
  connected,
  bothConnected,
  leaving,
  onLeave,
  finishedActions,
  forfeitAction,
}: GameProps<MemoryState>) {
  const myTurn = game.currentPlayerId === session.playerId
  const enabled =
    room.status === 'playing' &&
    connected &&
    bothConnected &&
    !leaving &&
    !game.finished &&
    !game.resolving &&
    myTurn
  const { select, error, pending } = useMemoryInput(room, session, enabled)
  const nickname = (id: string | null) =>
    room.players.find(player => player.playerId === id)?.nickname ?? '친구'
  const resultTitle =
    game.winnerPlayerId === null
      ? '무승부예요!'
      : game.winnerPlayerId === session.playerId
        ? '내가 이겼어요!'
        : `${nickname(game.winnerPlayerId)}님이 이겼어요!`
  let message = myTurn
    ? '내 차례예요. 카드 두 장을 골라요!'
    : `${nickname(game.currentPlayerId)}님의 차례예요`
  // 기권으로 끝난 판은 남은 짝이 있어도 끝나며, 점수와 관계없이 기권하지 않은 사람이 이깁니다.
  const forfeit = forfeitMessage(room, session.playerId)
  if (game.finished) {
    message = forfeit ?? '모든 짝을 찾았어요!'
  } else if (room.status === 'closed') {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected) {
    message = '연결을 기다리며 잠시 멈췄어요'
  } else if (game.resolving) {
    message = '다른 과일이에요. 잠시 뒤 차례가 바뀌어요'
  } else if (myTurn && game.cards.some(card => !card.matched && card.fruitId !== null)) {
    message = '같은 과일을 한 장 더 찾아요!'
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <div>
          <p>둘이서, 기억력 대결</p>
          <h1>카드 짝 맞추기</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <div className={styles.scores}>
        {game.scores.map((score, index) => (
          <section
            key={score.playerId}
            aria-label={`${nickname(score.playerId)} 점수`}
            className={[
              index === 0 ? styles.playerOne : styles.playerTwo,
              !game.finished && score.playerId === game.currentPlayerId ? styles.active : '',
            ].join(' ')}
          >
            <h2>
              {nickname(score.playerId)}
              {score.playerId === session.playerId ? ' (나)' : ''}
            </h2>
            <strong>
              {score.score}
              <small>점</small>
            </strong>
            {!game.finished && score.playerId === game.currentPlayerId && <span>현재 차례</span>}
          </section>
        ))}
      </div>
      <p className={styles.remaining}>
        남은 짝 <strong>{game.remainingPairs}</strong> / 8
      </p>
      <p className={styles.message} role="status" aria-live="polite" aria-atomic="true">
        {message}
      </p>
      <MemoryBoard
        game={game}
        players={room.players}
        playerId={session.playerId}
        enabled={enabled && !pending}
        onSelect={index => void select(index)}
      />
      {error && room.status === 'playing' && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{resultTitle}</h2>
          <ForfeitNotice message={forfeit} />
          {finishedActions}
        </section>
      )}
      <GameRules className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <p>과일 8쌍이 숨어 있어요. 내 차례에 카드 두 장을 골라요.</p>
        <p>같은 과일이면 1점을 얻고 한 번 더! 다르면 1초 뒤 다시 뒤집히고 친구의 차례가 돼요.</p>
        <p>카드와 점수판의 같은 색 테두리는 그 카드를 뒤집은 사람을 뜻해요.</p>
        <p>모든 짝을 찾으면 점수가 높은 사람이 이겨요. 점수가 같으면 무승부예요.</p>
        <p>첫 선공은 무작위예요. 재대결에서는 직전 판의 후공이 먼저 시작하고 카드를 새로 섞어요.</p>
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
