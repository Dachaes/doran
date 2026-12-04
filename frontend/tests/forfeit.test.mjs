import assert from 'node:assert/strict'
import { test } from 'node:test'
import { isBellState } from '../src/features/bell/model.ts'
import { isConnectFourState } from '../src/features/connect-four/model.ts'
import { isMemoryState } from '../src/features/memory/model.ts'
import { isMoleState } from '../src/features/mole/model.ts'
import { isOmokState } from '../src/features/omok/model.ts'
import { getGameResult, isOthelloState } from '../src/features/othello/model.ts'
import { isPongState } from '../src/features/pong/model.ts'
import { forfeitMessage, forfeitPlayerOf } from '../src/features/room/forfeit/forfeit.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'

// 기권으로 끝난 판은 정상 종료 조건(목표 점수, 승리한 줄, 모든 짝)을 갖추지 않습니다.
// 이런 상태도 서버가 보낸 기권 결과로 받아들이고, 기권이 없을 때는 지금처럼 거절하는지 확인합니다.

const ids = new Set(['host', 'guest'])
const players = [
  { playerId: 'host', nickname: '민서', color: 'black' },
  { playerId: 'guest', nickname: '지훈', color: 'white' },
]

// 커넥트 4 방 응답입니다. 다른 게임의 검사도 같은 방 검증 경로(isRoomSnapshot)를 거칩니다.
const emptyBoard = () => Array.from({ length: 6 }, () => Array(7).fill(null))
const playing = {
  board: emptyBoard(),
  currentTurn: 'white',
  status: 'playing',
  lastMove: { row: 5, col: 3 },
  winner: null,
  winningLine: [],
  moveCount: 1,
}
// 백(guest)이 기권해 흑(host)이 이긴 상태입니다. 네 개를 잇지 않았으므로 승리한 줄이 없습니다.
const forfeited = { ...playing, currentTurn: null, status: 'finished', winner: 'black' }
playing.board[5][3] = 'black'
const room = {
  code: 'ABCDEF',
  gameType: 'connect-four',
  status: 'playing',
  revision: 3,
  gameNumber: 1,
  rematchReadyPlayerIds: [],
  readyPlayerIds: [],
  othello: null,
  connectFour: playing,
  players,
  presence: ['host', 'guest'].map(playerId => ({
    playerId,
    connected: true,
    reconnectDeadline: null,
  })),
  expiresAt: '2026-12-02T06:00:00Z',
  serverTime: '2026-12-02T00:00:00Z',
  closeReason: null,
  forfeitPlayerId: null,
}

// 승자는 각 게임 상태에 서버가 담아 보냅니다. 기권 기록은 안내 문구에만 씁니다.
test('forfeit messages are shown from each player’s point of view', () => {
  const ended = { ...room, forfeitPlayerId: 'guest' }
  assert.equal(forfeitPlayerOf(room), null)
  // 이 필드가 생기기 전에 저장된 복구 상태에는 값이 없습니다.
  assert.equal(forfeitPlayerOf({ players }), null)
  assert.equal(forfeitMessage(room, 'host'), null)
  assert.equal(forfeitMessage(ended, 'guest'), '내가 기권해 이번 판이 끝났어요.')
  assert.equal(forfeitMessage(ended, 'host'), '지훈님이 기권해 이번 판이 끝났어요.')
})

test('room snapshots accept a forfeit only on a finished game of a room player', () => {
  const ended = { ...room, status: 'finished', connectFour: forfeited, forfeitPlayerId: 'guest' }
  assert.equal(isRoomSnapshot(ended), true)
  // 기권 뒤 방이 닫혀도 결과를 계속 보여 줍니다.
  assert.equal(isRoomSnapshot({ ...ended, status: 'closed', closeReason: 'left' }), true)
  // 기권 필드가 없는 예전 복구 상태도 그대로 읽습니다.
  const { forfeitPlayerId: _unused, ...legacy } = room
  assert.equal(isRoomSnapshot(legacy), true)
  for (const invalid of [
    // 진행 중인 방에는 기권 기록이 있을 수 없습니다.
    { ...room, forfeitPlayerId: 'guest' },
    // 방 참가자가 아닌 ID는 거절합니다.
    { ...ended, forfeitPlayerId: 'stranger' },
    // 기권 기록이 있으면 판도 끝나 있어야 합니다.
    { ...ended, status: 'closed', closeReason: 'left', connectFour: playing },
    // 기권이 없는데 승리한 줄 없이 승자만 있는 판은 잘못된 응답입니다.
    { ...ended, forfeitPlayerId: null },
    // 대기실에는 판도 기권도 없습니다.
    { ...room, status: 'waiting', connectFour: null, forfeitPlayerId: 'guest' },
  ]) {
    assert.equal(isRoomSnapshot(invalid), false)
  }
})

