// 홈 카드와 입장 화면의 점프 타워 그림입니다. 엇갈려 쌓인 발판 사이를 캐릭터가 포물선을 그리며 뛰어오르는 모습입니다.
// 다른 게임 아이콘과 같은 80×80 좌표계를 쓰고, 크기와 배치는 전달받은 className이 정합니다.
// 색은 다른 아이콘과 어울리도록 채도를 낮춘 하늘색 바탕·갈색 발판·산호색 캐릭터를 씁니다.
export function JumpTowerIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="#8fa9b4" />
      <rect x="12" y="58" width="26" height="6" rx="3" fill="#b59a7c" />
      <rect x="44" y="40" width="24" height="6" rx="3" fill="#b59a7c" />
      <rect x="16" y="22" width="22" height="6" rx="3" fill="#b59a7c" />
      <path d="M44 40l3-5 3 5 3-5 3 5z" fill="#e7e2d8" />
      <path d="M30 50C36 26 52 24 56 34" stroke="#e7e2d8" strokeWidth="2" strokeDasharray="3 4" />
      <rect x="20" y="45" width="11" height="13" rx="4" fill="#d48a76" />
      <circle cx="27.5" cy="50" r="1.6" fill="#ffffff" />
      <circle cx="28" cy="50" r="0.8" fill="#3a3a36" />
    </svg>
  )
}
