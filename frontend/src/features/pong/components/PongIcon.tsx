// 홈 카드와 방 입장 화면에서 공유하는 퐁 경기장 아이콘입니다.
// 다른 게임 아이콘(세이지 그린·차분한 갈색)과 어울리도록 채도를 낮춘 회청색 경기장으로 그립니다.
export function PongIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="#8a9ea8" />
      <path d="M10 40H70" stroke="#c3cfd4" strokeDasharray="4 5" />
      <path d="M17 17H41M38 63H62" stroke="var(--color-white)" strokeWidth="5" />
      <circle cx="49" cy="31" r="5" fill="#e2d29c" />
    </svg>
  )
}
