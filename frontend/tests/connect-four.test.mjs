import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  columnLabel,
  isConnectFourState,
  landingRow,
  PIECE_LABEL,
} from '../src/features/connect-four/model.ts'
import { boardResult } from '../src/features/board/model.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { decodeRoomMessage } from '../src/features/room/realtime/protocol.ts'
import { gameInfo, gameName, isGameType, roomPath } from '../src/features/room/model/gameType.ts'
import { games } from '../src/features/home/catalog/games.ts'

// 6행 × 7열 빈 판입니다. 0행이 맨 위, 5행이 맨 아래입니다.
const emptyBoard = () => Array.from({ length: 6 }, () => Array(7).fill(null))
// 서버가 첫 상태로 보내는 형태입니다. 선공(black) 차례, 아직 둔 수 없음.
const game = {
  board: emptyBoard(),
  currentTurn: 'black',
  status: 'playing',
  lastMove: null,
  winner: null,
  winningLine: [],
  moveCount: 0,
}
// 맨 아래 줄 0~3열에 선공이 가로 네 개를 이은 종료 상태입니다.
const line = [0, 1, 2, 3].map(col => ({ row: 5, col }))
const won = {
  ...game,
  board: emptyBoard().map((row, r) =>
    r === 5 ? row.map((_, c) => (c < 4 ? 'black' : null)) : row,
  ),
  currentTurn: null,
  status: 'finished',
  lastMove: { row: 5, col: 3 },
  winner: 'black',
  winningLine: line,
  moveCount: 7,
}
const room = {
  code: 'ABCDEF',
  gameType: 'connect-four',
  status: 'playing',
  revision: 3,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  connectFour: game,
  players: [
    { playerId: 'host', nickname: '민서', color: 'black' },
    { playerId: 'guest', nickname: '지훈', color: 'white' },
  ],
  presence: ['host', 'guest'].map(playerId => ({
    playerId,
    connected: true,
    reconnectDeadline: null,
  })),
  expiresAt: '2026-12-02T06:00:00Z',
  serverTime: '2026-12-02T00:00:00Z',
  closeReason: null,
}

test('server connect four states are accepted only with a 6×7 board and consistent finish fields', () => {
  assert.equal(isConnectFourState(game), true)
  assert.equal(isConnectFourState(won), true)
  assert.equal(isConnectFourState({ ...won, winner: null, winningLine: [] }), true)
  // 한 수로 두 줄을 완성하면 4칸보다 많은 칸이 승리한 줄로 올 수 있습니다.
  assert.equal(
    isConnectFourState({ ...won, winningLine: [...line, { row: 4, col: 3 }, { row: 3, col: 3 }] }),
    true,
  )
  for (const invalid of [
    null,
    { ...game, board: emptyBoard().slice(1) },
    { ...game, board: emptyBoard().map(row => row.slice(1)) },
    { ...game, board: emptyBoard().map(row => row.map(() => 'red')) },
    { ...game, moveCount: -1 },
    { ...game, moveCount: 43 },
    { ...game, currentTurn: null },
    { ...game, winner: 'black' },
    { ...game, lastMove: { row: 6, col: 0 } },
    { ...game, lastMove: { row: 0, col: 7 } },
    { ...won, currentTurn: 'white' },
    { ...won, winningLine: line.slice(1) },
    { ...won, winningLine: [...line.slice(1), { row: 2.5, col: 0 }] },
  ]) {
    assert.equal(isConnectFourState(invalid), false)
  }
})

test('the preview row is the lowest empty cell of a column and full columns have none', () => {
  assert.equal(landingRow(game.board, 0), 5)
  assert.equal(landingRow(won.board, 0), 4)
  assert.equal(landingRow(won.board, 6), 5)
  const full = emptyBoard().map((row, r) =>
    row.map((_, c) => (c === 2 ? (r % 2 ? 'white' : 'black') : null)),
  )
  assert.equal(landingRow(full, 2), -1)
  assert.equal(columnLabel(0), '1열')
  assert.equal(columnLabel(6), '7열')
  assert.deepEqual(PIECE_LABEL, { black: '빨강', white: '노랑' })
})

test('results are described from each player’s own color', () => {
  assert.equal(boardResult(won.winner, 'black').outcome, 'win')
  assert.equal(boardResult(won.winner, 'white').outcome, 'lose')
  assert.equal(boardResult(null, 'white').title, '무승부예요')
})

test('room snapshots require connect four state only after the host starts the game', () => {
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, connectFour: null }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished' }), false)
  assert.equal(isRoomSnapshot({ ...room, status: 'finished', connectFour: won }), true)
  assert.equal(isRoomSnapshot({ ...room, connectFour: won }), false)
  // 두 사람이 들어왔어도 방장이 시작하기 전에는 대기실이므로 판이 없습니다.
  const lobby = { ...room, status: 'waiting', connectFour: null }
  assert.equal(isRoomSnapshot(lobby), true)
  assert.equal(isRoomSnapshot({ ...room, status: 'waiting' }), false)
  // 다른 게임의 상태 필드가 채워져 있어도 커넥트 4 방은 connectFour만 봅니다.
  assert.equal(isRoomSnapshot({ ...room, connectFour: null, omok: game }), false)
  const moved = {
    ...room,
    revision: 4,
    connectFour: {
      ...game,
      board: emptyBoard().map((row, r) =>
        r === 5 ? row.map((_, c) => (c === 3 ? 'black' : null)) : row,
      ),
      currentTurn: 'white',
      lastMove: { row: 5, col: 3 },
      moveCount: 1,
    },
  }
  assert.deepEqual(
    decodeRoomMessage(JSON.stringify({ type: 'room', room: moved })).room.connectFour,
    moved.connectFour,
  )
})

test('connect four follows snake in the catalog with its own route and texts', () => {
  // 개발 순서대로 표시하므로 뱀 게임 바로 다음입니다. 이후 게임(점프 타워)은 그 뒤에 붙습니다.
  const index = games.findIndex(game => game.id === 'connect-four')
  assert.equal(games[index - 1].id, 'snake')
  assert.equal(games[index].path, '/games/connect-four')
  assert.equal(isGameType('connect-four'), true)
  assert.equal(gameName('connect-four'), '커넥트 4')
  assert.equal(gameInfo['connect-four'].stones, false)
  assert.equal(roomPath('connect-four', room.code), '/games/connect-four/room/ABCDEF')
})
