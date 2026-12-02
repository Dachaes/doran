import { useRef } from 'react'
import { Disc } from '../../othello/components/Disc'
import type { Player, Room, RoomSession } from '../types'
import { InviteLink } from './InviteLink'
import styles from './WaitingRoom.module.scss'
import { gameInfo } from '../model/gameType'
import { roomApi } from '../api/roomApi'
import { useGameMutation } from '../hooks/useGameMutation'
import { useCooldown } from '../hooks/useCooldown'
import { allPlayersConnected } from '../recovery/recoveryState'

// 준비 ↔ 준비 취소가 바뀐 직후 이 시간 동안 버튼을 막습니다. 빠른 연타로 상태가 휙휙 바뀌지 않게 합니다.
const READY_COOLDOWN_MS = 1000

interface WaitingRoomProps {
  room: Room
  session: RoomSession
  // 내 실시간 연결이 정상인지입니다. 끊겼으면 준비·시작 버튼을 막습니다.
  connected: boolean
  leaving: boolean
  onLeave: () => void
}

// 게임 시작 전 대기실입니다. 방장과 참가자 모두 이 화면에서 시작을 기다립니다.
// - 방장: 친구를 초대하고, 친구가 준비하면 "시작"을 누릅니다.
// - 참가자: "준비" / "준비 취소"를 누릅니다.
// 시작 가능 여부는 화면에서도 계산하지만 최종 판단은 서버가 합니다. 서버가 시작하면 상위 RoomPage가 게임 화면으로 바꿉니다.
export function WaitingRoom({ room, session, connected, leaving, onLeave }: WaitingRoomProps) {
  // 서버는 참가 순서를 유지하므로 첫 번째 참가자가 방장입니다.
  const host = room.players[0]
  const guest = room.players[1] as Player | undefined
  const isHost = session.playerId === host.playerId
  const guestReady = !!guest && room.readyPlayerIds.includes(guest.playerId)
  const bothConnected = allPlayersConnected(room)
  // 게임별 대기 안내와 돌 그림 여부는 gameType.ts의 gameInfo에서 읽습니다.
  const info = gameInfo[room.gameType]

  return (
    <main className={styles.waiting}>
      <p className={styles.eyebrow}>
        {isHost ? '방이 만들어졌어요' : `${host.nickname}님의 방에 입장했어요`}
      </p>
      <h2>{heading(isHost, guest, guestReady)}</h2>
      <p className={styles.description}>
        모두 준비하고 방장이 시작하면
        <br />
        {info.waitingHint}
      </p>
      {/* 실제 참가자와 비어 있는 자리를 구분합니다. 대기 문구는 가상의 참가자 데이터가 아닙니다. */}
      {/* 흑돌·백돌로 겨루는 게임(오셀로·오목)만 참가자 옆에 돌 색을 표시합니다. */}
      <ul className={styles.players} aria-label="참가자">
        <PlayerCard player={host} stones={info.stones} me={isHost} label="방장" />
        {guest ? (
          <PlayerCard
            player={guest}
            stones={info.stones}
            me={!isHost}
            label={guestReady ? '준비 완료' : '준비 중'}
            ready={guestReady}
          />
        ) : (
          <li className={`${styles.player} ${styles.empty}`}>
            {info.stones && <Disc color="white" small />}
            <span>친구 입장 대기 중</span>
          </li>
        )}
      </ul>
      {/* 자리가 비어 있을 때만 초대 링크를 보여줍니다. 두 사람이 모이면 더 초대할 수 없습니다. */}
      {isHost && !guest && <InviteLink code={room.code} gameType={room.gameType} />}
      {isHost ? (
        <StartAction
          room={room}
          session={session}
          canStart={!!guest && guestReady && bothConnected && connected}
          message={startMessage(guest, guestReady, bothConnected && connected)}
          leaving={leaving}
        />
      ) : (
        <ReadyAction
          room={room}
          session={session}
          ready={room.readyPlayerIds.includes(session.playerId)}
          connected={connected}
          leaving={leaving}
        />
      )}
      <button type="button" className={styles.leave} disabled={leaving} onClick={onLeave}>
        {leaving ? '나가는 중…' : '방 나가기'}
      </button>
    </main>
  )
}

