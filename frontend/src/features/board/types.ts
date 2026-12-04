// 흑(선공)·백(후공)이 번갈아 두는 판 게임(오델로·오목·커넥트 4)이 함께 쓰는 타입입니다.
// 서버가 참가자에게 주는 color와 같은 값입니다. 커넥트 4는 화면에서만 빨강·노랑으로 그립니다.
// 문자열을 두 값으로 제한해 색상 오타를 컴파일 단계에서 발견합니다.
export type PlayerColor = 'black' | 'white'

// 판의 [행][열] 좌표입니다. 서버의 Position과 같은 JSON 구조입니다.
export interface Position {
  row: number
  col: number
}

// 오목·커넥트 4처럼 승리한 줄을 전달하는 판 게임의 공통 응답입니다.
// 판 크기와 승리한 줄의 길이는 각 게임의 model.ts에서 검사합니다.
export interface LineBoardState {
  board: ReadonlyArray<ReadonlyArray<PlayerColor | null>>
  // 종료되면 다음 차례가 없으므로 null입니다.
  currentTurn: PlayerColor | null
  status: 'playing' | 'finished'
  lastMove: Position | null
  // 진행 중이거나 무승부면 승자가 없습니다.
  winner: PlayerColor | null
  // 무승부·진행 중·기권 종료에는 빈 배열입니다.
  winningLine: Position[]
  moveCount: number
}
