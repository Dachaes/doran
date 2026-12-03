import styles from './ForfeitNotice.module.scss'

// 결과 카드 안에 "누가 기권했는지"를 한 줄로 보여 줍니다. 기권 없이 끝난 판(message가 null)이면 그리지 않습니다.
// 문구는 forfeit.ts의 forfeitMessage가 만듭니다.
export function ForfeitNotice({ message }: { message: string | null }) {
  if (!message) {
    return null
  }
  return <p className={styles.notice}>{message}</p>
}
