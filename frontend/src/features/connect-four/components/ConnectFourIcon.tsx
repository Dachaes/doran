// 홈 카드와 입장 화면의 커넥트 4 그림입니다. 4×4 구멍이 뚫린 판에 빨간 말 넷이 대각선으로 이어진 모습을 그립니다.
// 다른 게임 아이콘과 같은 80×80 좌표계를 쓰고, 크기와 배치는 전달받은 className이 정합니다.
// 말 색은 다른 아이콘과 어울리도록 채도를 낮춘 빨강·노랑을 씁니다.
const RED = '#c0726f'
const YELLOW = '#e0c06e'
const XS = [20, 33.3, 46.6, 60]
const YS = [22, 34, 46, 58]

// [열, 행] 위치별 말 색입니다. 아래 줄부터 쌓여 빨강이 ↗ 대각선 네 개를 완성한 모양입니다.
const PIECES: Record<string, string> = {
  '0-3': RED,
  '1-3': YELLOW,
  '1-2': RED,
  '2-3': YELLOW,
  '2-2': YELLOW,
  '2-1': RED,
  '3-3': RED,
  '3-2': YELLOW,
  '3-1': YELLOW,
  '3-0': RED,
}

export function ConnectFourIcon({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 80 80" fill="none" aria-hidden="true">
      <rect x="8" y="10" width="64" height="60" rx="11" fill="var(--color-primary)" />
      {XS.map((cx, col) =>
        YS.map((cy, row) => (
          <circle
            key={`${col}-${row}`}
            cx={cx}
            cy={cy}
            r="5.2"
            fill={PIECES[`${col}-${row}`] ?? 'var(--color-background)'}
          />
        )),
      )}
    </svg>
  )
}
