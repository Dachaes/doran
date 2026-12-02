import { useCallback, useRef } from 'react'

// 버튼을 빠르게 두 번 눌러도 요청이 하나만 나가게 하는 잠금입니다.
// React가 다음 화면을 그리기 전(isPending이 아직 false인 순간)에 이어지는 클릭도 ref로 막습니다.
// 실패한 요청의 오류는 각 mutation의 error로 화면에 표시하므로 여기서는 예외를 삼킵니다.
// 사용 예: const submit = useSubmitLock(); submit(() => mutation.mutateAsync(input))
export function useSubmitLock() {
  const submitting = useRef(false)
  return useCallback(async (action: () => Promise<unknown>) => {
    if (submitting.current) {
      return
    }
    submitting.current = true
    try {
      await action()
    } catch {
      /* 오류 표시와 최신 상태 재조회는 공통 mutation(useGameMutation)이 처리합니다. */
    } finally {
      submitting.current = false
    }
  }, [])
}
