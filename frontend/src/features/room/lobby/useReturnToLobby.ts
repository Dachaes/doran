import { useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { roomApi } from '../api/roomApi'
import { isTerminalError } from '../api/request'
import { roomQueryKey } from '../model/roomCache'
import { clearSession } from '../model/session'
import type { Room, RoomSession } from '../types'

// 로비 복귀에 필요한 서버 퇴장 → 참가 정보/캐시 제거 → 화면 이동을 한곳에서 처리합니다.
export function useReturnToLobby(
  code: string,
  session: RoomSession,
  room: Room | undefined,
  onHome: () => void,
) {
  const client = useQueryClient()
  const submitting = useRef(false)
  // 진행 중인 게임을 나가기 전 화면 중앙 확인창을 띄울지 여부입니다. 확인창은 RoomPage가 그립니다.
  const [confirming, setConfirming] = useState(false)
  const leave = useMutation({ mutationFn: () => roomApi.leave(code, session), retry: false })

  // 이미 종료되었거나 참가 권한이 없는 방에서는 서버 요청 없이 로컬 정보만 정리할 수 있습니다.
  function goToLobby() {
    clearSession(code, session.gameType)
    client.removeQueries({
      queryKey: roomQueryKey(code, session.playerId, session.gameType),
      exact: true,
    })
    onHome()
  }

  async function returnToLobby() {
    if (submitting.current) {
      return
    }
    if (room?.status === 'closed') {
      goToLobby()
      return
    }
    // 진행 중인 게임은 상대의 게임도 끝나므로 확인창에서 한 번 더 묻습니다. 실제 퇴장은 confirmLeave가 합니다.
    if (room?.status === 'playing') {
      setConfirming(true)
      return
    }
    await leaveRoom()
  }

  // 확인창에서 "나가기"를 누른 경우입니다.
  async function confirmLeave() {
    setConfirming(false)
    await leaveRoom()
  }

  // 서버에 퇴장을 알리고 로비로 이동합니다.
  // 대기실의 참가자는 방에서 빠지기만 하고, 그 외에는 방이 닫힙니다(규칙은 서버가 정합니다).
  async function leaveRoom() {
    if (submitting.current) {
      return
    }
    submitting.current = true
    try {
      await leave.mutateAsync()
      goToLobby()
    } catch (error) {
      // 응답을 받기 전에 상대가 퇴장했거나 방이 만료된 경우에도 로비로 돌아갈 수 있습니다.
      // 일시적인 통신 실패이면 화면에 남겨 재시도하게 합니다.
      if (isTerminalError(error)) {
        goToLobby()
      }
    } finally {
      submitting.current = false
    }
  }

  return {
    returnToLobby,
    goToLobby,
    confirming,
    confirmLeave,
    cancelLeave: () => setConfirming(false),
    pending: leave.isPending,
    error: leave.error,
  }
}
