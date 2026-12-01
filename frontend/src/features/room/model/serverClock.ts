// 기기 시각을 서버 시각으로 바꾸는 차이(서버 - 기기)를 추정합니다.
// 서버 상태가 기기에 도착할 때마다 '서버가 만든 시각 - 도착한 기기 시각'을 하나의 표본으로 받습니다.
// 표본에는 네트워크 지연이 빠져 있으므로(지연만큼 작아짐), 가장 빨리 도착한 상태(최댓값)를 기준으로 삼아 흔들림을 걸러 냅니다.
// 기기나 서버 시계가 조정될 수 있으므로 표본마다 decayMs만큼 기준을 낮춰 새 값에 천천히 다시 맞춥니다.
// resetMs를 주면, 표본이 기준보다 그만큼 넘게 작을 때는 지연이 아니라 기기 시계가 바뀐 것으로 보고 바로 표본을 씁니다.
// 상태가 드문 게임은 천천히 낮추는 방식만으로는 시계 변경을 거의 따라가지 못하기 때문입니다.
export function nextServerOffset(
  previous: number | null,
  sample: number,
  decayMs = 0.5,
  resetMs = Infinity,
) {
  if (!Number.isFinite(sample)) {
    return previous
  }
  if (previous === null || sample < previous - resetMs) {
    return sample
  }
  return Math.max(sample, previous - decayMs)
}