test('turn board games accept a forfeit winner without a winning line', () => {
  assert.equal(isConnectFourState(forfeited, true), true)
  assert.equal(isConnectFourState(forfeited), false)
  // 기권으로 끝난 판에는 승자가 있어야 하고, 차례는 없어야 합니다.
  assert.equal(isConnectFourState({ ...forfeited, winner: null }, true), false)
  assert.equal(isConnectFourState({ ...forfeited, currentTurn: 'white' }, true), false)
  assert.equal(isConnectFourState({ ...forfeited, winningLine: [{ row: 5, col: 0 }] }, true), false)

  const omok = {
    board: Array.from({ length: 15 }, () => Array(15).fill(null)),
    currentTurn: null,
    status: 'finished',
    lastMove: null,
    winner: 'white',
    winningLine: [],
    allowDoubleThree: false,
    moveCount: 0,
  }
  assert.equal(isOmokState(omok, true), true)
  assert.equal(isOmokState(omok), false)
  assert.equal(isOmokState({ ...omok, winner: null }, true), false)
  assert.equal(isOmokState({ ...omok, currentTurn: 'black' }, true), false)
  assert.equal(isOmokState({ ...omok, winningLine: [{ row: 7, col: 0 }] }, true), false)
})

test('othello forfeits show the server winner regardless of the disc count', () => {
  // 흑이 돌은 더 많지만 흑이 기권했으므로 서버가 백을 승자로 보냅니다.
  const board = Array.from({ length: 8 }, () => Array(8).fill(null))
  board[0] = ['black', 'black', 'black', 'white', null, null, null, null]
  const othello = {
    board,
    currentTurn: null,
    status: 'finished',
    lastMove: null,
    passedPlayer: null,
    moveCount: 0,
    winner: 'white',
  }
  assert.equal(getGameResult(othello, 'black').outcome, 'lose')
  assert.equal(getGameResult(othello, 'white').outcome, 'win')
  assert.deepEqual(getGameResult(othello, 'white').score, { black: 3, white: 1 })
  assert.equal(isOthelloState(othello, true), true)
  // 기권으로 끝난 판에는 반드시 승자가 있어야 합니다.
  assert.equal(isOthelloState({ ...othello, winner: null }, true), false)
})

test('whack-a-mole forfeits name the player who did not forfeit regardless of score', () => {
  const mole = {
    startsAt: '2026-12-02T00:00:03Z',
    endsAt: '2026-12-02T00:00:33Z',
    pausedAt: null,
    finished: true,
    holes: Array(16).fill(null),
    // 기권한 host가 점수는 더 높습니다.
    scores: [
      { playerId: 'host', score: 200, hits: 2, misses: 0, combo: 2, bestCombo: 2 },
      { playerId: 'guest', score: 0, hits: 0, misses: 0, combo: 0, bestCombo: 0 },
    ],
    winnerPlayerId: 'guest',
  }
  assert.equal(isMoleState(mole, ids, 'host'), true)
  // 기권한 사람이 승자로 오거나 승자가 없으면 잘못된 응답입니다.
  assert.equal(isMoleState({ ...mole, winnerPlayerId: 'host' }, ids, 'host'), false)
  assert.equal(isMoleState({ ...mole, winnerPlayerId: null }, ids, 'host'), false)
})

test('timing bell forfeits can end before the start and without anyone ringing', () => {
  const bell = {
    targetSeconds: 7,
    startsAt: null,
    endsAt: null,
    pausedAt: null,
    finished: true,
    winnerPlayerId: 'host',
    results: [...ids].map(playerId => ({
      playerId,
      rang: false,
      elapsedMillis: null,
      errorMillis: null,
    })),
  }
  assert.equal(isBellState(bell, ids, 'guest'), true)
  assert.equal(isBellState(bell, ids), false)
  // 기권한 사람이 승자로 오면 잘못된 응답입니다.
  assert.equal(isBellState(bell, ids, 'host'), false)
  assert.equal(isBellState({ ...bell, finished: false }, ids, 'guest'), false)
})

test('pong forfeits do not need the winning score', () => {
  const pong = {
    width: 800,
    height: 1000,
    paddleWidth: 160,
    paddleHeight: 16,
    ballRadius: 12,
    winningScore: 7,
    speed: 420,
    servingPlayerId: 'host',
    serveRemainingMillis: 0,
    paused: false,
    finished: true,
    winnerPlayerId: 'guest',
    paddles: [
      { playerId: 'host', x: 300, y: 944, score: 2 },
      { playerId: 'guest', x: 600, y: 56, score: 1 },
    ],
    ball: { x: 400, y: 700 },
  }
  assert.equal(isPongState(pong, ids, 'host'), true)
  assert.equal(isPongState(pong, ids), false)
  assert.equal(isPongState(pong, ids, 'guest'), false)
})

test('card match forfeits end with pairs left and hide unmatched cards', () => {
  const memory = {
    cards: Array.from({ length: 16 }, (_, index) => ({
      index,
      fruitId: null,
      matched: false,
      revealedByPlayerId: null,
    })),
    scores: [...ids].map(playerId => ({ playerId, score: 0 })),
    startingPlayerId: 'host',
    currentPlayerId: null,
    remainingPairs: 8,
    resolving: false,
    finished: true,
    winnerPlayerId: 'guest',
  }
  assert.equal(isMemoryState(memory, ids, 'host'), true)
  assert.equal(isMemoryState(memory, ids), false)
  assert.equal(isMemoryState(memory, ids, 'guest'), false)
  // 기권으로 끝난 판에서 짝을 찾지 못한 카드가 공개되어 있으면 잘못된 응답입니다.
  const revealed = {
    ...memory,
    cards: memory.cards.map((card, i) =>
      i === 0 ? { ...card, fruitId: 'apple', revealedByPlayerId: 'host' } : card,
    ),
  }
  assert.equal(isMemoryState(revealed, ids, 'host'), false)
})
