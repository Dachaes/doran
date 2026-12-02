// 흑(선공)·백(후공)이 번갈아 두는 판 게임(오셀로·오목·커넥트 4)이 함께 쓰는 타입입니다.
// 서버가 참가자에게 주는 color와 같은 값입니다. 커넥트 4는 화면에서만 빨강·노랑으로 그립니다.
// 문자열을 두 값으로 제한해 색상 오타를 컴파일 단계에서 발견합니다.
export type PlayerColor = 'black' | 'white'

// 판의 [행][열] 좌표입니다. 서버의 Position과 같은 JSON 구조입니다.
export interface Position {
  row: number
  col: number
}
