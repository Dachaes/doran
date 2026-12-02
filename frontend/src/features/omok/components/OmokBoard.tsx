import { useRef, type KeyboardEvent } from 'react'
import { Disc } from '../../board/components/Disc'
import { STONE_LABEL } from '../../board/model'
import { coordinateLabel, OMOK_SIZE } from '../model'
import type { OmokBoard as BoardState, Position } from '../types'
import styles from './OmokBoard.module.scss'

// 바둑판의 화점(작은 점) 위치입니다. 15×15 판에서는 네 귀와 중앙에 찍습니다.
const STAR_POINTS = new Set(['3-3', '3-11', '7-7', '11-3', '11-11'])

// 15×15 교차점을 그립니다. 각 교차점은 칸 전체를 덮는 버튼이라 좁은 화면에서도 누르기 쉽습니다.
// enabled가 false이거나 이미 돌이 있으면 누를 수 없습니다. 금수 여부는 서버가 판정해 오류로 알려줍니다.
export function OmokBoard({
  board,
  lastMove,
  winningLine,
  enabled,
  onPlay,
}: {
  board: BoardState
  lastMove: Position | null
  winningLine: Position[]
  enabled: boolean
  onPlay: (position: Position) => void
}) {
  // 키보드 이동 시 실제 교차점 버튼에 포커스를 주기 위해 보드 DOM을 참조합니다.
  const boardRef = useRef<HTMLDivElement>(null)
  const winning = new Set(winningLine.map(({ row, col }) => `${row}-${col}`))
  // Tab 진입점은 한 교차점만 둡니다. 마지막 수가 없으면 중앙에서 시작하고, 나머지는 방향키로 이동합니다.
  const entry = lastMove ?? { row: 7, col: 7 }
  const last = OMOK_SIZE - 1

  // 방향키는 판 경계를 넘지 않게 제한하고, Ctrl+Home/End는 판 전체의 양 끝으로 이동합니다.
  function navigate(event: KeyboardEvent<HTMLButtonElement>, { row, col }: Position) {
    const targets: Record<string, Position> = {
      ArrowUp: { row: Math.max(0, row - 1), col },
      ArrowDown: { row: Math.min(last, row + 1), col },
      ArrowLeft: { row, col: Math.max(0, col - 1) },
      ArrowRight: { row, col: Math.min(last, col + 1) },
      Home: { row: event.ctrlKey ? 0 : row, col: 0 },
      End: { row: event.ctrlKey ? last : row, col: last },
    }
    const target = targets[event.key]
    if (!target) {
      return
    }
    // 방향키의 기본 페이지 스크롤 대신 선택한 교차점으로 포커스를 옮깁니다.
    event.preventDefault()
    boardRef.current
      ?.querySelector<HTMLButtonElement>(`[data-cell="${target.row}-${target.col}"]`)
      ?.focus()
  }

  return (
    <div
      ref={boardRef}
      className={styles.board}
      role="grid"
      aria-label="오목 15 × 15 판"
      aria-describedby="omok-board-instructions"
    >
      {board.map((cells, row) => (
        <div role="row" className={styles.row} key={row}>
          {cells.map((cell, col) => {
            const key = `${row}-${col}`
            const isLast = lastMove?.row === row && lastMove.col === col
            const isWinning = winning.has(key)
            const playable = enabled && cell === null
            // 교차점의 좌표와 돌 상태를 스크린리더가 읽을 수 있는 한 문장으로 만듭니다.
            const label = `${coordinateLabel({ row, col })}, ${cell ? `${STONE_LABEL[cell]} 돌` : '빈 자리'}${isLast ? ', 마지막 수' : ''}${isWinning ? ', 승리한 다섯 돌' : ''}`
            // 판 끝의 선은 교차점 중앙에서 끝나도록 위치별 클래스를 붙입니다.
            const edges = [
              row === 0 ? styles.top : '',
              row === last ? styles.bottom : '',
              col === 0 ? styles.left : '',
              col === last ? styles.right : '',
            ].join(' ')
            return (
              <div role="gridcell" className={styles.cell} key={col}>
                {/* disabled 대신 aria-disabled를 써서 둘 수 없는 교차점도 방향키로 살펴볼 수 있게 합니다.
                    aria-disabled만으로는 클릭이 막히지 않으므로 onClick에서도 playable을 확인합니다. */}
                <button
                  type="button"
                  className={`${styles.point} ${edges} ${playable ? styles.playable : ''}`}
                  aria-label={label}
                  aria-disabled={!playable}
                  tabIndex={entry.row === row && entry.col === col ? 0 : -1}
                  data-cell={key}
                  onClick={() => {
                    if (playable) {
                      onPlay({ row, col })
                    }
                  }}
                  onKeyDown={event => navigate(event, { row, col })}
                >
                  {!cell && STAR_POINTS.has(key) && (
                    <span className={styles.star} aria-hidden="true" />
                  )}
                  {cell && (
                    <span className={`${styles.stone} ${isWinning ? styles.winning : ''}`}>
                      <Disc color={cell} lastMove={isLast} />
                    </span>
                  )}
                </button>
              </div>
            )
          })}
        </div>
      ))}
    </div>
  )
}
