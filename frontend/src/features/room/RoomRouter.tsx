import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { RoomEntry } from './components/RoomEntry'
import { navigate, usePathname } from './model/navigation'
import { saveSession } from './model/session'
import { RoomPage } from './RoomPage'
import type { Admission } from './types'
import styles from './RoomPage.module.scss'
import { HomePage } from '../home/HomePage'
import { useServerHealth } from '../health/useServerHealth'
import { roomApi } from './api/roomApi'
import { admissionSession, gameTypes, isGameType, lobbyPath, roomPath } from './model/gameType'

// 별도 라우팅 라이브러리 없이 홈, 게임별 로비, 초대받은 방의 URL을 구분합니다.
export function RoomRouter() {
  const pathname = usePathname()
  // 브라우저가 sessionStorage를 차단해도 현재 화면에서는 입장을 이어가도록 메모리에도 보관합니다.
  const [created, setCreated] = useState<Admission | null>(null)
  // 서버가 생성하는 6자리 코드만 허용합니다. I/O/0/1처럼 헷갈리는 문자는 제외합니다.
  // 게임 ID 자리는 넓게 받은 뒤 isGameType으로 확인해, 게임 목록을 정규식에 다시 적지 않습니다.
  const match = /^\/games\/([a-z-]+)\/room\/([A-HJ-NP-Z2-9]{6})\/?$/i.exec(pathname)
  const roomType = match?.[1].toLowerCase()
  // /games/<게임 ID> 주소이면 그 게임의 방 만들기 화면입니다.
  const lobbyType = gameTypes.find(gameType => pathname === lobbyPath(gameType))
  // 게임 종류 없이 방 코드만 있는 주소입니다. 홈의 "초대번호로 방 입장"과 예전 초대 링크가 씁니다.
  const invite = /^\/room\/([A-HJ-NP-Z2-9]{6})\/?$/i.exec(pathname)
  // 홈 또는 게임 로비에 처음 들어오면 서버 상태를 한 번 확인합니다.
  // 잠든 서버를 방 만들기 전에 미리 깨우려는 목적이며, 결과는 ['server-health'] 캐시에 남습니다.
  useServerHealth(pathname === '/' || !!lobbyType)

  // 이전 방 생성 응답을 비우고 닉네임 입력 화면으로 돌아갑니다.
  function home() {
    setCreated(null)
    navigate('/')
  }

  // 생성 성공 응답의 비밀 토큰은 저장소에 보관하고, URL에는 방 코드만 넣습니다.
  function admitted(admission: Admission) {
    saveSession(admission.room.code, admissionSession(admission))
    setCreated(admission)
    navigate(roomPath(admission.room.gameType, admission.room.code))
  }

  // RoomPage의 key가 달라지면 이전 방의 React 상태를 버리고 새 방 상태로 시작합니다.
  if (pathname === '/') {
    return <HomePage />
  }
  if (lobbyType) {
    return <RoomEntry key={lobbyType} gameType={lobbyType} onAdmitted={admitted} />
  }
  if (match && isGameType(roomType)) {
    const code = match[2].toUpperCase()
    return (
      <RoomPage
        key={`${roomType}:${code}`}
        code={code}
        gameType={roomType}
        initialSession={
          created?.room.code === code && created.room.gameType === roomType
            ? admissionSession(created)
            : undefined
        }
        onHome={home}
      />
    )
  }
  if (invite) {
    return <InviteCodeRoom code={invite[1].toUpperCase()} onHome={home} />
  }
  return (
    <main className={styles.state}>
      <h2>올바른 초대 링크가 아니에요</h2>
      <p>친구에게 링크를 다시 받거나 새 방을 만들어 주세요.</p>
      <button type="button" onClick={home}>
        새 방 만들기
      </button>
    </main>
  )
}

// 초대번호만 아는 주소는 서버가 확인한 게임 종류의 방 주소로 바꿔 이동합니다.
function InviteCodeRoom({ code, onHome }: { code: string; onHome: () => void }) {
  const preview = useQuery({
    queryKey: ['invite-lookup', code],
    queryFn: ({ signal }) => roomApi.lookupInvite(code, signal),
    retry: false,
  })
  useEffect(() => {
    if (preview.data) {
      navigate(roomPath(preview.data.gameType, code), true)
    }
  }, [preview.data, code])
  return (
    <main className={styles.state}>
      {preview.error ? (
        <>
          <h2>방을 확인할 수 없어요</h2>
          <p role="alert">{preview.error.message}</p>
          <button type="button" onClick={onHome}>
            로비로 돌아가기
          </button>
        </>
      ) : (
        <p role="status">초대받은 게임을 확인하는 중…</p>
      )}
    </main>
  )
}
