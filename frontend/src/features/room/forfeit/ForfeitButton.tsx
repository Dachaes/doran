import { useState } from 'react'
import { roomApi } from '../api/roomApi'
import { RoomDialog } from '../components/RoomDialog'
import { useGameMutation } from '../hooks/useGameMutation'
import { useSubmitLock } from '../hooks/useSubmitLock'
import type { Room, RoomSession } from '../types'
import styles from './ForfeitButton.module.scss'

interface ForfeitButtonProps {
  room: Room
  session: RoomSession
  connected: boolean
  leaving: boolean
}

// 모든 게임 화면이 함께 쓰는 "기권하기" 버튼입니다. 진행 중인 판에서만 보입니다.
// 실수로 누르는 일을 막기 위해 확인창을 거친 뒤 서버에 기권을 요청합니다.
// 기권이 처리되면 서버가 방을 finished로 바꾸므로, 각 게임은 정상 종료와 같은 결과 화면과 재대결 버튼을 보여 줍니다.
export function ForfeitButton({ room, session, connected, leaving }: ForfeitButtonProps) {
  const [confirming, setConfirming] = useState(false)
  // 결과는 응답과 WebSocket 양쪽으로 들어옵니다. 실패하면 공통 mutation이 최신 상태를 한 번 확인합니다.
  const forfeit = useGameMutation(room.code, session, (gameNumber: number) =>
    roomApi.forfeit(room.code, session, gameNumber),
  )
  const submit = useSubmitLock()

  // 끝난 판·닫힌 방에서는 기권할 것이 없으므로 버튼을 그리지 않습니다.
  // 훅은 항상 같은 순서로 호출되어야 하므로 이 확인은 훅 호출 뒤에 둡니다.
  if (room.status !== 'playing') {
    return null
  }

  // 내 연결이 끊겼거나 방을 나가는 중이면 요청을 보낼 수 없습니다. 상대 연결은 확인하지 않습니다.
  const disabled = !connected || leaving || forfeit.isPending
  // 지금 판에서 보낸 요청의 오류만 보여 줍니다. 재대결로 판이 바뀌면 지난 오류는 숨깁니다.
  const error = forfeit.variables === room.gameNumber ? forfeit.error : null

  function confirm() {
    setConfirming(false)
    void submit(() => forfeit.mutateAsync(room.gameNumber))
  }

  return (
    <div className={styles.forfeit}>
      <button
        type="button"
        className={styles.button}
        disabled={disabled}
        onClick={() => setConfirming(true)}
      >
        {forfeit.isPending ? '기권하는 중…' : '기권하기'}
      </button>
      {error && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {confirming && (
        <RoomDialog
          title="기권할까요?"
          message="기권하면 이번 판은 바로 패배로 끝나요. 결과 화면에서 재대결을 요청할 수 있어요."
          confirmLabel="기권하기"
          cancelLabel="계속하기"
          danger
          onConfirm={confirm}
          onCancel={() => setConfirming(false)}
        />
      )}
    </div>
  )
}
