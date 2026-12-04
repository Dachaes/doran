import { useState } from 'react'
import { Disc } from '../board/components/Disc'
import { PlayerPanel } from '../board/components/PlayerPanel'
import { TurnBoardGame } from '../board/components/TurnBoardGame'
import { useBoardMove } from '../board/hooks/useBoardMove'
import { STONE_LABEL, turnBoardMessage } from '../board/model'
import { forfeitMessage } from '../room/forfeit/forfeit'
import type { GameProps } from '../room/game/types'
import { Board } from './components/Board'
import { HintToggle } from './components/HintToggle'
import { OthelloScores } from './components/OthelloScores'
import { ScoreBoard } from './components/ScoreBoard'
import { getGameResult, getLegalMoves, getScore } from './model'
import type { OthelloState } from './types'

// 다른 판 게임과 같은 방 문맥을 받아 참가자·점수·판·결과를 공통 화면 틀(TurnBoardGame)에 채웁니다.
// 차례, 뒤집기, 자동 패스, 승패는 모두 서버가 보낸 최신 상태를 그대로 표시합니다.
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
  const nickname = (color: OthelloState['currentTurn']) =>
    players.find(player => player.color === color)?.nickname ?? '친구'
  const roomClosed = room.status === 'closed'
  const finished = game.status === 'finished'
  // 연결된 진행 중 판에서 내 차례일 때만 둘 수 있습니다.
  const myTurn = game.currentTurn === me.color
  const canMove = room.status === 'playing' && myTurn && connected && bothConnected && !leaving
  const { play, pending, error } = useBoardMove(room, session, canMove)
  const [showHints, setShowHints] = useState(true)
  const score = getScore(game.board)
  // 둘 수 없을 때는 가능한 수를 빈 배열로 전달해 보드 클릭도 함께 비활성화합니다.
  const legalMoves =
    canMove && !pending && game.currentTurn ? getLegalMoves(game.board, game.currentTurn) : []

  // 점수판의 차례 자리에는 진행이 멈춘 이유를 우선해서 보여 줍니다.
  let activityLabel: string | undefined
  if (roomClosed) {
    activityLabel = '게임 종료'
  } else if (!connected) {
    activityLabel = '연결 복구 중'
  } else if (!bothConnected) {
    activityLabel = '게임 일시정지'
  }

  // 승패는 서버가 정한 winner를 그대로 보여 줍니다. 기권으로 끝난 판도 서버가 기권하지 않은 색을 승자로 보냅니다.
  // 기권 여부는 안내 문구에만 씁니다.
  const forfeit = forfeitMessage(room, me.playerId)
  const result = finished ? getGameResult(game, me.color) : null
  const passMessage = game.passedPlayer
    ? `${STONE_LABEL[game.passedPlayer]}이 둘 곳이 없어 자동으로 패스했어요. `
    : ''
  const message = turnBoardMessage({
    finished: result
      ? (forfeit ??
        (result.winner === null
          ? '두 사람의 돌 개수가 같아 무승부예요.'
          : `${nickname(result.winner)}님이 돌을 더 많이 놓았어요.`))
      : null,
    closed: roomClosed,
    connected,
    bothConnected,
    playing: `${passMessage}${myTurn ? '내 차례예요. 돌을 놓을 자리를 고르세요.' : `${nickname(game.currentTurn)}님의 차례예요.`}`,
  })

  return (
    <TurnBoardGame
      ariaLabel="오델로 온라인 대전"
      eyebrow="둘이서, 돌 뒤집기"
      title="오델로"
      gameNumber={room.gameNumber}
      players={
        <>
          <PlayerPanel
            players={players}
            currentTurn={game.status === 'playing' ? game.currentTurn : null}
            myPlayerId={me.playerId}
          />
          <ScoreBoard
            score={score}
            currentTurn={game.currentTurn}
            myColor={me.color}
            activityLabel={game.status === 'playing' ? activityLabel : undefined}
          />
        </>
      }
      turnPiece={
        game.status === 'playing' && game.currentTurn ? (
          <Disc color={game.currentTurn} small />
        ) : null
      }
      message={message}
      result={
        result
          ? {
              title: result.title,
              description:
                result.winner === null
                  ? '두 사람의 돌 개수가 같아요.'
                  : `${STONE_LABEL[result.winner]} ${nickname(result.winner)}님의 승리예요.`,
              details: (
                <OthelloScores
                  score={result.score}
                  players={players}
                  myPlayerId={me.playerId}
                  note={forfeit ?? '두 사람 모두 둘 곳이 없어 게임이 끝났어요.'}
                />
              ),
            }
          : null
      }
      finishedActions={finishedActions}
      error={room.status === 'playing' ? error : null}
      board={
        <Board
          board={game.board}
          legalMoves={legalMoves}
          lastMove={game.lastMove}
          showHints={showHints}
          onPlay={position => void play(position)}
        />
      }
      showLeave={game.status === 'playing' && !roomClosed}
      actions={<HintToggle checked={showHints} onToggle={() => setShowHints(value => !value)} />}
      forfeitAction={forfeitAction}
      leaving={leaving}
      onLeave={onLeave}
      rules={
        <>
          <summary>오델로, 어떻게 두나요?</summary>
          <ul>
            <li>흑이 먼저 두고, 백과 번갈아 한 수씩 둡니다.</li>
            <li>
              상대 돌을 내 돌 사이에 가로·세로·대각선으로 끼우면 뒤집을 수 있어요. 한 개 이상 뒤집는
              곳에만 둘 수 있습니다.
            </li>
            <li>둘 곳이 없으면 자동으로 차례를 넘깁니다. 둘 수 있다면 패스할 수 없어요.</li>
            <li>두 사람 모두 둘 수 없으면 종료! 보드에 돌이 더 많은 쪽이 이깁니다.</li>
            <li>재대결하면 흑백을 바꿔, 직전 판의 백이 먼저 둬요.</li>
          </ul>
          <p id="othello-board-instructions">
            보드에서 방향키로 이동하고 Enter 또는 Space로 돌을 놓을 수 있어요.
          </p>
        </>
      }
    />
  )
}
