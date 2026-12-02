import { useEffect, useId, useRef } from 'react'
import styles from './RoomDialog.module.scss'

interface RoomDialogProps {
  title: string
  message: string
  confirmLabel: string
  // 없으면 확인 버튼 하나만 있는 알림창, 있으면 확인/취소를 고르는 확인창입니다.
  cancelLabel?: string
  // 되돌릴 수 없는 동작(게임 나가기 등)은 확인 버튼을 경고색으로 표시합니다.
  danger?: boolean
  onConfirm: () => void
  onCancel?: () => void
}

// 브라우저 기본 alert/confirm 대신 쓰는 화면 중앙 대화상자입니다.
// 부모가 보여줄 때만 렌더링하면, 나타나는 순간 showModal()로 띄웁니다.
// showModal()을 쓰면 브라우저가 화면 중앙 배치, 뒤쪽 화면 클릭 차단, 포커스 가두기를 대신 처리해 줍니다.
export function RoomDialog({
  title,
  message,
  confirmLabel,
  cancelLabel,
  danger = false,
  onConfirm,
  onCancel,
}: RoomDialogProps) {
  const dialog = useRef<HTMLDialogElement>(null)
  // 화면 낭독기가 제목과 내용을 함께 읽도록 연결할 고유 ID입니다.
  const titleId = useId()
  const messageId = useId()

  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      role="alertdialog"
      aria-labelledby={titleId}
      aria-describedby={messageId}
      // Esc를 누르면 브라우저가 대화상자를 닫으려 합니다. 닫기는 부모 상태로만 하므로 기본 동작을 막고,
      // 취소가 있는 확인창이면 취소로 처리합니다. 알림창은 확인 버튼을 눌러야 닫힙니다.
      onCancel={event => {
        event.preventDefault()
        onCancel?.()
      }}
    >
      <h2 id={titleId}>{title}</h2>
      <p id={messageId}>{message}</p>
      <div className={styles.buttons}>
        {cancelLabel && (
          // 확인창은 실수로 Enter를 눌러도 안전하도록 취소 버튼에 먼저 포커스를 둡니다.
          <button type="button" className={styles.secondary} autoFocus onClick={onCancel}>
            {cancelLabel}
          </button>
        )}
        <button
          type="button"
          className={danger ? styles.danger : styles.primary}
          autoFocus={!cancelLabel}
          onClick={onConfirm}
        >
          {confirmLabel}
        </button>
      </div>
    </dialog>
  )
}
