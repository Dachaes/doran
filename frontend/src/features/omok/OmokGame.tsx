import { PlayerPanel } from '../othello/components/PlayerPanel'
import { Disc } from '../othello/components/Disc'
import type { GameProps } from '../room/game/types'
import { OmokBoard } from './components/OmokBoard'
import { OmokRuleOption } from './components/OmokRuleOption'
import { useOmokInput } from './hooks/useOmokInput'
import { getOmokResult, ruleLabel, ruleLocked, STONE_LABEL } from './model'
import type { OmokState } from './types'
import styles from './OmokGame.module.scss'

// 다른 게임과 같은 방 문맥을 받아 참가자·규칙 선택·판·결과를 조합합니다.
// 차례, 금수, 승패는 모두 서버가 보낸 최신 상태를 그대로 표시합니다.
export function OmokGame({
  game,
  room,
  session,
  connected,
  bothConnected,
  leaving,
  onLeave,
  finishedActions,
}: GameProps<OmokState>) {
  const players = room.players
  const me = players.find(player => player.playerId === session.playerId)!
  const black = players.find(player => player.color === 'black')
  const nickname = (color: OmokState['currentTurn']) =>
    players.find(player => player.color === color)?.nickname ?? '친구'
  // 연결된 진행 중 판에서만 입력을 받습니다. 착수는 내 차례일 때, 규칙 변경은 흑이 첫 수 전에만 가능합니다.
  const active =
    room.status === 'playing' && game.status === 'playing' && connected && bothConnected && !leaving
  const locked = ruleLocked(game)
  const isChooser = me.color === 'black'
  const canMove = active && game.currentTurn === me.color
  const canChangeRule = active && isChooser && !locked
  const { play, setAllowDoubleThree, pending, error } = useOmokInput(
    room,
    session,
    canMove,
    canChangeRule,
  )

  // 화면 상단의 한 줄 안내입니다. 스크린리더도 같은 문장을 읽습니다.
  let message =
    game.currentTurn === me.color ? '내 차례예요.' : `${nickname(game.currentTurn)}님의 차례예요.`
  if (game.status === 'finished') {
    message = game.winner
      ? `${nickname(game.winner)}님이 다섯 돌을 먼저 이었어요.`
      : '더 둘 곳이 없어 무승부예요.'
  } else if (room.status === 'closed') {
    message = '대결이 종료됐어요.'
  } else if (!connected) {
    message = '연결 복구 중이에요.'
  } else if (!bothConnected) {
    message = '상대 연결을 기다리며 잠시 멈췄어요.'
  } else if (!locked) {
    message =
      game.currentTurn === me.color
        ? '쌍삼 규칙을 정하고 첫 수를 두세요.'
        : `${nickname(game.currentTurn)}님이 규칙을 정하고 첫 수를 둘 차례예요.`
  }
  const result = game.status === 'finished' ? getOmokResult(game, me.color) : null

  return (
    <main className={styles.game} aria-label="오목 온라인 대전">
      <div className={styles.heading}>
        <div>
          <p>둘이서, 다섯 돌 잇기</p>
          <h1>오목</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <PlayerPanel
        players={players}
        currentTurn={game.status === 'playing' ? game.currentTurn : null}
        myPlayerId={me.playerId}
      />
      <OmokRuleOption
        allowDoubleThree={game.allowDoubleThree}
        locked={locked}
        isChooser={isChooser}
        chooserName={black?.nickname ?? '친구'}
        disabled={!canChangeRule || pending}
        onChange={value => void setAllowDoubleThree(value)}
      />
      <p className={styles.message} role="status" aria-live="polite" aria-atomic="true">
        {game.status === 'playing' && game.currentTurn && (
          <span className={styles.turnStone} aria-hidden="true">
            <Disc color={game.currentTurn} small />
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
              ? `${STONE_LABEL[game.winner]} ${nickname(game.winner)}님의 승리예요.`
              : '두 사람 모두 다섯 돌을 잇지 못했어요.'}{' '}
            적용 규칙: {ruleLabel(game.allowDoubleThree)}
          </p>
          {finishedActions}
        </section>
      )}
      {error && room.status === 'playing' && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      <OmokBoard
        board={game.board}
        lastMove={game.lastMove}
        winningLine={game.winningLine}
        enabled={canMove && !pending}
        onPlay={position => void play(position)}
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
        <summary>오목, 어떻게 두나요?</summary>
        <ul>
          <li>흑이 먼저 두고, 백과 번갈아 교차점에 한 수씩 둡니다.</li>
          <li>가로·세로·대각선으로 내 돌 다섯 개를 먼저 이으면 이겨요.</li>
          <li>여섯 개 이상 이어진 장목은 둘 수 있지만 승리로 치지 않아요.</li>
          <li>
            쌍삼 금지 판에서는 한 수로 열린 3을 두 개 이상 만들 수 없어요. 흑백 모두 같아요. 다만 그
            수로 다섯 개가 완성되면 승리가 우선이에요.
          </li>
          <li>4-4, 4-3은 언제나 둘 수 있어요.</li>
          <li>쌍삼 허용 여부는 매 판 흑이 첫 수 전에 정하고, 재대결하면 흑백을 바꿔요.</li>
          <li>판이 가득 차거나 더 둘 곳이 없으면 무승부예요.</li>
        </ul>
        <p id="omok-board-instructions">
          판에서 방향키로 이동하고 Enter 또는 Space로 돌을 놓을 수 있어요.
        </p>
      </details>
    </main>
  )
}
