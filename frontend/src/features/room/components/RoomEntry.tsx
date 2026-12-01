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
import { gameName } from '../model/gameType'
import { NicknameForm } from './NicknameForm'
import styles from './RoomEntry.module.scss'
import { ResumeRoom } from '../recovery/ResumeRoom'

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
  const full = preview.data && preview.data.status !== 'waiting'
  const ready = !code || (preview.data && !preview.isError && !full)
  const mole = gameType === 'whack-a-mole'
  const bell = gameType === 'timing-bell'
  const pong = gameType === 'pong'
  const memory = gameType === 'card-match'
  const omok = gameType === 'omok'
  const name = gameName(gameType)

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
          {omok ? (
            <OmokIcon className={styles.moleIcon} />
          ) : memory ? (
            <MemoryIcon className={styles.moleIcon} />
          ) : pong ? (
            <PongIcon className={styles.moleIcon} />
          ) : bell ? (
            <BellIcon className={styles.moleIcon} />
          ) : mole ? (
            <MoleIcon className={styles.moleIcon} />
          ) : (
            <>
              <Disc color="black" />
              <Disc color="white" />
            </>
          )}
        </div>
        <p className={styles.eyebrow}>{code ? `둘이서, ${name}` : `${name} 로비`}</p>
        <h2>{code ? '친구가 기다리고 있어요' : '우리, 한 판 놀까요?'}</h2>
        {!code && (
          <p className={styles.code}>
            {omok
              ? '15×15 · 다섯 돌을 먼저 이어요 · 방장이 흑돌로 먼저!'
              : memory
                ? '4×4 카드 · 과일 8쌍 · 맞히면 한 번 더!'
                : pong
                  ? '패들로 공을 받아쳐요 · 7점 선취 · 방장부터 서브!'
                  : bell
                    ? '3~15초 · 목표 시간에 가장 가깝게 종을 쳐요!'
                    : mole
                      ? '4×4 구멍 · 30초 · 먼저 잡으면 내 점수!'
                      : '방을 만든 사람은 흑돌 · 흑이 먼저 둡니다'}
          </p>
        )}
        <p className={styles.description}>
          {code ? `${preview.data?.hostNickname ?? '친구'}님의 방에 입장해요.` : ''}
        </p>
        {code && (
          <p className={styles.code}>
            방 코드 <strong>{code}</strong> ·{' '}
            {memory
              ? '함께 과일 짝을 찾아요'
              : pong
                ? '아래가 내 패들이에요'
                : bell
                  ? '함께 시간 감각을 겨뤄요'
                  : mole
                    ? '함께 두더지를 잡아요'
                    : '나는 백돌'}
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
