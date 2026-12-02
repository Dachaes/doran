import { useRef, type KeyboardEvent } from 'react'
import { CONNECT_FOUR_COLUMNS, columnLabel, landingRow, PIECE_LABEL } from '../model'
import type { ConnectFourBoard as BoardState, PieceColor, Position } from '../types'
import { Piece } from './Piece'
import styles from './ConnectFourBoard.module.scss'

// 7열 × 6행 판을 그립니다. 플레이어는 칸이 아니라 열을 고르므로 열 하나가 하나의 버튼입니다.
// 열 버튼은 위에서 아래까지 칸 전체를 덮어 좁은 화면에서도 누르기 쉽습니다.
// enabled가 false이거나 열이 가득 찼으면 누를 수 없습니다. 말이 놓일 행은 서버가 정합니다.
export function ConnectFourBoard({
  board,
  lastMove,
  winningLine,
  myColor,
  enabled,
  onDrop,
}: {
  board: BoardState
  lastMove: Position | null
  winningLine: Position[]
  // 마우스를 올린 열에 미리 보여 줄 내 말 색상입니다.
  myColor: PieceColor
  enabled: boolean
  onDrop: (col: number) => void
}) {
  // 키보드 이동 시 실제 열 버튼에 포커스를 주기 위해 보드 DOM을 참조합니다.
  const boardRef = useRef<HTMLDivElement>(null)
  const winning = new Set(winningLine.map(({ row, col }) => `${row}-${col}`))
  // Tab 진입점은 한 열만 둡니다. 마지막 수가 없으면 가운데 열에서 시작하고, 나머지는 방향키로 이동합니다.
  const entry = lastMove?.col ?? Math.floor(CONNECT_FOUR_COLUMNS / 2)
  const last = CONNECT_FOUR_COLUMNS - 1
  const columns = Array.from({ length: CONNECT_FOUR_COLUMNS }, (_, col) => col)

  // ←/→로 옆 열, Home/End로 양 끝 열로 이동합니다. 판 경계를 넘지 않습니다.
  function navigate(event: KeyboardEvent<HTMLButtonElement>, col: number) {
    const targets: Record<string, number> = {
      ArrowLeft: Math.max(0, col - 1),
      ArrowRight: Math.min(last, col + 1),
      Home: 0,
      End: last,
    }
    const target = targets[event.key]
    if (target === undefined) {
      return
    }
    // 방향키의 기본 페이지 스크롤 대신 선택한 열로 포커스를 옮깁니다.
    event.preventDefault()
    boardRef.current?.querySelector<HTMLButtonElement>(`[data-col="${target}"]`)?.focus()
  }

  return (
    <div
      ref={boardRef}
      className={styles.board}
      role="group"
      aria-label="커넥트 4 7 × 6 판"
      aria-describedby="connect-four-board-instructions"
    >
      {columns.map(col => {
        const landing = landingRow(board, col)
        const playable = enabled && landing >= 0
        // 열 안의 말을 아래부터 읽어 스크린리더가 열의 상태를 한 문장으로 들을 수 있게 합니다.
        const pieces = board
          .map(cells => cells[col])
          .filter((cell): cell is PieceColor => cell !== null)
          .reverse()
          .map(cell => PIECE_LABEL[cell])
        const hasLast = lastMove?.col === col
        const hasWinning = board.some((_, row) => winning.has(`${row}-${col}`))
        const label = [
          columnLabel(col),
          pieces.length ? `아래부터 ${pieces.join('·')}` : '비어 있음',
          landing >= 0 ? `${landing + 1}칸 남음` : '가득 참',
          hasLast ? '마지막 수' : '',
          hasWinning ? '승리한 줄 포함' : '',
        ]
          .filter(Boolean)
          .join(', ')
        return (
          // disabled 대신 aria-disabled를 써서 둘 수 없는 열도 방향키로 살펴볼 수 있게 합니다.
          // aria-disabled만으로는 클릭이 막히지 않으므로 onClick에서도 playable을 확인합니다.
          <button
            type="button"
            key={col}
            className={`${styles.column} ${playable ? styles.playable : ''}`}
            aria-label={label}
            aria-disabled={!playable}
            tabIndex={col === entry ? 0 : -1}
            data-col={col}
            onClick={() => {
              if (playable) {
                onDrop(col)
              }
            }}
            onKeyDown={event => navigate(event, col)}
          >
            {board.map((cells, row) => {
              const cell = cells[col]
              const isLast = lastMove?.row === row && lastMove.col === col
              return (
                <span
                  key={row}
                  className={`${styles.slot} ${winning.has(`${row}-${col}`) ? styles.winning : ''}`}
                >
                  {/* 빈 칸에 말이 처음 그려질 때만 낙하 애니메이션이 재생되므로, 이미 놓인 말은 다시 떨어지지 않습니다. */}
                  {cell && (
                    <Piece color={cell} lastMove={isLast} dropRows={isLast ? row + 1 : undefined} />
                  )}
                  {/* 둘 수 있는 열에 마우스를 올리거나 포커스하면 말이 놓일 자리를 흐리게 보여 줍니다. */}
                  {playable && row === landing && (
                    <span className={styles.preview}>
                      <Piece color={myColor} />
                    </span>
                  )}
                </span>
              )
            })}
          </button>
        )
      })}
    </div>
  )
}
