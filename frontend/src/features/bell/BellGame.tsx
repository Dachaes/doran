import { useEffect, useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { Room, RoomSession } from '../room/types'
import { roomApi } from '../room/api/roomApi'
import { receiveRoom } from '../room/model/roomCache'
import { RematchPanel } from '../room/rematch/RematchPanel'
import { BellIcon } from './BellIcon'
import { bellClock, secondsLabel } from './model'
import { playBellSound } from './sound'
import styles from './BellGame.module.scss'

interface BellGameProps {
  room: Room
  session: RoomSession
  connected: boolean
  bothConnected: boolean
  serverOffset: number
  leaving: boolean
  onLeave: () => void
}

export function BellGame({
  room,
  session,
  connected,
  bothConnected,
  serverOffset,
  leaving,
  onLeave,
}: BellGameProps) {
  const game = room.bell!
  const client = useQueryClient()
  const submitting = useRef(false)
  const [now, setNow] = useState(Date.now)
  const ring = useMutation({
    mutationFn: () => roomApi.ring(room.code, session, room.gameNumber),
    onSuccess: updated => {
      receiveRoom(client, session, updated)
    },
    // 응답이 유실됐을 때는 먼저 서버를 조회해 이미 확정된 기록이 있는지 확인합니다.
    onError: async () => {
      try {
        receiveRoom(client, session, await roomApi.state(room.code, session))
      } catch {
        /* 연결 복구는 공통 훅이 담당합니다. */
      }
    },
    retry: false,
  })
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 40)
    return () => clearInterval(timer)
  }, [])

  const { phase, countdown, active } = bellClock(game, now + serverOffset)
  const closed = room.status === 'closed'
  const me = game.results.find(result => result.playerId === session.playerId)!
  const canRing =
    active && connected && bothConnected && !closed && !leaving && !me.rang && !ring.isPending
  const nickname = (id: string) =>
    room.players.find(player => player.playerId === id)?.nickname ?? '친구'
  const resultTitle =
    game.winnerPlayerId === null
      ? '무승부예요!'
      : game.winnerPlayerId === session.playerId
        ? '내가 이겼어요!'
        : `${nickname(game.winnerPlayerId)}님이 이겼어요!`

  let message = '마음속으로 시간을 세어보세요'
  if (game.finished) {
    message = '두 사람의 기록을 확인해 보세요'
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected || phase === 'paused') {
    message = '연결을 기다리며 시간을 멈췄어요'
  } else if (phase === 'waiting') {
    message = '친구와 연결 중이에요'
  } else if (phase === 'preview') {
    message = '목표 시간을 기억하세요'
  } else if (phase === 'countdown') {
    message = `${countdown}초`
  } else if (phase === 'ending') {
    message = '기록을 확인하고 있어요'
  } else if (me.rang) {
    message = '종을 쳤어요! 친구의 도전을 기다려요'
  } else if (phase === 'start') {
    message = '시작!'
  }

  async function ringBell() {
    if (!canRing || submitting.current) {
      return
    }
    submitting.current = true
    try {
      // 요청을 먼저 보내고 효과음을 재생해 소리 준비 시간이 기록을 늦추지 않게 합니다.
      const response = ring.mutateAsync()
      playBellSound()
      await response
    } catch {
      /* 오류 안내와 상태 재조회는 mutation이 담당합니다. */
    } finally {
      submitting.current = false
    }
  }

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <div>
          <p>둘이서, 시간 감각 대결</p>
          <h1>타이밍 벨</h1>
        </div>
        <span>{room.gameNumber}번째 대결</span>
      </div>
      <section className={styles.target} aria-label="목표 시간">
        <p>이번 목표 시간</p>
        <strong>
          {game.targetSeconds}
          <small>초</small>
        </strong>
        <p>시작부터 이만큼 지났다고 느끼면, 딩!</p>
      </section>
      <p
        className={`${styles.message} ${phase === 'countdown' || phase === 'start' ? styles.countdown : ''}`}
        role="status"
        aria-live="polite"
        aria-atomic="true"
      >
        {message}
      </p>
      {!game.finished && (
        <div className={styles.play}>
          <button
            type="button"
            className={`${styles.bell} ${me.rang ? styles.rang : ''}`}
            aria-label="종 치기"
            disabled={!canRing}
            onPointerDown={event => {
              // 누르는 순간 전송해 터치/마우스를 떼는 속도가 기록에 영향을 주지 않게 합니다.
              if (event.button === 0) {
                void ringBell()
              }
            }}
            onClick={event => {
              // 키보드와 보조 기술의 클릭도 지원하고 포인터의 후속 클릭은 중복 전송하지 않습니다.
              if (event.detail === 0) {
                void ringBell()
              }
            }}
          >
            <BellIcon />
            <span>{me.rang ? '딩! 입력 완료' : ring.isPending ? '기록 확인 중…' : '종 치기'}</span>
          </button>
          <p className={styles.hint}>한 번의 기회 · 시계 없이 내 감각으로</p>
        </div>
      )}
      {ring.error && !me.rang && !game.finished && !closed && (
        <p className={styles.error} role="alert">
          {ring.error.message}
        </p>
      )}
      {game.finished && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{resultTitle}</h2>
          <div className={styles.records}>
            {game.results.map(result => (
              <section
                key={result.playerId}
                className={result.playerId === game.winnerPlayerId ? styles.winner : ''}
                aria-label={`${nickname(result.playerId)} 기록`}
              >
                <h3>
                  {nickname(result.playerId)}
                  {result.playerId === session.playerId ? ' (나)' : ''}
                </h3>
                <strong>
                  {result.elapsedMillis === null ? '미입력' : secondsLabel(result.elapsedMillis)}
                </strong>
                <p>
                  {result.errorMillis === null
                    ? '종을 치지 않았어요'
                    : `오차 ${secondsLabel(result.errorMillis)}`}
                </p>
                {result.playerId === game.winnerPlayerId && <span>승리</span>}
              </section>
            ))}
          </div>
          <RematchPanel
            room={room}
            session={session}
            connected={connected}
            closed={closed}
            leaving={leaving}
            onLobby={onLeave}
          />
        </section>
      )}
      <details className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <p>3~15초 중 정수 하나가 목표로 정해져요. 목표를 확인하고 3초, 2초, 1초, 시작!</p>
        <p>
          시작부터 목표 시간만큼 지났다고 느껴질 때 종을 한 번 누르세요. 목표와의 오차가 작은 사람이
          이겨요. 오차가 같으면 무승부예요.
        </p>
        <p>
          목표 시간보다 5초가 더 지나면 마감해요. 혼자만 눌렀다면 그 사람이 이기고, 둘 다 누르지
          않으면 무승부예요.
        </p>
        <p>
          기록은 서버에 입력이 도착한 시각으로 측정해요. 연결이 끊기면 시간을 멈추고, 두 사람이
          돌아오면 이어가요.
        </p>
      </details>
      {!game.finished && (
        <button type="button" className={styles.leave} disabled={leaving} onClick={onLeave}>
          {leaving ? '나가는 중…' : '방 나가기'}
        </button>
      )}
    </main>
  )
}
