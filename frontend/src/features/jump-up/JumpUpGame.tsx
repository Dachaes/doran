import type { CSSProperties } from 'react'
import type { GameProps } from '../room/game/types'
import { LeaveButton } from '../room/components/LeaveButton'
import { forfeitMessage } from '../room/forfeit/forfeit'
import { ForfeitNotice } from '../room/forfeit/ForfeitNotice'
import { ChargeGauge } from './components/ChargeGauge'
import { JumpTowerStage } from './components/JumpTowerStage'
import { useJumpCharge } from './hooks/useJumpCharge'
import { useJumpPlayback } from './hooks/useJumpPlayback'
import { useJumpTowerInput } from './hooks/useJumpTowerInput'
import { jumpPhase, jumpTowerHud, jumpTowerNotices, jumpTowerResult, jumpTowerScene } from './model'
import type { JumpTowerState } from './types'
import styles from './JumpTowerGame.module.scss'

// 다른 게임과 같은 방 문맥을 받아 HUD·장면·힘 게이지·결과를 조합합니다.
// 화면은 서버가 계산한 궤적을 재생할 뿐이며, 높이·차례·안착 횟수·승패는 모두 서버 상태에서 읽습니다.
export function JumpTowerGame({
  game,
  finishedActions,
  forfeitAction,
  room,
  session,
  connected,
  bothConnected,
  leaving,
  onLeave,
}: GameProps<JumpTowerState>) {
  // 마지막 점프의 재생 시간에 맞춰 장면·HUD·안내를 고릅니다. 재생 중에는 매 프레임 다시 그립니다.
  const elapsed = useJumpPlayback(game.lastJump)
  const phase = jumpPhase(game.lastJump, elapsed)
  const hud = jumpTowerHud(game, elapsed)
  const scene = jumpTowerScene(game, elapsed)
  const notices = jumpTowerNotices(game.lastJump, elapsed)
  const closed = room.status === 'closed'
  const nameOf = (playerId: string) =>
    room.players.find(player => player.playerId === playerId)?.nickname ?? '상대'
  const labelOf = (playerId: string) =>
    `${game.climbers.findIndex(climber => climber.playerId === playerId) + 1}P`

  // 연결된 진행 중 판에서 내 차례이고 직전 점프 재생이 끝났을 때만 뛸 수 있습니다. 서버도 같은 조건을 다시 확인합니다.
  const ready =
    room.status === 'playing' && !game.finished && connected && bothConnected && !leaving
  const canJump = ready && game.currentPlayerId === session.playerId && !hud.busy
  const { jump, pending, error } = useJumpTowerInput(room, session, canJump)
  const charge = useJumpCharge(
    canJump && !pending,
    room.revision,
    game.world.maxChargeMillis,
    (direction, chargeMillis) => void jump(direction, chargeMillis),
  )

  const result = hud.revealed ? jumpTowerResult(game, session.playerId, nameOf) : null
  const flyingPlayer = phase === 'flying' ? game.lastJump!.playerId : null
  // 다른 게임과 같이 결과 → 방 종료 → 연결 대기 → 점프 재생 → 차례 순으로 안내합니다.
  let message: string
  if (result) {
    message = result.title
  } else if (closed) {
    message = '대결이 종료됐어요'
  } else if (!connected || !bothConnected) {
    message = '연결을 기다리며 게임을 멈췄어요'
  } else if (flyingPlayer) {
    message =
      flyingPlayer === session.playerId
        ? '내가 뛰는 중이에요'
        : `${nameOf(flyingPlayer)}님이 뛰는 중이에요`
  } else if (hud.currentPlayerId === session.playerId) {
    message = '내 차례예요. 왼쪽이나 오른쪽을 누르고 있다가 떼면 뛰어요.'
  } else {
    message = hud.currentPlayerId ? `${nameOf(hud.currentPlayerId)}님의 차례예요.` : ''
  }
  // 누르는 동안은 모으는 힘을, 점프를 재생하는 동안은 서버가 보정한 그 점프의 힘을 게이지에 보여 줍니다.
  const gaugeRatio = charge.direction ? charge.ratio : phase === 'flying' ? game.lastJump!.power : 0

  return (
    <main className={styles.game}>
      <div className={styles.heading}>
        <h1>점프 타워</h1>
        <span>{room.gameNumber}번째 대결 · 떨어지거나 가시에 닿으면 패배</span>
      </div>
      <section className={styles.hud} aria-label="현재 상황">
        <p className={styles.height} aria-live="polite" aria-atomic="true">
          높이 <strong>{hud.height}</strong>
        </p>
        {hud.currentPlayerId && !result && (
          <p className={styles.turn}>
            차례 <b>{labelOf(hud.currentPlayerId)}</b> {nameOf(hud.currentPlayerId)}
            {hud.currentPlayerId === session.playerId && ' (나)'}
          </p>
        )}
        <ol className={styles.climbers} aria-label="참가자별 안착 횟수">
          {game.climbers.map((climber, index) => {
            const current = climber.playerId === hud.currentPlayerId && !result
            return (
              <li
                key={climber.playerId}
                className={current ? styles.current : undefined}
                aria-current={current ? 'true' : undefined}
              >
                <b>{index + 1}P</b>
                <span className={styles.name}>
                  {nameOf(climber.playerId)}
                  {climber.playerId === session.playerId && ' (나)'}
                </span>
                <span className={styles.landings}>안착 {hud.landings[index]}</span>
              </li>
            )
          })}
        </ol>
      </section>
      <p className={styles.message} role="status">
        {message}
      </p>
      {/* 힘 게이지와 안내는 장면 위에 겹쳐, 모바일에서 화면을 누르는 동안에도 함께 보이게 합니다. */}
      {/* 장면 비율(가로:세로)은 서버의 고정 크기를 그대로 따릅니다. */}
      <div
        className={styles.stageWrap}
        style={{ '--stage-ratio': game.world.width / game.world.viewHeight } as CSSProperties}
      >
        <JumpTowerStage
          world={game.world}
          scene={scene}
          jumperLabel={hud.currentPlayerId && !result ? labelOf(hud.currentPlayerId) : null}
          activeZone={
            hud.currentPlayerId && !result
              ? game.climbers.findIndex(climber => climber.playerId === hud.currentPlayerId)
              : null
          }
          facing={charge.direction ?? game.lastJump?.direction ?? 'RIGHT'}
          charge={charge}
          enabled={canJump && !pending}
          onPress={charge.start}
          onRelease={() => charge.release(null)}
          onCancel={charge.cancel}
        />
        <ChargeGauge ratio={gaugeRatio} direction={charge.direction} />
        {notices.length > 0 && (
          <div className={styles.notices} role="status">
            {notices.map(notice => (
              <p key={notice}>{notice}</p>
            ))}
          </div>
        )}
      </div>
      <p id="jump-tower-controls" className={styles.hint}>
        게임 화면의 왼쪽이나 오른쪽 절반을 누르고 있다가 떼면 그쪽으로 뛰어요. 키보드는 ←/→ 키를
        누르고 있다가 떼요.
      </p>
      {error && room.status === 'playing' && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {game.finished && result && (
        <section className={styles.result} aria-label="게임 결과">
          <h2>{result.title}</h2>
          <p className={styles.finalHeight}>{result.height}</p>
          {result.reason && <p>{result.reason}</p>}
          {/* 기권으로 끝난 판은 마지막 점프와 관계없이 기권하지 않은 사람이 이깁니다. 승자는 서버가 정합니다. */}
          <ForfeitNotice message={forfeitMessage(room, session.playerId)} />
          {finishedActions}
        </section>
      )}
      <details className={styles.rules}>
        <summary>어떻게 하나요?</summary>
        <ul>
          <li>
            캐릭터 하나를 1P부터 번갈아 조종해요. 다음 발판에 올라서면 높이가 1 오르고 차례가
            넘어가요.
          </li>
          <li>
            화면 왼쪽 절반은 1P 존, 오른쪽 절반은 2P 존이에요. 1P가 올라갈 발판은 1P 존에, 2P가
            올라갈 발판은 2P 존에만 생겨서 두 사람이 같은 조건으로 겨뤄요. 바깥쪽 끝에 내려앉았다면
            짧게 뛰어 가운데 쪽으로 옮긴 뒤 건너요.
          </li>
          <li>
            누르는 시간이 길수록 더 높고 멀리 뛰어요. {game.world.maxChargeMillis / 1000}초 넘게
            누르면 가장 세게 뛰어요. 공중에서는 방향을 바꿀 수 없어요.
          </li>
          <li>같은 발판에 다시 내려앉으면 차례가 그대로예요. 짧게 뛰어 자리를 옮길 수 있어요.</li>
          <li>
            발판 윗면에만 설 수 있어요. 아래에서는 통과하지 못하고, 옆면과 벽에서는 튕겨 나와요.
          </li>
          <li>높이가 오르면 새 발판에 가시가 생길 수 있고 발판도 점점 좁아져요.</li>
          <li>가시에 닿거나 화면 아래로 떨어지면 뛴 사람이 져요.</li>
          <li>재대결하면 1P·2P를 바꿔, 직전 판의 2P가 먼저 뛰어요.</li>
        </ul>
      </details>
      {/* 마지막 점프로 끝난 판은 착지 장면까지 본 뒤 결과와 재대결 버튼으로 바뀝니다. */}
      {!result && (
        <>
          {forfeitAction}
          <LeaveButton className={styles.leave} leaving={leaving} onLeave={onLeave} />
        </>
      )}
    </main>
  )
}
