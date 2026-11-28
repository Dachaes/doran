// 외부 이미지 없이 기존 게임 아이콘과 같은 방식으로 종을 그립니다.
export function BellIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 120 120" fill="none" aria-hidden="true">
      <path d="M51 23a9 9 0 0 1 18 0v6H51z" fill="var(--color-primary-hover)" />
      <path
        d="M28 76V55a32 32 0 0 1 64 0v21l9 14H19z"
        fill="var(--color-board-light)"
        stroke="var(--color-grid)"
        strokeWidth="3"
        strokeLinejoin="round"
      />
      <path
        d="M42 55c0-9 5-15 11-18"
        stroke="var(--color-white)"
        strokeWidth="6"
        strokeLinecap="round"
      />
      <path d="M49 96a11 11 0 0 0 22 0" fill="var(--color-primary-hover)" />
      <path
        d="m13 39-5-5m99 5 5-5"
        stroke="var(--color-primary)"
        strokeWidth="4"
        strokeLinecap="round"
      />
    </svg>
  )
}
