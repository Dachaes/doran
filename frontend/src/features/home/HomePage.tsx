import { useState, type FormEvent } from 'react'
import { RoomHeader } from '../room/components/RoomHeader'
import { navigate } from '../room/model/navigation'
import { gameTypes } from '../room/model/gameType'
import { ResumeRoom } from '../room/recovery/ResumeRoom'
import { GameCards } from './components/GameCards'
import styles from './HomePage.module.scss'

// 계정 조회 없이 게임을 선택합니다. 같은 탭에 남은 참가 정보로 방에 복귀할 수 있습니다.
export function HomePage() {
  const [inviteCode, setInviteCode] = useState('')
  const [inviteError, setInviteError] = useState<string | null>(null)

  // 번호만 받아도 초대번호 주소(/room/{코드})에서 서버가 게임 종류를 확인해 그 게임의 방으로 보냅니다.
  function enterInvite(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const code = inviteCode.trim().toUpperCase()
    if (!/^[A-HJ-NP-Z2-9]{6}$/.test(code)) {
      setInviteError('초대번호 6자리를 확인해 주세요.')
      return
    }
    navigate(`/room/${code}`)
  }

  return (
    <div>
      <RoomHeader label="게임 둘러보기" />
      <main className={styles.home}>
        <p className={styles.eyebrow}>도란도란, 소중한 사람과 함께</p>
        <h1>오늘은 무엇을 할까요?</h1>
        <form className={styles.invite} onSubmit={enterInvite}>
          <label htmlFor="invite-code">초대번호로 방 입장</label>
          <div className={styles.inviteFields}>
            <input
              id="invite-code"
              name="inviteCode"
              value={inviteCode}
              onChange={event => {
                setInviteCode(event.target.value)
                setInviteError(null)
              }}
              placeholder="초대번호 6자리"
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              aria-invalid={!!inviteError}
              aria-describedby={inviteError ? 'invite-code-error' : undefined}
            />
            <button type="submit">입장하기</button>
          </div>
          {inviteError && (
            <p id="invite-code-error" className={styles.inviteError} role="alert">
              {inviteError}
            </p>
          )}
        </form>
        {/* 게임마다 참가 중이던 방이 있으면 복귀 카드를 보여 줍니다. 게임 목록 순서를 따릅니다. */}
        <div className={styles.recovery}>
          {gameTypes.map(gameType => (
            <ResumeRoom key={gameType} gameType={gameType} />
          ))}
        </div>
        <GameCards />
      </main>
    </div>
  )
}
