// 홈 카드와 방 입장 화면에서 공유하는 퐁 경기장 아이콘입니다.
export function PongIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="#182c39" />
      <path d="M10 40H70" stroke="#7595a6" strokeDasharray="4 5" />
      <path d="M17 17H41M38 63H62" stroke="#bdf4e5" strokeWidth="5" />
      <circle cx="49" cy="31" r="5" fill="#fff4ae" />
    </svg>
  )
}
