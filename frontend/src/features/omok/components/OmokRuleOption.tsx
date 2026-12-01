import { ruleLabel } from '../model'
import styles from './OmokRuleOption.module.scss'

// 첫 수 전에는 "쌍삼 허용" 체크박스를, 첫 수 이후에는 확정된 규칙을 보여줍니다.
// 체크 상태는 항상 서버 값(allowDoubleThree)을 그대로 쓰는 제어 입력이므로, 상대 화면에도 같은 값이 보입니다.
export function OmokRuleOption({
  allowDoubleThree,
  locked,
  isChooser,
  chooserName,
  disabled,
  onChange,
}: {
  allowDoubleThree: boolean
  // 첫 수가 놓여 규칙이 확정됐는지 여부입니다.
  locked: boolean
  // 이번 판의 흑(선공)이라 규칙을 고를 수 있는 사람인지 여부입니다.
  isChooser: boolean
  chooserName: string
  // 연결 끊김·요청 처리 중처럼 잠시 바꿀 수 없는 상태입니다.
  disabled: boolean
  onChange: (allowDoubleThree: boolean) => void
}) {
  if (locked) {
    return (
      <p className={styles.locked}>
        적용 규칙 <strong>{ruleLabel(allowDoubleThree)}</strong>
      </p>
    )
  }
  return (
    <div className={styles.option}>
      <label className={styles.checkbox}>
        <input
          type="checkbox"
          checked={allowDoubleThree}
          disabled={!isChooser || disabled}
          aria-describedby="omok-rule-help"
          onChange={event => onChange(event.target.checked)}
        />
        쌍삼 허용
      </label>
      <p id="omok-rule-help" className={styles.help}>
        {isChooser
          ? '흑(선공)인 내가 첫 수를 두기 전까지 정할 수 있어요.'
          : `흑(선공)인 ${chooserName}님이 첫 수를 두기 전까지 정해요.`}
      </p>
    </div>
  )
}
