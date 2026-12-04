import { PlayerPanel } from '../board/components/PlayerPanel'
import { TurnBoardGame } from '../board/components/TurnBoardGame'
import { useBoardMove } from '../board/hooks/useBoardMove'
import { boardResult, turnBoardMessage } from '../board/model'
import type { GameProps } from '../room/game/types'
import { ConnectFourBoard } from './components/ConnectFourBoard'
import { Piece } from './components/Piece'
import { PIECE_LABEL } from './model'
import type { ConnectFourState } from './types'
import { forfeitMessage } from '../room/forfeit/forfeit'

// 다른 게임과 같은 방 문맥을 받아 참가자·안내·판·결과를 공통 화면 틀(TurnBoardGame)에 채웁니다.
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
  forfeitAction,
}: GameProps<ConnectFourState>) {
  const players = room.players
  const me = players.find(player => player.playerId === session.playerId)!
  const nickname = (color: ConnectFourState['currentTurn']) =>
    players.find(player => player.color === color)?.nickname ?? '친구'
  // 연결된 진행 중 판에서 내 차례일 때만 열을 고를 수 있습니다.
  const active =
    room.status === 'playing' && game.status === 'playing' && connected && bothConnected && !leaving
  const myTurn = game.currentTurn === me.color
  const canMove = active && myTurn
  // 열만 보내면 서버가 말이 놓일 행을 정합니다.
  const { play, pending, error } = useBoardMove(room, session, canMove)
  const finished = game.status === 'finished'
  // 기권으로 끝난 판이면 승리 이유 대신 누가 기권했는지 알려 줍니다.
  const forfeit = forfeitMessage(room, me.playerId)

  const message = turnBoardMessage({
    finished: finished
      ? forfeit
        ? forfeit
        : game.winner
          ? `${nickname(game.winner)}님이 네 개를 먼저 이었어요.`
          : '판이 가득 차 무승부예요.'
      : null,
    closed: room.status === 'closed',
    connected,
    bothConnected,
    playing: myTurn
      ? '내 차례예요. 말을 떨어뜨릴 열을 고르세요.'
      : `${nickname(game.currentTurn)}님의 차례예요.`,
  })

  return (
    <TurnBoardGame
      ariaLabel="커넥트 4 온라인 대전"
      eyebrow="둘이서, 네 개 잇기"
      title="커넥트 4"
      gameNumber={room.gameNumber}
      players={
        <PlayerPanel
          players={players}
          currentTurn={game.status === 'playing' ? game.currentTurn : null}
          myPlayerId={me.playerId}
          colorLabels={PIECE_LABEL}
          renderPiece={color => <Piece color={color} small />}
        />
      }
      turnPiece={
        game.status === 'playing' && game.currentTurn ? (
          <Piece color={game.currentTurn} small />
        ) : null
      }
      message={message}
      result={
        finished
          ? {
              title: boardResult(game.winner, me.color).title,
              description: game.winner
                ? `${forfeit ? `${forfeit} ` : ''}${PIECE_LABEL[game.winner]} ${nickname(game.winner)}님의 승리예요.`
                : '두 사람 모두 네 개를 잇지 못했어요.',
            }
          : null
      }
      finishedActions={finishedActions}
      error={room.status === 'playing' ? error : null}
      board={
        <ConnectFourBoard
          board={game.board}
          lastMove={game.lastMove}
          winningLine={game.winningLine}
          myColor={me.color}
          enabled={canMove && !pending}
          onDrop={col => void play({ col })}
        />
      }
      showLeave={game.status === 'playing' && room.status !== 'closed'}
      forfeitAction={forfeitAction}
      leaving={leaving}
      onLeave={onLeave}
      rules={
        <>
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
        </>
      }
    />
  )
}
