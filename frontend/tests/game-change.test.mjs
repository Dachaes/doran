import assert from 'node:assert/strict'
import { test, beforeEach, afterEach } from 'node:test'
import { QueryClient } from '@tanstack/react-query'
import { createInitialGame } from './fixtures/othello.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { readSession, readActiveRoom, saveSession } from '../src/features/room/model/session.ts'
import {
  readRoomSnapshot,
  saveRoomSnapshot,
} from '../src/features/room/recovery/recoveryStorage.ts'
import { roomQueryKey } from '../src/features/room/model/roomCache.ts'
import { adoptChangedGame, changedGameSession } from '../src/features/room/gameChange/gameSwitch.ts'

// 브라우저 저장소를 Node에서 흉내 냅니다. 각 테스트마다 빈 저장소로 시작합니다.
const originalStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage')
beforeEach(() => {
  const values = new Map()
  Object.defineProperty(globalThis, 'sessionStorage', {
    configurable: true,
    value: {
      getItem: key => values.get(key) ?? null,
      setItem: (key, value) => values.set(key, value),
      removeItem: key => values.delete(key),
    },
  })
})
afterEach(() => {
  if (originalStorage) Object.defineProperty(globalThis, 'sessionStorage', originalStorage)
  else delete globalThis.sessionStorage
})

const session = { gameType: 'othello', playerId: 'host-id', token: 'secret-token' }
const players = [
  { playerId: 'host-id', nickname: '민서', color: 'black' },
  { playerId: 'guest-id', nickname: '지훈', color: 'white' },
]
const presence = players.map(player => ({
  playerId: player.playerId,
  connected: true,
  reconnectDeadline: null,
}))

// 오델로 판이 끝난 결과 화면입니다. 게임 변경은 이 상태에서만 시작할 수 있습니다.
function finishedOthello(overrides = {}) {
  return {
    gameType: 'othello',
    code: 'ABCDEF',
    status: 'finished',
    revision: 9,
    gameNumber: 1,
    rematchReadyPlayerIds: [],
    readyPlayerIds: [],
    closeReason: null,
    forfeitPlayerId: null,
    gameChooserPlayerId: null,
    rematchDeclinedPlayerId: null,
    serverTime: new Date().toISOString(),
    expiresAt: new Date(Date.now() + 60000).toISOString(),
    othello: { ...createInitialGame(), status: 'finished' },
    players,
    presence,
    ...overrides,
  }
}

// 게임 변경을 확인한 뒤 서버가 보내는 새 게임의 대기실입니다.
function omokWaitingRoom() {
  return {
    ...finishedOthello(),
    gameType: 'omok',
    status: 'waiting',
    revision: 11,
    gameNumber: 2,
    forfeitPlayerId: null,
    othello: null,
  }
}

test('room snapshots accept a chooser or a decline only on a finished game of a member', () => {
  assert.equal(isRoomSnapshot(finishedOthello({ gameChooserPlayerId: 'host-id' })), true)
  assert.equal(isRoomSnapshot(finishedOthello({ rematchDeclinedPlayerId: 'guest-id' })), true)
  // 이 필드가 없던 때 저장된 복구 상태도 읽을 수 있어야 합니다.
  const legacy = finishedOthello()
  delete legacy.gameChooserPlayerId
  delete legacy.rematchDeclinedPlayerId
  assert.equal(isRoomSnapshot(legacy), true)
  assert.equal(isRoomSnapshot(finishedOthello({ gameChooserPlayerId: 'stranger' })), false)
  assert.equal(isRoomSnapshot(finishedOthello({ rematchDeclinedPlayerId: 'stranger' })), false)
  assert.equal(
    isRoomSnapshot({ ...omokWaitingRoom(), gameChooserPlayerId: 'host-id' }),
    false,
    '대기실에는 고르는 사람이 없어야 합니다.',
  )
  assert.equal(
    isRoomSnapshot(
      finishedOthello({ status: 'closed', closeReason: 'left', gameChooserPlayerId: 'host-id' }),
    ),
    false,
    '방이 닫히면 서버가 고르는 사람을 비웁니다.',
  )
  // 바뀐 게임의 대기실은 지난 판 상태 없이 올바른 응답입니다.
  assert.equal(isRoomSnapshot(omokWaitingRoom()), true)
})

test('adopting the changed game moves the session, recovery board and cache to the new game', () => {
  const client = new QueryClient()
  const before = finishedOthello()
  saveSession(before.code, session)
  saveRoomSnapshot(before, session)
  client.setQueryData(roomQueryKey(before.code, session.playerId, 'othello'), before)

  const changed = omokWaitingRoom()
  const next = adoptChangedGame(client, changed.code, session, 'omok', changed)

  // 토큰과 참가 ID는 그대로이고 게임 종류만 바뀝니다.
  assert.deepEqual(next, { ...session, gameType: 'omok' })
  assert.deepEqual(readSession(changed.code, 'omok'), next)
  assert.equal(readActiveRoom('omok'), changed.code)
  assert.deepEqual(readRoomSnapshot(changed.code, next), changed)
  assert.deepEqual(
    client.getQueryData(roomQueryKey(changed.code, session.playerId, 'omok')),
    changed,
  )
  // 지난 게임의 참가 정보·복구 보드·캐시는 남지 않습니다. 옛 주소로 다시 들어가도 지난 판을 보여 주지 않습니다.
  assert.equal(readSession(changed.code, 'othello'), null)
  assert.equal(readActiveRoom('othello'), null)
  assert.equal(readRoomSnapshot(changed.code, session), undefined)
  assert.equal(
    client.getQueryData(roomQueryKey(changed.code, session.playerId, 'othello')),
    undefined,
  )
  // 저장소가 막혀 있어도 새 주소의 화면이 메모리에서 참가 정보를 찾을 수 있습니다.
  assert.deepEqual(changedGameSession(changed.code, 'omok'), next)
  assert.equal(changedGameSession(changed.code, 'othello'), undefined)
  assert.equal(changedGameSession('ZZZZZZ', 'omok'), undefined)
})

test('adopting without a room only moves the session (found by invite lookup)', () => {
  const client = new QueryClient()
  saveSession('ABCDEF', session)
  const next = adoptChangedGame(client, 'ABCDEF', session, 'snake')
  assert.deepEqual(readSession('ABCDEF', 'snake'), next)
  assert.equal(readSession('ABCDEF', 'othello'), null)
  assert.equal(client.getQueryData(roomQueryKey('ABCDEF', session.playerId, 'snake')), undefined)
})
