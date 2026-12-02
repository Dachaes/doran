import type { CSSProperties } from 'react'
import type { PieceColor } from '../types'
import styles from './Piece.module.scss'

// 커넥트 4 말의 시각 표현만 담당합니다. black은 빨간 말, white는 노란 말로 그립니다.
// small은 참가자 패널·안내 문구용, lastMove는 마지막 수 표시용입니다.
// dropRows를 주면 그 칸 수만큼 위에서 떨어지는 애니메이션을 한 번 재생합니다(마지막 수에만 사용).
// 색상과 위치 설명은 부모가 제공하므로 말 자체는 aria-hidden으로 중복 낭독을 피합니다.
export function Piece({
  color,
  small = false,
  lastMove = false,
  dropRows,
}: {
  color: PieceColor
  small?: boolean
  lastMove?: boolean
  dropRows?: number
}) {
  const className = [
    styles.piece,
    styles[color],
    small ? styles.small : '',
    dropRows ? styles.dropping : '',
  ].join(' ')
  // CSS 변수로 떨어질 거리를 넘깁니다. React의 style 타입에는 사용자 정의 변수가 없어 형 변환합니다.
  const style = dropRows ? ({ '--drop-rows': dropRows } as CSSProperties) : undefined
  return (
    <span aria-hidden="true" className={className} style={style}>
      {lastMove && <span className={styles.lastMove} />}
    </span>
  )
}
