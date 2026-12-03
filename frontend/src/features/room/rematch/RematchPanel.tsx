import { useState } from 'react'
import type { Room, RoomSession } from '../types'
import { roomApi } from '../api/roomApi'
import { useGameMutation } from '../hooks/useGameMutation'
import { useSubmitLock } from '../hooks/useSubmitLock'
import styles from './RematchPanel.module.scss'
import { allPlayersConnected, closedRoomMessage } from '../recovery/recoveryState'
import { gameInfo } from '../model/gameType'
import { GameChangeDialog } from '../gameChange/GameChangeDialog'
import { useConfirmGameChange } from '../gameChange/useConfirmGameChange'

interface RematchPanelProps {
  room: Room
  session: RoomSession
  connected: boolean
  closed: boolean
  leaving: boolean
  onLobby: () => void
}

// 각 게임의 결과 화면에서 공통으로 사용하는 재대결 / 게임 변경 / 로비 이동 버튼입니다.
// 한 번에 하나의 흐름만 진행합니다.
// - 재대결 요청이 있는 동안에는 게임 변경을 누를 수 없습니다. 상대가 요청했다면 수락하거나 거절합니다.
// - 누군가 게임을 고르는 동안에는 두 사람 모두 재대결을 요청할 수 없습니다.
// 버튼을 막는 조건은 화면 안내용이며, 같은 규칙을 서버가 다시 검사합니다.
export function RematchPanel({
  room,
  session,
  connected,
  closed,
  leaving,
  onLobby,
}: RematchPanelProps) {
  // 상대의 동의는 기존 WebSocket 경로로 들어옵니다. 실패하면 공통 mutation이 최신 상태를 한 번 확인합니다.
  const rematch = useGameMutation(room.code, session, (ready: boolean) =>
    roomApi.rematch(room.code, session, room.gameNumber, ready),
  )
  const decline = useGameMutation(room.code, session, () =>
    roomApi.declineRematch(room.code, session, room.gameNumber),
  )
  const choose = useGameMutation(room.code, session, (choosing: boolean) =>
    roomApi.gameChange(room.code, session, room.gameNumber, choosing),
  )
  const confirm = useConfirmGameChange(room.code, session, room.gameNumber)
  const submit = useSubmitLock()

  const ready = room.rematchReadyPlayerIds.includes(session.playerId)
  const opponent = room.players.find(player => player.playerId !== session.playerId)
  const opponentReady = !!opponent && room.rematchReadyPlayerIds.includes(opponent.playerId)
  const bothConnected = allPlayersConnected(room)
  const opponentConnected =
    !!opponent && !!room.presence.find(player => player.playerId === opponent.playerId)?.connected
  const chooser = room.gameChooserPlayerId ?? null
  const choosing = chooser === session.playerId
  const opponentChoosing = !!opponent && chooser === opponent.playerId
  const pending = rematch.isPending || decline.isPending || choose.isPending || confirm.isPending

  // "상대가 게임 변경을 취소했어요" 안내는 서버에 따로 저장하지 않고, 고르던 상대가 연결된 채로
  // 주도권을 놓은 순간을 보고 표시합니다. 연결이 끊겨 풀린 경우는 기존의 연결 안내를 보여 줍니다.
  // 렌더링 중에 이전 값과 비교해 상태를 바꾸는 React 권장 방식(이전 props 기억하기)을 씁니다.
  const [seenChooser, setSeenChooser] = useState(chooser)
  const [changeCancelled, setChangeCancelled] = useState(false)
  if (seenChooser !== chooser) {
    setSeenChooser(chooser)
    setChangeCancelled(
      chooser === null && !!opponent && seenChooser === opponent.playerId && opponentConnected,
    )
  }

  const base = !connected || closed || leaving || pending
  const rematchDisabled = base || (!ready && !bothConnected) || chooser !== null
  const changeDisabled = base || !bothConnected || ready || opponentReady || chooser !== null

  // 버튼을 두 번 빠르게 눌러도 한 요청만 보냅니다. 새 동작을 시작하면 이전 동작의 오류 문구는 지웁니다.
  // 오류는 아래 alert에 표시합니다.
  function run(action: () => Promise<unknown>) {
    for (const mutation of [rematch, decline, choose]) {
      mutation.reset()
    }
    void submit(action)
  }

  // 방 종료와 연결 문제를 먼저 안내하고, 정상 연결일 때만 재대결·게임 변경 상태를 표시합니다.
  let message = '한 판 더 할까요? 두 사람이 동의하면 시작해요.'
  if (closed) {
    message =
      room.closeReason === 'left'
        ? '상대가 로비로 돌아갔어요. 새 방에서 다시 만나요.'
        : closedRoomMessage(room.closeReason)
  } else if (!connected) {
    message = '다시 연결되면 재대결을 요청할 수 있어요.'
  } else if (!bothConnected) {
    message = '상대가 다시 연결되면 재대결을 시작할 수 있어요.'
  } else if (choosing) {
    message = '다음 게임을 고르고 있어요.'
  } else if (opponentChoosing) {
    message = `${opponent?.nickname}님이 게임을 고르는 중…`
  } else if (ready) {
    message = '상대방의 응답을 기다리고 있어요.'
  } else if (opponentReady) {
    message = `${opponent?.nickname}님이 재대결을 요청했어요.`
  } else if (changeCancelled) {
    message = `${opponent?.nickname}님이 게임 변경을 취소했어요.`
  } else if (opponent && room.rematchDeclinedPlayerId === opponent.playerId) {
    message = `${opponent.nickname}님이 재대결을 거절했어요.`
  } else if (room.rematchDeclinedPlayerId === session.playerId) {
    message = '재대결 요청을 거절했어요.'
  }

  let readyLabel = '재대결 요청'
  if (rematch.isPending) {
    readyLabel = '처리 중…'
  } else if (ready) {
    readyLabel = '요청 취소'
  } else if (opponentReady) {
    readyLabel = '재대결 수락'
  }

  const error = rematch.error ?? decline.error ?? choose.error

  return (
    <div className={styles.panel}>
      <p className={styles.message} role="status">
        {message}
      </p>
      {/* 재대결이 어떻게 시작되는지는 게임마다 다릅니다. 문구는 gameType.ts의 rematchHint에 모여 있습니다. */}
      {!closed && <p className={styles.help}>{gameInfo[room.gameType].rematchHint}</p>}
      {error && !closed && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      <div className={styles.buttons}>
        {!closed && (
          <button
            type="button"
            className={styles.primary}
            disabled={rematchDisabled}
            onClick={() => run(() => rematch.mutateAsync(!ready))}
          >
            {readyLabel}
          </button>
        )}
        {/* 상대가 재대결을 요청했다면 수락 옆에 거절을 둡니다. 거절하면 두 사람 모두 결과 화면에 남습니다. */}
        {!closed && opponentReady && !ready && (
          <button
            type="button"
            className={styles.secondary}
            disabled={base}
            onClick={() => run(() => decline.mutateAsync())}
          >
            {decline.isPending ? '처리 중…' : '거절'}
          </button>
        )}
        {!closed && (
          <button
            type="button"
            className={styles.secondary}
            disabled={changeDisabled}
            onClick={() => run(() => choose.mutateAsync(true))}
          >
            {choose.isPending && !choosing ? '처리 중…' : '게임 변경'}
          </button>
        )}
        <button
          type="button"
          className={styles.secondary}
          disabled={leaving || pending}
          onClick={onLobby}
        >
          {leaving ? '돌아가는 중…' : '로비로 돌아가기'}
        </button>
      </div>
      {/* 서버가 나를 고르는 사람으로 정했을 때만 팝업을 띄웁니다. 새로고침하면 연결이 한 번 끊겨 서버가 주도권을 놓으므로 팝업도 닫힙니다. */}
      {choosing && connected && !closed && (
        <GameChangeDialog
          current={room.gameType}
          pending={choose.isPending || confirm.isPending}
          error={(confirm.error ?? choose.error)?.message ?? null}
          onCancel={() => {
            confirm.reset()
            void submit(() => choose.mutateAsync(false))
          }}
          onConfirm={gameType => {
            choose.reset()
            void submit(() => confirm.mutateAsync(gameType))
          }}
        />
      )}
    </div>
  )
}
