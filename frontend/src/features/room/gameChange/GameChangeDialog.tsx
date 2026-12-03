import { useEffect, useId, useRef, useState } from 'react'
import type { GameType } from '../types'
import { gameInfo, gameTypes } from '../model/gameType'
import { gameIcons } from '../game/gameIcons'
import styles from './GameChangeDialog.module.scss'

interface GameChangeDialogProps {
  // 지금 방의 게임입니다. 같은 게임으로는 바꿀 수 없으므로 목록에서 뺍니다.
  current: GameType
  // 취소·확인 요청을 보내는 중이면 버튼을 잠급니다.
  pending: boolean
  error: string | null
  onCancel: () => void
  onConfirm: (gameType: GameType) => void
}

// "게임 변경"을 먼저 누른 사람에게만 보이는 게임 선택 팝업입니다.
// 서버가 이 사람을 고르는 사람(gameChooserPlayerId)으로 정했을 때 부모가 그립니다.
// showModal()로 띄워 뒤쪽 결과 화면을 어둡게 가리고, 팝업 밖은 누를 수 없게 합니다.
export function GameChangeDialog({
  current,
  pending,
  error,
  onCancel,
  onConfirm,
}: GameChangeDialogProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  const titleId = useId()
  // 화면에서 고른 게임입니다. 서버에는 확인을 누를 때 한 번만 보냅니다.
  const [selected, setSelected] = useState<GameType | null>(null)
  // 홈 화면과 같은 개발 순서로 보여 주되 지금 게임은 뺍니다.
  const choices = gameTypes.filter(gameType => gameType !== current)

  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      aria-labelledby={titleId}
      // Esc는 취소와 같게 처리합니다. 닫기는 서버 상태가 바뀌어 부모가 팝업을 지울 때만 일어납니다.
      onCancel={event => {
        event.preventDefault()
        if (!pending) {
          onCancel()
        }
      }}
    >
      <h2 id={titleId}>다음 게임 고르기</h2>
      <p className={styles.help}>확인을 누르면 두 사람 모두 새 게임 대기실로 이동해요.</p>
      <ul className={styles.list}>
        {choices.map(gameType => {
          const Icon = gameIcons[gameType]
          const active = selected === gameType
          return (
            <li key={gameType}>
              <button
                type="button"
                className={active ? styles.selected : styles.choice}
                aria-pressed={active}
                disabled={pending}
                onClick={() => setSelected(gameType)}
              >
                <Icon className={gameType === 'othello' ? styles.board : styles.icon} />
                <span>{gameInfo[gameType].name}</span>
              </button>
            </li>
          )
        })}
      </ul>
      {error && (
        <p className={styles.error} role="alert">
          {error}
        </p>
      )}
      <div className={styles.buttons}>
        <button type="button" className={styles.secondary} disabled={pending} onClick={onCancel}>
          취소
        </button>
        <button
          type="button"
          className={styles.primary}
          disabled={pending || !selected}
          onClick={() => selected && onConfirm(selected)}
        >
          {pending ? '처리 중…' : '확인'}
        </button>
      </div>
    </dialog>
  )
}
