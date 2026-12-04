import type { ReactNode } from 'react'
import { LeaveButton } from '../../room/components/LeaveButton'
import { GameRules } from '../../room/components/GameRules'
import styles from './TurnBoardGame.module.scss'

interface TurnBoardGameProps {
  // 화면 제목 영역입니다. 예: eyebrow '둘이서, 다섯 돌 잇기', title '오목'
  ariaLabel: string
  eyebrow: string
  title: string
  gameNumber: number
  // 참가자 패널과, 있으면 그 아래의 규칙 선택(오목의 쌍삼 옵션)입니다.
  players: ReactNode
  options?: ReactNode
  // 안내 문구 앞에 그릴 현재 차례의 돌/말입니다. 종료되면 null입니다.
  turnPiece: ReactNode
  message: string
  // 종료된 판의 결과 카드 내용입니다. 진행 중이면 null입니다.
  // details는 설명 아래에 덧붙일 내용입니다. 예: 오델로의 최종 돌 개수
  result: { title: string; description: string; details?: ReactNode } | null
  finishedActions: ReactNode
  // 화면에 보여 줄 입력 오류입니다. 보여 주지 않을 때는 null을 넘깁니다.
  error: Error | null
  board: ReactNode
  // 진행 중인 판에서만 나가기 버튼을 그립니다. 종료 후에는 결과 카드의 버튼을 씁니다.
  showLeave: boolean
  // 진행 중 조작 영역의 맨 앞에 놓을 화면 옵션입니다. 예: 오델로의 '놓을 수 있는 곳 표시'
  actions?: ReactNode
  // 나가기 버튼 앞에 놓을 기권 버튼입니다.
  forfeitAction: ReactNode
  leaving: boolean
  onLeave: () => void
  // 접이식 규칙 안내의 내용입니다. <summary>부터 넘깁니다.
  rules: ReactNode
}

// 차례대로 두는 판 게임(오델로·오목·커넥트 4)의 공통 화면 틀입니다.
// 제목 → 참가자 → (규칙 선택) → 안내 → 결과 → 오류 → 판 → 나가기 → 규칙 순서를 한곳에서 정합니다.
// 판 그림, 안내 문구, 결과 설명처럼 게임마다 다른 부분만 각 게임 화면이 채웁니다.
export function TurnBoardGame({
  ariaLabel,
  eyebrow,
  title,
  gameNumber,
  players,
  options,
  turnPiece,
  message,
  result,
  finishedActions,
  error,
  board,
  showLeave,
  actions,
  forfeitAction,
  leaving,
  onLeave,
  rules,
}: TurnBoardGameProps) {
  return (
    <main className={styles.game} aria-label={ariaLabel}>
      <div className={styles.heading}>
        <div>
          <p>{eyebrow}</p>
          <h1>{title}</h1>
        </div>
        <span>{gameNumber}번째 대결</span>
      </div>
      {players}
      {options}
      {/* 화면 상단의 한 줄 안내입니다. 스크린리더도 같은 문장을 읽습니다. */}
      <p
        className={`${styles.message} ${options ? styles.afterOptions : ''}`}
        role="status"
        aria-live="polite"
        aria-atomic="true"
      >
        {turnPiece && (
          <span className={styles.turnPiece} aria-hidden="true">
            {turnPiece}
          </span>
        )}
        {message}
      </p>
      {result && (
        <section className={styles.result} aria-label="게임 결과">
          <p className={styles.eyebrow}>{gameNumber}번째 게임 결과</p>
          <h2>{result.title}</h2>
          <p className={styles.description}>{result.description}</p>
          {result.details}
          {finishedActions}
        </section>
      )}
      {error && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}
      {board}
      {/* 종료 후의 로비/재대결 버튼은 결과 카드에 모아 중복된 퇴장 버튼을 만들지 않습니다. */}
      {showLeave && (
        <div className={styles.actions}>
          {actions}
          {forfeitAction}
          <LeaveButton className={styles.leave} leaving={leaving} onLeave={onLeave} />
        </div>
      )}
      <GameRules className={styles.rules}>{rules}</GameRules>
    </main>
  )
}
