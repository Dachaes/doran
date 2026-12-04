import assert from 'node:assert/strict'
import { test } from 'node:test'
import { getGameResult } from '../src/features/othello/model.ts'

// 승패는 서버가 보낸 winner를 그대로 쓰고, 점수는 보드에 실제로 놓인 돌만 셉니다.
// 보드가 다 차지 않고 끝난 게임도 같습니다.
test('the same server winner gives opposite outcomes to the two players', () => {
  const board = Array.from({ length: 8 }, () => Array(8).fill(null))
  board[0] = ['black', 'black', 'black', 'white', null, null, null, null]
  const game = { board, winner: 'black' }
  assert.equal(getGameResult(game, 'black').outcome, 'win')
  assert.equal(getGameResult(game, 'white').outcome, 'lose')
  assert.equal(getGameResult(game, 'black').winner, 'black')
  assert.deepEqual(getGameResult(game, 'black').score, { black: 3, white: 1 })
})

// 승자가 없는 경우(무승부)에는 어느 색상에서도 패배로 표시되지 않아야 합니다.
test('a finished game without a winner shows a draw for both colors', () => {
  const board = Array.from({ length: 8 }, (_, row) => Array(8).fill(row < 4 ? 'black' : 'white'))
  for (const color of ['black', 'white']) {
    const result = getGameResult({ board, winner: null }, color)
    assert.equal(result.outcome, 'draw')
    assert.equal(result.title, '무승부예요')
    assert.equal(result.winner, null)
    assert.deepEqual(result.score, { black: 32, white: 32 })
  }
})
