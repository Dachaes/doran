import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createInitialGame } from './fixtures/othello.ts'
import { keepNewestRoom } from '../src/features/room/model/roomCache.ts'
import {
  decodeRoomMessage,
  resumeAction,
  roomSocketUrl,
} from '../src/features/room/realtime/protocol.ts'

const room = {
  gameType: 'othello',
  code: 'ABCDEF',
  status: 'playing',
  revision: 1,
  expiresAt: '2026-12-01T00:00:00Z',
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  presence: [
    { playerId: 'one', connected: true, reconnectDeadline: null },
    { playerId: 'two', connected: true, reconnectDeadline: null },
  ],
  closeReason: null,
  serverTime: '2026-11-10T00:00:00Z',
  // 진행 중인 판이 있으면 두 사람이 모두 있어야 올바른 응답입니다.
  players: [
    { playerId: 'one', nickname: '민서', color: 'black' },
    { playerId: 'two', nickname: '지훈', color: 'white' },
  ],
  othello: createInitialGame(),
}

// 실제 전송 순서가 뒤집히거나 중복되어도 보드가 이전 버전으로 돌아가지 않아야 합니다.
test('HTTP and socket snapshots share monotonic revision handling', () => {
  const latest = { ...room, revision: 4 }
  assert.equal(keepNewestRoom(latest, room), latest)
  assert.equal(keepNewestRoom(latest, { ...latest }), latest)
  assert.equal(keepNewestRoom(room, latest), latest)
  assert.equal(keepNewestRoom(undefined, room), room)
  // 새 판도 방의 revision은 계속 증가합니다. 지난 판의 결과가 새 보드를 덮어쓰지 않아야 합니다.
  const nextGame = { ...room, gameNumber: 2, revision: 65 }
  assert.equal(keepNewestRoom(nextGame, { ...room, status: 'finished', revision: 63 }), nextGame)
})

test('socket protocol accepts snapshots, errors and heartbeat responses', () => {
  assert.deepEqual(decodeRoomMessage(JSON.stringify({ type: 'room', room })), {
    type: 'room',
    room,
  })
  assert.deepEqual(decodeRoomMessage('{"type":"pong"}'), { type: 'pong' })
  const error = {
    type: 'error',
    error: { code: 'INVALID_SESSION', message: '인증 실패' },
    status: 401,
  }
  assert.deepEqual(decodeRoomMessage(JSON.stringify(error)), error)
})

test('malformed frames cannot become the rendered board', () => {
  for (const raw of [
    'broken',
    'null',
    '{}',
    '{"type":"unknown"}',
    JSON.stringify({ type: 'room', room: { ...room, revision: -1 } }),
    JSON.stringify({ type: 'room', room: { ...room, othello: { ...room.othello, board: [] } } }),
    JSON.stringify({ type: 'room', room: { ...room, gameNumber: 0 } }),
    JSON.stringify({ type: 'room', room: { ...room, gameType: undefined } }),
    JSON.stringify({ type: 'room', room: { ...room, rematchReadyPlayerIds: ['outsider'] } }),
    JSON.stringify({ type: 'room', room: { ...room, rematchReadyPlayerIds: ['one', 'one'] } }),
    // 대기실 준비 목록도 이 방 참가자만 담아야 하고, 방장(첫 참가자)은 준비 대신 시작을 누릅니다.
    JSON.stringify({ type: 'room', room: { ...room, readyPlayerIds: undefined } }),
    JSON.stringify({ type: 'room', room: { ...room, readyPlayerIds: ['outsider'] } }),
    JSON.stringify({ type: 'room', room: { ...room, readyPlayerIds: ['one'] } }),
  ]) {
    assert.equal(decodeRoomMessage(raw), null)
  }
})

test('socket URLs follow page encryption and contain no participant token', () => {
  assert.equal(
    roomSocketUrl('http://192.168.0.10:5173', 'ABCDEF', 'othello'),
    'ws://192.168.0.10:5173/ws/games/othello/rooms/ABCDEF',
  )
  assert.equal(
    roomSocketUrl('https://nolja.example', 'ABCDEF', 'whack-a-mole'),
    'wss://nolja.example/ws/games/whack-a-mole/rooms/ABCDEF',
  )
})

// 메시지가 뜸한 게임에서 탭으로 돌아올 때 정상 연결을 끊지 않아야 합니다.
test('returning to the tab probes a quiet healthy connection instead of reconnecting', () => {
  // ping 주기(15초) 직후처럼 조용했던 연결도 먼저 ping으로 확인합니다.
  assert.equal(resumeAction('connected', 0), 'probe')
  assert.equal(resumeAction('connected', 16000), 'probe')
  // 서버가 이미 끊었을 만큼(45초) 응답이 없었다면 기다리지 않고 바로 다시 연결합니다.
  assert.equal(resumeAction('connected', 45000), 'reconnect')
  // 연결 중이 아니었다면 마지막 수신 시각과 관계없이 다시 연결합니다.
  for (const status of ['connecting', 'reconnecting', 'offline']) {
    assert.equal(resumeAction(status, 0), 'reconnect')
  }
})
