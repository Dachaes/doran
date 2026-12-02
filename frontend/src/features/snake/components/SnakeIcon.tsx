// 홈 카드와 방 입장 화면에서 공유하는 뱀 게임 아이콘입니다. 다른 게임 아이콘과 같은 80×80 좌표계를 씁니다.
// 초록 뱀(나)과 주황 뱀(상대), 그리고 먹이 하나를 그립니다.
export function SnakeIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="#1f3326" />
      <path
        d="M16 26H40V40H56"
        stroke="#7fdc9f"
        strokeWidth="8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path d="M64 58H38" stroke="#ffb27a" strokeWidth="8" strokeLinecap="round" />
      <circle cx="58" cy="22" r="5" fill="#ff6b7f" />
    </svg>
  )
}
