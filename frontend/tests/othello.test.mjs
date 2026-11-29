import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  getFlips,
  getLegalMoves,
  getScore,
  getWinner,
  isOthelloState,
} from '../src/features/othello/model.ts'
import { createInitialGame } from './fixtures/othello.ts'

const emptyBoard = () => Array.from({ length: 8 }, () => Array(8).fill(null))

// 프런트엔드는 서버 보드를 변경하지 않고 착수 힌트와 결과 표시만 계산합니다.
test('initial server board has four legal hints and is preserved by display calculations', () => {
  const game = createInitialGame()
  const before = structuredClone(game)
  assert.deepEqual(getLegalMoves(game.board, 'black'), [
    { row: 2, col: 3 },
    { row: 3, col: 2 },
    { row: 4, col: 5 },
    { row: 5, col: 4 },
  ])
  assert.deepEqual(getScore(game.board), { black: 2, white: 2 })
  assert.equal(getWinner(game.board), 'draw')
  assert.deepEqual(game, before)
})

test('occupied, non-capturing, out-of-bounds and fractional cells are never hints', () => {
  const game = createInitialGame()
  for (const position of [
    { row: 3, col: 3 },
    { row: 0, col: 0 },
    { row: -1, col: 3 },
    { row: 8, col: 2 },
    { row: 2, col: 8 },
    { row: 2.5, col: 3 },
  ])
    assert.deepEqual(getFlips(game.board, 'black', position), [])
})

test('hints detect captures in all eight directions without changing the board', () => {
  const board = emptyBoard()
  for (let dr = -1; dr <= 1; dr++) {
    for (let dc = -1; dc <= 1; dc++) {
      if (dr === 0 && dc === 0) continue
      board[3 + dr][3 + dc] = 'white'
      board[3 + 2 * dr][3 + 2 * dc] = 'black'
    }
  }
  const before = structuredClone(board)
  assert.equal(getFlips(board, 'black', { row: 3, col: 3 }).length, 8)
  assert.deepEqual(board, before)
})

test('hints stop at gaps, the board edge, and the first own disc', () => {
  const board = emptyBoard()
  board[0] = [null, 'white', 'black', 'white', 'black', null, null, null]
  assert.deepEqual(getFlips(board, 'black', { row: 0, col: 0 }), [{ row: 0, col: 1 }])
  board[0][2] = null
  assert.deepEqual(getFlips(board, 'black', { row: 0, col: 0 }), [])
  board[0] = [null, 'white', 'white', 'white', 'white', 'white', 'white', 'white']
  assert.deepEqual(getFlips(board, 'black', { row: 0, col: 0 }), [])
  board[0][7] = 'black'
  assert.equal(getFlips(board, 'black', { row: 0, col: 0 }).length, 6)
})

test('display counts only occupied cells and supports both winners', () => {
  for (const color of ['black', 'white']) {
    const board = emptyBoard()
    board[0][0] = color
    assert.equal(getWinner(board), color)
    assert.equal(getScore(board)[color], 1)
  }
})

test('othello snapshots reject malformed boards, colors and last moves', () => {
  const game = createInitialGame()
  assert.equal(isOthelloState(game), true)
  assert.equal(isOthelloState({ ...game, status: 'finished', currentTurn: null }), true)
  for (const invalid of [
    null,
    {},
    { ...game, board: [] },
    { ...game, currentTurn: 'red' },
    { ...game, passedPlayer: 'red' },
    { ...game, moveCount: 0.5 },
    { ...game, lastMove: { row: 8, col: 0 } },
    { ...game, lastMove: { row: 2.5, col: 3 } },
  ])
    assert.equal(isOthelloState(invalid), false)
})
