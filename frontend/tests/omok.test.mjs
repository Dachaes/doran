import assert from 'node:assert/strict'
import { test } from 'node:test'
import { coordinateLabel, isOmokState, ruleLabel, ruleLocked } from '../src/features/omok/model.ts'
import { boardResult } from '../src/features/board/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

const emptyBoard = () => Array.from({ length: 15 }, () => Array(15).fill(null))
// 서버가 첫 상태로 보내는 형태입니다. 흑 차례, 쌍삼 금지, 아직 둔 수 없음.
const game = {
  board: emptyBoard(),
  currentTurn: 'black',
  status: 'playing',
  lastMove: null,
  winner: null,
  winningLine: [],
  allowDoubleThree: false,
  moveCount: 0,
}
const line = [0, 1, 2, 3, 4].map(col => ({ row: 7, col }))
const won = {
  ...game,
  board: emptyBoard().map((row, r) =>
    r === 7 ? row.map((_, c) => (c < 5 ? 'black' : null)) : row,
  ),
  currentTurn: null,
  status: 'finished',
  lastMove: { row: 7, col: 4 },
  winner: 'black',
  winningLine: line,
  moveCount: 9,
}
const room = {
  code: 'ABCDEF',
  gameType: 'omok',
  status: 'playing',
  revision: 3,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  omok: game,
  players: [
    { playerId: 'host', nickname: '민서', color: 'black' },
    { playerId: 'guest', nickname: '지훈', color: 'white' },
  ],
  presence: ['host', 'guest'].map(playerId => ({
    playerId,
    connected: true,
    reconnectDeadline: null,
  })),
  expiresAt: '2026-12-01T06:00:00Z',
  serverTime: '2026-12-01T00:00:00Z',
  closeReason: null,
}

test('server omok states are accepted only with a 15×15 board and consistent finish fields', () => {
  assert.equal(isOmokState(game), true)
  assert.equal(isOmokState(won), true)
  assert.equal(isOmokState({ ...won, winner: null, winningLine: [] }), true)
  for (const invalid of [
    null,
    { ...game, board: emptyBoard().slice(1) },
    { ...game, board: emptyBoard().map(row => row.slice(1)) },
    { ...game, board: emptyBoard().map(row => row.map(() => 'red')) },
    { ...game, allowDoubleThree: 'yes' },
    { ...game, moveCount: -1 },
    { ...game, currentTurn: null },
    { ...game, winner: 'black' },
    { ...game, lastMove: { row: 15, col: 0 } },
    { ...won, currentTurn: 'white' },
    { ...won, winningLine: line.slice(1) },
    // 커넥트 4와 공통 검증을 쓰더라도 오목의 승리한 줄은 정확히 다섯 칸이어야 합니다.
    { ...won, winningLine: [...line, { row: 7, col: 5 }] },
    { ...won, winningLine: [...line.slice(1), { row: 2.5, col: 0 }] },
  ]) {
    assert.equal(isOmokState(invalid), false)
  }
})

test('the rule is chosen only before the first move and is labeled for both players', () => {
  assert.equal(ruleLocked(game), false)
  assert.equal(ruleLocked({ ...game, moveCount: 1 }), true)
  assert.equal(ruleLocked(won), true)
  assert.equal(ruleLabel(true), '쌍삼 허용')
  assert.equal(ruleLabel(false), '쌍삼 금지')
  assert.equal(coordinateLabel({ row: 0, col: 0 }), 'A1')
  assert.equal(coordinateLabel({ row: 14, col: 14 }), 'O15')
})

test('results are described from each player’s own color', () => {
  assert.equal(boardResult(won.winner, 'black').outcome, 'win')
  assert.equal(boardResult(won.winner, 'white').outcome, 'lose')
  assert.equal(boardResult(null, 'white').title, '무승부예요')
})

test('room snapshots require omok state only after the host starts the game', () => {
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, omok: null }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished', omok: won }), true)
  assert.equal(isRoomSnapshot({ ...room, omok: won }), false)
  assert.equal(
    isRoomSnapshot({
      ...room,
      status: 'waiting',
      omok: null,
      players: room.players.slice(0, 1),
      presence: room.presence.slice(0, 1),
    }),
    true,
  )
  // 두 사람이 들어왔어도 방장이 시작하기 전에는 대기실이므로 판이 없습니다. 참가자는 준비할 수 있습니다.
  const lobby = { ...room, status: 'waiting', omok: null }
  assert.equal(isRoomSnapshot(lobby), true)
  assert.equal(isRoomSnapshot({ ...lobby, readyPlayerIds: ['guest'] }), true)
  assert.equal(isRoomSnapshot({ ...lobby, readyPlayerIds: ['host'] }), false)
  assert.equal(isRoomSnapshot({ ...lobby, status: 'closed', closeReason: 'left' }), true)
  // 대기실에서 방장이 나가면 host_left 사유로 닫힙니다. 모르는 사유는 거절합니다.
  assert.equal(isRoomSnapshot({ ...lobby, status: 'closed', closeReason: 'host_left' }), true)
  assert.equal(isRoomSnapshot({ ...lobby, status: 'closed', closeReason: 'kicked' }), false)
  // 참가자가 나가 방장 혼자 남은 대기실도 정상 응답입니다.
  assert.equal(
    isRoomSnapshot({
      ...lobby,
      players: room.players.slice(0, 1),
      presence: room.presence.slice(0, 1),
    }),
    true,
  )
  assert.equal(isRoomSnapshot({ ...room, status: 'waiting' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'closed', closeReason: 'left' }), true)
  const allowed = { ...room, revision: 4, omok: { ...game, allowDoubleThree: true } }
  assert.deepEqual(
    decodeRoomMessage(JSON.stringify({ type: 'room', room: allowed })).room.omok,
    allowed.omok,
  )
})

test('omok is appended after card matching in the catalog with its own route and game type', () => {
  const ids = games.map(game => game.id)
  assert.equal(ids.indexOf('omok'), ids.indexOf('card-match') + 1)
  assert.equal(games.find(game => game.id === 'omok').path, '/games/omok')
  assert.equal(isGameType('omok'), true)
  assert.equal(gameName('omok'), '오목')
  assert.equal(roomPath('omok', room.code), '/games/omok/room/ABCDEF')
})
