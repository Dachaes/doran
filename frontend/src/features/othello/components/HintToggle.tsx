import styles from './HintToggle.module.scss'

// '놓을 수 있는 곳 표시' 체크박스입니다. 값은 부모가 관리하고, 여기서는 바뀐 것만 알립니다(제어 입력).
// 공통 화면 틀(TurnBoardGame)의 진행 중 조작 영역(actions)에 들어갑니다.
export function HintToggle({ checked, onToggle }: { checked: boolean; onToggle: () => void }) {
  return (
    <label className={styles.hints}>
      <input type="checkbox" checked={checked} onChange={onToggle} />
      놓을 수 있는 곳 표시
    </label>
  )
}
