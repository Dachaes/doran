// 홈 카드와 방 입장 화면에서 공유하는 뱀 게임 아이콘입니다. 다른 게임 아이콘과 같은 80×80 좌표계를 씁니다.
// 두 뱀과 먹이 하나를 그리며, 다른 아이콘과 어울리도록 세이지 그린 판에 채도를 낮춘 색을 씁니다.
export function SnakeIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="var(--color-board)" />
      <path
        d="M16 26H40V40H56"
        stroke="var(--color-grid)"
        strokeWidth="8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path d="M64 58H38" stroke="#b98d70" strokeWidth="8" strokeLinecap="round" />
      <circle cx="58" cy="22" r="5" fill="#c0726f" />
    </svg>
  )
}
