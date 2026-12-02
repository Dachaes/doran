import type { GameProps } from '../room/game/types'
import { ConnectFourBoard } from './components/ConnectFourBoard'
import { ConnectFourPlayers } from './components/ConnectFourPlayers'
import { Piece } from './components/Piece'
import { useConnectFourInput } from './hooks/useConnectFourInput'
import { getConnectFourResult, PIECE_LABEL } from './model'
import type { ConnectFourState } from './types'
import styles from './ConnectFourGame.module.scss'

// 다른 게임과 같은 방 문맥을 받아 참가자·안내·판·결과를 조합합니다.
// 차례, 착지 위치, 승패는 모두 서버가 보낸 최신 상태를 그대로 표시합니다.
export function ConnectFourGame({
  game,
  room,
  session,
  connected,
  bothConnected,
  leaving,
  onLeave,
  finishedActions,
}: GameProps<ConnectFourState>) {
  const players = room.players
  const me = players.find(player => player.playerId === session.playerId)!
  const nickname = (color: ConnectFourState['currentTurn']) =>
    players.find(player => player.color === color)?.nickname ?? '친구'
  // 연결된 진행 중 판에서 내 차례일 때만 열을 고를 수 있습니다.
  const active =
    room.status === 'playing' && game.status === 'playing' && connected && bothConnected && !leaving
  const canMove = active && game.currentTurn === me.color
  const { drop, pending, error } = useConnectFourInput(room, session, canMove)

  // 화면 상단의 한 줄 안내입니다. 스크린리더도 같은 문장을 읽습니다.
  let message =
    game.currentTurn === me.color
      ? '내 차례예요. 말을 떨어뜨릴 열을 고르세요.'
      : `${nickname(game.currentTurn)}님의 차례예요.`
  if (game.status === 'finished') {
    message = game.winner
      ? `${nickname(game.winner)}님이 네 개를 먼저 이었어요.`
      : '판이 가득 차 무승부예요.'
  } else if (room.status === 'closed') {
    message = '대결이 종료됐어요.'
  } else if (!connected) {
    message = '연결 복구 중이에요.'
  } else if (!bothConnected) {
    message = '상대 연결을 기다리며 잠시 멈췄어요.'
  }
  const result = game.status === 'finished' ? getConnectFourResult(game, me.color) : null

  return (
    <main className={styles.game} aria-label="커넥트 4 온라인 대전">
      <div className={styles.heading}>
        <div>
          <p>둘이서, 네 개 잇기</p>
          <h1>커넥트 4</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <ConnectFourPlayers
        players={players}
        currentTurn={game.status === 'playing' ? game.currentTurn : null}
        myPlayerId={me.playerId}
      />
      <p className={styles.message} role="status" aria-live="polite" aria-atomic="true">
        {game.status === 'playing' && game.currentTurn && (
          <span className={styles.turnPiece} aria-hidden="true">
            <Piece color={game.currentTurn} small />
          </span>
        )}
        {message}
      </p>
      {result && (
        <section className={styles.result} aria-label="게임 결과">
          <p className={styles.eyebrow}>{room.gameNumber}번째 게임 결과</p>
          <h2>{result.title}</h2>
          <p className={styles.description}>
            {game.winner
              ? `${PIECE_LABEL[game.winner]} ${nickname(game.winner)}님의 승리예요.`
              : '두 사람 모두 네 개를 잇지 못했어요.'}
          </p>
          {finishedActions}
        </section>
      )}
      {error && room.status === 'playing' && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      <ConnectFourBoard
        board={game.board}
        lastMove={game.lastMove}
        winningLine={game.winningLine}
        myColor={me.color}
        enabled={canMove && !pending}
        onDrop={col => void drop(col)}
      />
      {/* 종료 후의 로비/재대결 버튼은 결과 카드에 모아 중복된 퇴장 버튼을 만들지 않습니다. */}
      {game.status === 'playing' && room.status !== 'closed' && (
        <div className={styles.actions}>
          <button type="button" className={styles.leave} disabled={leaving} onClick={onLeave}>
            {leaving ? '나가는 중…' : '방 나가기'}
          </button>
        </div>
      )}
      <details className={styles.rules}>
        <summary>커넥트 4, 어떻게 두나요?</summary>
        <ul>
          <li>빨강이 먼저 두고, 노랑과 번갈아 한 번씩 말을 떨어뜨립니다.</li>
          <li>열을 고르면 말이 그 열의 가장 아래 빈 칸까지 떨어져요.</li>
          <li>가로·세로·대각선으로 내 말 네 개를 먼저 이으면 이겨요.</li>
          <li>가득 찬 열에는 더 둘 수 없어요.</li>
          <li>42칸이 모두 찰 때까지 아무도 잇지 못하면 무승부예요.</li>
          <li>재대결하면 빨강과 노랑을 바꿔, 직전 판의 노랑이 먼저 둬요.</li>
        </ul>
        <p id="connect-four-board-instructions">
          판에서 ←/→ 방향키로 열을 옮기고 Enter 또는 Space로 말을 떨어뜨릴 수 있어요.
        </p>
      </details>
    </main>
  )
}
