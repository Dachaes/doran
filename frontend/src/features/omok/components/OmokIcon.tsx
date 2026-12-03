// 홈 카드와 입장 화면의 오목 그림입니다. 격자 위에 대각선으로 이어진 흑돌 셋과 그 끝을 막는 백돌을 그립니다.
// 다른 게임 아이콘과 같은 80×80 좌표계를 쓰고, 크기와 배치는 전달받은 className이 정합니다.
export function OmokIcon({ className }: { className?: string }) {
  const lines = [22, 34, 46, 58]
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="4" y="4" width="72" height="72" rx="14" fill="var(--color-board)" />
      {lines.map(value => (
        <g key={value} stroke="var(--color-grid)" strokeWidth="1.2">
          <path d={`M${value} 14v52`} />
          <path d={`M14 ${value}h52`} />
        </g>
      ))}
      {[22, 34, 46].map(value => (
        <circle key={value} cx={value} cy={value} r="5.2" fill="var(--color-black)" />
      ))}
      <circle
        cx="58"
        cy="58"
        r="5.2"
        fill="var(--color-white)"
        stroke="rgb(from var(--color-black) r g b / 28%)"
      />
      <circle cx="46" cy="22" r="5.2" fill="var(--color-black)" />
    </svg>
  )
}
