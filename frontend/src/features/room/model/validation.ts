// 서버에서 받은 JSON을 검사할 때 여러 모델(방 스냅샷과 각 게임 상태)이 함께 쓰는 작은 판별 함수입니다.
// TypeScript 타입은 실행 중에 사라지므로, 외부에서 들어온 값은 이 함수들로 직접 확인합니다.

// Date.parse로 읽을 수 있는 시각 문자열인지 확인합니다. 서버는 ISO 8601 형식(예: 2026-01-01T00:00:00Z)으로 보냅니다.
export const isDate = (value: unknown): value is string =>
  typeof value === 'string' && Number.isFinite(Date.parse(value))

// NaN·Infinity가 아닌 숫자인지 확인합니다. 좌표·길이처럼 소수가 올 수 있는 값에 씁니다.
export const isNumber = (value: unknown): value is number =>
  typeof value === 'number' && Number.isFinite(value)

// 0보다 큰 유한한 숫자인지 확인합니다. 너비·주기처럼 0이면 안 되는 값에 씁니다.
export const isPositive = (value: unknown): value is number => isNumber(value) && value > 0

// 0 이상의 정수인지 확인합니다. 점수·횟수·번호처럼 셀 수 있는 값에 씁니다.
export const isCount = (value: unknown): value is number =>
  Number.isSafeInteger(value) && (value as number) >= 0
