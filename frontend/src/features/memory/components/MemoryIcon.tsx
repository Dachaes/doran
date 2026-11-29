// 홈과 입장 화면에서 같은 카드 그림을 사용합니다.
export function MemoryIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect
        x="8"
        y="12"
        width="40"
        height="54"
        rx="8"
        fill="var(--color-board-light)"
        stroke="var(--color-grid)"
        transform="rotate(-9 28 39)"
      />
      <rect
        x="32"
        y="18"
        width="40"
        height="54"
        rx="8"
        fill="#fff6e5"
        stroke="var(--color-grid)"
        transform="rotate(9 52 45)"
      />
      <text x="51" y="53" textAnchor="middle" fontSize="27">
        🍎
      </text>
    </svg>
  )
}
