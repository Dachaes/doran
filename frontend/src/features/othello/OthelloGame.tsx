import { useState } from 'react'
import { Board } from './components/Board'
import { GameActions } from './components/GameActions'
import { OthelloResult } from './components/OthelloResult'
import { PlayerPanel } from '../board/components/PlayerPanel'
import { RulesHelp } from './components/RulesHelp'
import { ScoreBoard } from './components/ScoreBoard'
import { STONE_LABEL } from '../board/model'
import { getLegalMoves, getScore, getWinner } from './model'
import { forfeitMessage, forfeitWinner } from '../room/forfeit/forfeit'
import type { OthelloState } from './types'
import type { GameProps } from '../room/game/types'
import { useOthelloInput } from './hooks/useOthelloInput'
import styles from './OthelloGame.module.scss'

// 다른 게임과 같은 방 문맥을 받아 화면과 입력 훅을 조합합니다.
export function OthelloGame({
  game,
  room,
  session,
  connected,
  bothConnected,
  onLeave,
  leaving,
  finishedActions,
  forfeitAction,
}: GameProps<OthelloState>) {
  const players = room.players
  const me = players.find(player => player.playerId === session.playerId)!
  const roomClosed = room.status === 'closed'
  const enabled =
    room.status === 'playing' &&
    game.currentTurn === me.color &&
    connected &&
    bothConnected &&
    !leaving
  const { play, pending, error } = useOthelloInput(room, session, enabled)
  const canPlay = enabled && !pending
  const gameNumber = room.gameNumber
  let activityLabel: string | undefined
  if (roomClosed) {
    activityLabel = '게임 종료'
  } else if (!connected) {
    activityLabel = '연결 복구 중'
  } else if (!bothConnected) {
    activityLabel = '게임 일시정지'
  }
  const [showHints, setShowHints] = useState(true)
  const score = getScore(game.board)
  // 내 차례가 아니면 가능한 수를 빈 배열로 전달해 보드 클릭도 함께 비활성화합니다.
  const legalMoves = canPlay && game.currentTurn ? getLegalMoves(game.board, game.currentTurn) : []
  // 기권으로 끝난 판은 돌 개수와 관계없이 기권하지 않은 사람의 색이 이깁니다.
  const forfeitNotice = forfeitMessage(room, me.playerId)
  const forfeitWinnerColor = forfeitWinner(room)?.color ?? null
  const winner = game.status === 'finished' ? (forfeitWinnerColor ?? getWinner(game.board)) : null
  const passMessage = game.passedPlayer
    ? `${STONE_LABEL[game.passedPlayer]}이 둘 곳이 없어 자동으로 패스했어요.`
    : ''
  // 화면의 차례/결과를 스크린리더도 전달받을 수 있도록 하나의 문장으로 만듭니다.
  const announcement = game.currentTurn
    ? `${passMessage} ${game.currentTurn === me.color ? '내 차례' : '상대 차례'}입니다.`
    : `게임 종료. ${forfeitNotice ?? ''} ${winner === 'draw' ? '무승부' : winner ? `${STONE_LABEL[winner]} 승리` : ''}.`

  return (
    <main className={styles.game} aria-label="오셀로 온라인 대전">
      <PlayerPanel players={players} currentTurn={game.currentTurn} myPlayerId={me.playerId} />
      <ScoreBoard
        score={score}
        currentTurn={game.currentTurn}
        myColor={me.color}
        activityLabel={game.status === 'playing' ? activityLabel : undefined}
      />
      {/* 시각적으로 숨겨도 접근성 트리에는 남습니다. 상태가 바뀌면 문장 전체를 읽습니다. */}
      <div role="status" aria-atomic="true" className={styles.srOnly}>
        {game.status === 'playing' && activityLabel ? activityLabel : announcement} 흑 {score.black}
        , 백 {score.white}.
      </div>
      {passMessage && <p className={styles.notice}>{passMessage}</p>}
      {game.status === 'finished' && (
        <OthelloResult
          board={game.board}
          players={players}
          me={me}
          gameNumber={gameNumber}
          actions={finishedActions}
          forfeit={
            forfeitWinnerColor && forfeitNotice
              ? { winner: forfeitWinnerColor, message: forfeitNotice }
              : null
          }
        />
      )}
      {error && (
        <p className={styles.notice} role="alert">
          {error.message}
        </p>
      )}
      <Board
        board={game.board}
        legalMoves={legalMoves}
        lastMove={game.lastMove}
        showHints={showHints}
        onPlay={position => void play(position)}
      />
      {/* 종료 후의 로비/재대결 버튼은 결과 카드에 모아 중복된 퇴장 버튼을 만들지 않습니다. */}
      {game.status === 'playing' && !roomClosed && (
        <GameActions
          showHints={showHints}
          onToggleHints={() => setShowHints(value => !value)}
          onLeave={onLeave}
          leaving={leaving}
          forfeitAction={forfeitAction}
        />
      )}
      <RulesHelp />
    </main>
  )
}
