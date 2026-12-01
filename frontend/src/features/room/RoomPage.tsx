import { useState } from 'react'
import { RoomHeader } from './components/RoomHeader'
import { isTerminalError } from './api/request'
import { RoomEntry } from './components/RoomEntry'
import { WaitingRoom } from './components/WaitingRoom'
import { ConnectionStatus } from './components/ConnectionStatus'
import { useRoom } from './hooks/useRoom'
import { readSession, saveSession } from './model/session'
import { useReturnToLobby } from './lobby/useReturnToLobby'
import { RoomGame } from './game/RoomGame'
import { RecoveryNotice } from './recovery/RecoveryNotice'
import { allPlayersConnected } from './recovery/recoveryState'
import type { Admission, GameType, RoomSession } from './types'
import { admissionSession } from './model/gameType'
import styles from './RoomPage.module.scss'

// 방 코드와 기존 참가 정보를 받아, 입장 전/후 화면을 결정하는 페이지의 입력값입니다.
interface RoomPageProps {
  gameType: GameType
  code: string
  initialSession?: RoomSession
  onHome: () => void
}

// 참가 정보가 없으면 닉네임 폼, 있으면 인증이 필요한 방 화면을 보여줍니다.
export function RoomPage({ code, gameType, initialSession, onHome }: RoomPageProps) {
  // 초기화 함수로 읽으므로 매 렌더마다 저장소에 접근하지 않습니다.
  const [session, setSession] = useState<RoomSession | null>(
    () => initialSession ?? readSession(code, gameType),
  )

  // 링크 입장 성공 후 조회/착수 요청에 사용할 참가 ID와 토큰을 보관합니다.
  function admitted(admission: Admission) {
    const next = admissionSession(admission)
    saveSession(code, next)
    setSession(next)
  }

  if (!session) {
    return <RoomEntry code={code} gameType={gameType} onAdmitted={admitted} />
  }
  return <ConnectedRoom code={code} session={session} onHome={onHome} />
}

// 서버의 실시간 상태와 화면 전환을 조합하는 인증된 참가자용 화면입니다.
// 분리된 컴포넌트이므로 참가 여부에 따라 훅을 조건부로 호출하지 않아도 됩니다.
function ConnectedRoom({
  code,
  session,
  onHome,
}: {
  code: string
  session: RoomSession
  onHome: () => void
}) {
  const { connection, room } = useRoom(code, session)
  const lobby = useReturnToLobby(code, session, room, onHome)
  // 닉네임이 아닌 서버 발급 playerId로 자신의 참가 정보를 찾습니다.
  const me = room?.players.find(player => player.playerId === session.playerId)
  // 화면 전체를 막는 오류는 실시간 연결에서만 옵니다. 방 상태를 따로 조회하는 요청이 없기 때문입니다.
  const roomError = connection.error
  const terminal = isTerminalError(roomError) || (connection.status === 'closed' && !!roomError)
  const bothConnected = !!room && allPlayersConnected(room)
  // 대기실과 게임 종류에 맞는 화면을 선택합니다. 연결·퇴장 로직은 모든 게임이 공유합니다.
  function renderGame() {
    if (!room || !me) {
      return null
    }
    const onLeave = () => void lobby.returnToLobby()

    if (room.status === 'waiting') {
      return (
        <WaitingRoom
          code={code}
          host={me}
          gameType={room.gameType}
          onLeave={onLeave}
          leaving={lobby.pending}
        />
      )
    }

    return (
      <RoomGame
        key={room.gameNumber}
        room={room}
        session={session}
        connected={connection.status === 'connected' && !terminal}
        bothConnected={bothConnected}
        serverOffset={connection.serverOffset}
        send={connection.send}
        leaving={lobby.pending}
        onLeave={onLeave}
      />
    )
  }

  return (
    <div className={styles.page}>
      <RoomHeader code={code} />
      {/* 참가 권한 상실/방 종료와 일시적인 통신 오류를 구분하여 안내합니다. */}
      {terminal ? (
        <main className={styles.state}>
          <h2>이 방에 참여할 수 없어요</h2>
          <p role="alert">{roomError?.message}</p>
          <button type="button" onClick={lobby.goToLobby}>
            로비로 돌아가기
          </button>
        </main>
      ) : (
        <>
          <ConnectionStatus status={connection.status} onRetry={connection.retry} />
          {room && (
            <RecoveryNotice
              room={room}
              status={connection.status}
              serverOffset={connection.serverOffset}
              onLobby={lobby.goToLobby}
            />
          )}
          {lobby.error && (
            <p className={styles.notice} role="alert">
              {lobby.error.message}
            </p>
          )}
          {!room && (
            <main className={styles.state} role="status">
              방에 연결하는 중…
            </main>
          )}
          {/* 상대가 입장해 서버 상태가 playing으로 바뀌면 대기실에서 보드로 전환됩니다. */}
          {renderGame()}
        </>
      )}
    </div>
  )
}
