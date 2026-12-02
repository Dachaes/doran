import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  boardResult,
  isBoardGrid,
  isBoardPosition,
  STONE_LABEL,
  turnBoardMessage,
} from '../src/features/board/model.ts'

// 오셀로·오목·커넥트 4가 함께 쓰는 판 게임 공통 함수입니다.

test('board positions must be integer cells inside the given size', () => {
  assert.equal(isBoardPosition({ row: 0, col: 0 }, 8), true)
  assert.equal(isBoardPosition({ row: 5, col: 6 }, 6, 7), true)
  assert.equal(isBoardPosition({ row: 6, col: 0 }, 6, 7), false)
  assert.equal(isBoardPosition({ row: 0, col: 7 }, 6, 7), false)
  assert.equal(isBoardPosition({ row: 1.5, col: 0 }, 8), false)
  assert.equal(isBoardPosition({ row: -1, col: 0 }, 8), false)
  assert.equal(isBoardPosition(null, 8), false)
})

test('board grids must have the exact size and only empty or stone cells', () => {
  const empty = (rows, cols) => Array.from({ length: rows }, () => Array(cols).fill(null))
  assert.equal(isBoardGrid(empty(6, 7), 6, 7), true)
  assert.equal(isBoardGrid(empty(7, 6), 6, 7), false)
  const invalid = empty(8, 8)
  invalid[3][3] = 'red'
  assert.equal(isBoardGrid(invalid, 8), false)
  assert.equal(isBoardGrid('board', 8), false)
})

test('results are described from each player’s own color', () => {
  assert.deepEqual(boardResult('black', 'black'), { outcome: 'win', title: '승리했어요!' })
  assert.deepEqual(boardResult('black', 'white'), { outcome: 'lose', title: '아쉽게 패배했어요' })
  assert.deepEqual(boardResult(null, 'white'), { outcome: 'draw', title: '무승부예요' })
  assert.deepEqual(STONE_LABEL, { black: '흑', white: '백' })
})

test('turn board messages prefer result, closed room, my connection, then opponent connection', () => {
  const base = {
    finished: null,
    closed: false,
    connected: true,
    bothConnected: true,
    playing: '내 차례예요.',
  }
  assert.equal(turnBoardMessage(base), '내 차례예요.')
  assert.equal(
    turnBoardMessage({ ...base, bothConnected: false }),
    '상대 연결을 기다리며 잠시 멈췄어요.',
  )
  assert.equal(
    turnBoardMessage({ ...base, connected: false, bothConnected: false }),
    '연결 복구 중이에요.',
  )
  assert.equal(turnBoardMessage({ ...base, closed: true, connected: false }), '대결이 종료됐어요.')
  assert.equal(
    turnBoardMessage({ ...base, finished: '무승부예요', closed: true, connected: false }),
    '무승부예요',
  )
})
