import styles from './LeaveButton.module.scss'

// 대기실과 모든 게임 화면이 함께 쓰는 "방 나가기" 버튼입니다.
// 퇴장 요청 중에는 버튼을 막고 문구를 바꿉니다. 화면별 여백·글꼴 차이만 className으로 정합니다.
// 실제 퇴장 처리(확인창·서버 요청)는 onLeave를 넘긴 RoomPage의 useReturnToLobby가 담당합니다.
export function LeaveButton({
  leaving,
  onLeave,
  className,
}: {
  leaving: boolean
  onLeave: () => void
  className?: string
}) {
  return (
    <button
      type="button"
      className={[styles.button, className].filter(Boolean).join(' ')}
      disabled={leaving}
      onClick={onLeave}
    >
      {leaving ? '나가는 중…' : '방 나가기'}
    </button>
  )
}
