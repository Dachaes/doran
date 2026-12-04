import { useQuery } from '@tanstack/react-query'
import { backendOrigin } from '../../config/backend'
import { fetchHealth } from './healthApi'

// 홈·게임 로비에 들어올 때 서버 상태를 한 번 확인합니다. 잠든 서버를 미리 깨우는 목적도 있습니다.
// 같은 queryKey를 쓰므로 홈 → 로비로 이동해도 다시 호출하지 않고 처음 받은 결과를 함께 씁니다.
// data가 undefined이면 아직 확인 중이고, 'UP' 또는 'DOWN'이면 확인이 끝난 것입니다.
export function useServerHealth(enabled = true) {
  return useQuery({
    queryKey: ['server-health'],
    queryFn: ({ signal }) => fetchHealth(backendOrigin, signal),
    enabled,
    // 지금은 재시도하지 않고, 결과도 다시 받지 않습니다.
    retry: false,
    staleTime: Infinity,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}
