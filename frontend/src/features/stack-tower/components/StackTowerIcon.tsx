// 홈 카드와 입장 화면의 케이크 쌓기 그림입니다. 크림색 접시 위에 조금씩 엇갈려 쌓인 층과 맨 위의 딸기입니다.
// 다른 게임 아이콘과 같은 80×80 좌표계를 쓰고, 크기와 배치는 전달받은 className이 정합니다.
// 색은 다른 아이콘과 어울리도록 채도를 낮춘 분홍 바탕을 씁니다.
export function CakeStackIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="#c99aa6" />
      <rect x="12" y="62" width="56" height="5" rx="2.5" fill="#efe6d8" />
      <rect x="18" y="52" width="44" height="10" rx="2" fill="#e8c9a0" />
      <rect x="22" y="42" width="38" height="10" rx="2" fill="#f0e2e4" />
      <rect x="25" y="32" width="30" height="10" rx="2" fill="#e8c9a0" />
      <rect x="28" y="22" width="24" height="10" rx="2" fill="#f0e2e4" />
      <rect
        x="46"
        y="14"
        width="10"
        height="8"
        rx="2"
        fill="#e8c9a0"
        transform="rotate(14 51 18)"
      />
      <circle cx="40" cy="19" r="4" fill="#b8584f" />
    </svg>
  )
}