// 보는 사람(방장/참가자)과 준비 상황에 맞는 제목입니다.
function heading(isHost: boolean, guest: Player | undefined, guestReady: boolean) {
  if (isHost) {
    if (!guest) {
      return '친구를 기다리는 중'
    }
    return guestReady ? '친구가 준비를 마쳤어요' : '친구의 준비를 기다리는 중'
  }
  return guestReady ? '방장의 시작을 기다리는 중' : '준비를 눌러 주세요'
}

// 시작 버튼이 왜 막혀 있는지 방장에게 알려 줍니다.
function startMessage(guest: Player | undefined, guestReady: boolean, everyoneConnected: boolean) {
  if (!guest) {
    return '친구가 입장하면 시작할 수 있어요.'
  }
  if (!guestReady) {
    return '모든 플레이어가 준비 상태여야 합니다.'
  }
  if (!everyoneConnected) {
    return '모든 플레이어가 연결되면 시작할 수 있어요.'
  }
  return '모두 준비됐어요. 시작을 눌러 주세요.'
}

// 참가자 한 명의 카드입니다. 준비를 마친 참가자는 테두리로 강조합니다.
function PlayerCard({
  player,
  stones,
  me,
  label,
  ready = false,
}: {
  player: Player
  stones: boolean
  me: boolean
  label: string
  ready?: boolean
}) {
  return (
    <li className={`${styles.player} ${ready ? styles.ready : ''}`}>
      {stones && <Disc color={player.color} small />}
      <span>{player.nickname}</span>
      <small>{me ? `나 · ${label}` : label}</small>
    </li>
  )
}

// 방장의 "시작" 버튼입니다. 모든 참가자가 준비해야 누를 수 있습니다.
function StartAction({
  room,
  session,
  canStart,
  message,
  leaving,
}: {
  room: Room
  session: RoomSession
  canStart: boolean
  message: string
  leaving: boolean
}) {
  const start = useGameMutation(room.code, session, () => roomApi.start(room.code, session))
  // 응답 전 두 번 눌러도 요청은 하나만 보냅니다.
  const submitting = useRef(false)
  const disabled = !canStart || leaving || start.isPending

  async function begin() {
    if (submitting.current || disabled) {
      return
    }
    submitting.current = true
    try {
      await start.mutateAsync(undefined)
    } catch {
      /* 오류는 아래 alert에 표시합니다. */
    } finally {
      submitting.current = false
    }
  }

  return (
    <div className={styles.actions}>
      <button
        type="button"
        className={styles.primary}
        disabled={disabled}
        onClick={() => void begin()}
      >
        시작
      </button>
      <p className={styles.status} role="status">
        {message}
      </p>
      {start.error && (
        <p className={styles.error} role="alert">
          {start.error.message}
        </p>
      )}
    </div>
  )
}

// 참가자의 "준비" / "준비 취소" 버튼입니다.
// 요청 중에는 막고, 서버가 상태를 바꾼 직후에는 READY_COOLDOWN_MS 동안 더 막습니다.
function ReadyAction({
  room,
  session,
  ready,
  connected,
  leaving,
}: {
  room: Room
  session: RoomSession
  ready: boolean
  connected: boolean
  leaving: boolean
}) {
  const change = useGameMutation(room.code, session, (next: boolean) =>
    roomApi.ready(room.code, session, next),
  )
  const [coolingDown, startCooldown] = useCooldown(READY_COOLDOWN_MS)
  const submitting = useRef(false)
  const disabled = !connected || leaving || change.isPending || coolingDown

  async function toggle() {
    if (submitting.current || disabled) {
      return
    }
    submitting.current = true
    try {
      // 토글이 아니라 원하는 상태(!ready)를 보내므로 같은 요청이 두 번 처리돼도 결과가 같습니다.
      await change.mutateAsync(!ready)
      startCooldown()
    } catch {
      /* 오류는 아래 alert에 표시합니다. 상태가 바뀌지 않았으므로 잠그지 않습니다. */
    } finally {
      submitting.current = false
    }
  }

  return (
    <div className={styles.actions}>
      <button
        type="button"
        className={ready ? styles.secondary : styles.primary}
        disabled={disabled}
        onClick={() => void toggle()}
      >
        {ready ? '준비 취소' : '준비'}
      </button>
      <p className={styles.status} role="status">
        {ready ? '방장이 시작하면 게임이 시작돼요.' : '준비를 누르면 방장이 시작할 수 있어요.'}
      </p>
      {change.error && (
        <p className={styles.error} role="alert">
          {change.error.message}
        </p>
      )}
    </div>
  )
}
