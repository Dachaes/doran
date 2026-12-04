// 서버 상태 확인 결과입니다. 'UP'이면 서버가 깨어 있고, 'DOWN'이면 연결하지 못했거나 오류 응답을 받은 것입니다.
export type ServerHealth = 'UP' | 'DOWN'

// GET /api/health를 한 번 호출해 서버 상태를 돌려줍니다.
// 무료 배포 서버는 잠들어 있으면 깨어나는 데 오래 걸리므로, 방 API(8초)보다 넉넉히 60초까지 기다립니다.
// 실패해도 예외를 던지지 않고 'DOWN'을 돌려줘, 화면이 오류 처리 없이 상태만 읽으면 되게 합니다.
// origin은 backendOrigin을 넘겨받습니다. import.meta.env를 직접 읽지 않아 Node 테스트에서도 불러올 수 있습니다.
export async function fetchHealth(origin: string, signal?: AbortSignal): Promise<ServerHealth> {
  try {
    const timeout = AbortSignal.timeout(60_000)
    const response = await fetch(`${origin}/api/health`, {
      cache: 'no-store',
      signal: signal ? AbortSignal.any([signal, timeout]) : timeout,
    })
    if (!response.ok) {
      return 'DOWN'
    }
    const body = await response.json().catch(() => null)
    return body?.status === 'UP' ? 'UP' : 'DOWN'
  } catch (error) {
    // 화면을 떠나 React Query가 의도적으로 취소한 요청은 실패로 기록하지 않고 그대로 취소시킵니다.
    if (signal?.aborted) {
      throw error
    }
    return 'DOWN'
  }
}
