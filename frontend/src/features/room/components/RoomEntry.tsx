import type { ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import { RoomHeader } from './RoomHeader'
import { Disc } from '../../othello/components/Disc'
import { roomApi } from '../api/roomApi'
import { isTerminalError } from '../api/request'
import { navigate } from '../model/navigation'
import type { Admission, GameType } from '../types'
import { MoleIcon } from '../../mole/components/MoleIcon'
import { BellIcon } from '../../bell/components/BellIcon'
import { PongIcon } from '../../pong/components/PongIcon'
import { MemoryIcon } from '../../memory/components/MemoryIcon'
import { OmokIcon } from '../../omok/components/OmokIcon'
import { SnakeIcon } from '../../snake/components/SnakeIcon'
import { ConnectFourIcon } from '../../connect-four/components/ConnectFourIcon'
import { gameInfo } from '../model/gameType'
import { NicknameForm } from './NicknameForm'
import styles from './RoomEntry.module.scss'
import { ResumeRoom } from '../recovery/ResumeRoom'

// 입장 화면 맨 위의 게임 그림입니다. 오셀로는 흑돌·백돌 한 쌍, 나머지 게임은 각자의 아이콘을 보여 줍니다.
// Record<GameType, …>이므로 새 게임의 그림이 빠지면 빌드 오류가 납니다.
const entryIcons: Record<GameType, ReactNode> = {
  othello: (
    <>
      <Disc color="black" />
      <Disc color="white" />
    </>
  ),
  'whack-a-mole': <MoleIcon className={styles.moleIcon} />,
  'timing-bell': <BellIcon className={styles.moleIcon} />,
  pong: <PongIcon className={styles.moleIcon} />,
  'card-match': <MemoryIcon className={styles.moleIcon} />,
  omok: <OmokIcon className={styles.moleIcon} />,
  snake: <SnakeIcon className={styles.moleIcon} />,
  'connect-four': <ConnectFourIcon className={styles.moleIcon} />,
}

// code가 없으면 방 생성, 있으면 초대받은 방 입장 화면으로 동작합니다.
export function RoomEntry({
  code,
  gameType,
  onAdmitted,
}: {
  code?: string
  gameType: GameType
  onAdmitted: (admission: Admission) => void
}) {
  // 아직 토큰이 없으므로 공개 정보만 조회합니다. 대기 중 다른 사람이 먼저 입장할 수도 있어
  // 3초마다 갱신하며, code가 없는 생성 화면에서는 enabled=false로 조회를 생략합니다.
  const preview = useQuery({
    queryKey: ['room-preview', gameType, code],
    queryFn: ({ signal }) => roomApi.preview(code!, gameType, signal),
    enabled: !!code,
    retry: false,
    refetchInterval: query => (isTerminalError(query.state.error) ? false : 3000),
  })
  // 조회가 끝나기 전이나 오류/정원 초과 상태에서는 입장 폼을 보여주지 않습니다.
  // 대기실이어도 두 사람이 이미 들어와 준비 중이면 정원이 찬 방입니다.
  const full = preview.data && (preview.data.status !== 'waiting' || preview.data.playerCount >= 2)
  const ready = !code || (preview.data && !preview.isError && !full)
  // 게임 이름과 안내 문구는 gameType.ts의 gameInfo 한 곳에서 읽습니다.
  const info = gameInfo[gameType]

  // API의 성공 응답은 부모에게 넘깁니다. 예외는 NicknameForm이 받아 입력 오류로 표시합니다.
  async function enter(nickname: string) {
    onAdmitted(
      code
        ? await roomApi.join(code, nickname, gameType)
        : await roomApi.create(nickname, gameType),
    )
  }

  return (
    <div className={styles.page}>
      <RoomHeader code={code} />
      <main className={styles.card}>
        <div className={styles.discs} aria-hidden="true">
          {entryIcons[gameType]}
        </div>
        <p className={styles.eyebrow}>{code ? `둘이서, ${info.name}` : `${info.name} 로비`}</p>
        <h2>{code ? '친구가 기다리고 있어요' : '우리, 한 판 놀까요?'}</h2>
        {!code && <p className={styles.code}>{info.lobbyHint}</p>}
        <p className={styles.description}>
          {code ? `${preview.data?.hostNickname ?? '친구'}님의 방에 입장해요.` : ''}
        </p>
        {code && (
          <p className={styles.code}>
            방 코드 <strong>{code}</strong> · {info.inviteHint}
          </p>
        )}

        {/* 로딩, 통신 오류, 정원 초과를 구분해 사용자가 다음 행동을 판단할 수 있게 합니다. */}
        {code && preview.isPending && (
          <p className={styles.message} role="status">
            방을 확인하는 중…
          </p>
        )}
        {preview.isError && (
          <div className={styles.message} role="alert">
            <p>{preview.error.message}</p>
            {!isTerminalError(preview.error) && (
              <button type="button" onClick={() => void preview.refetch()}>
                다시 확인
              </button>
            )}
          </div>
        )}
        {full && !preview.isError && (
          <p className={styles.message} role="alert">
            이미 두 사람이 참여한 방입니다.
          </p>
        )}
        {!code && <ResumeRoom gameType={gameType} />}
        {/* 방 상태 확인 후 바로 닉네임 폼을 표시합니다. 참가 인증은 입장 시 발급되는 토큰으로 처리합니다. */}
        {ready && (
          <NicknameForm submitLabel={code ? '방 입장하기' : '방 만들기'} onSubmit={enter} />
        )}
        <button type="button" className={styles.back} onClick={() => navigate('/')}>
          로비로 돌아가기
        </button>
        <p className={styles.footer}>각자의 기기에서 함께해요.</p>
      </main>
    </div>
  )
}
