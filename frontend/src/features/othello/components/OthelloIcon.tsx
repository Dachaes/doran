// 홈 카드의 오델로 그림입니다. 배치 스타일은 카드가 전달합니다.
export function OthelloIcon({ className }: { className?: string }) {
  return (
    <span className={className} aria-hidden="true">
      <i />
      <i />
      <i />
      <i />
    </span>
  )
}
