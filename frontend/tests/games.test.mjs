import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createInitialGame } from './fixtures/othello.ts'
import {
  gameInfo,
  gameName,
  gameTypes,
  isGameType,
  lobbyPath,
  roomPath,
} from '../src/features/room/model/gameType.ts'
import { gameStates } from '../src/features/room/model/gameState.ts'
import { isRoomSnapshot } from '../src/features/room/model/roomSnapshot.ts'
import { games } from '../src/features/home/catalog/games.ts'

// 게임 목록은 gameTypes 한 곳에서 관리합니다. 홈 카드·표시 문구·상태 규칙이 모두 같은 목록을 따르는지,
// 그리고 어떤 게임도 안내 문구가 비어 있지 않은지 확인합니다.
test('every listed game has a home card, display texts and a state rule', () => {
  assert.deepEqual(
    games.map(game => game.id),
    [...gameTypes],
  )
  assert.deepEqual(Object.keys(gameInfo).sort(), [...gameTypes].sort())
  assert.deepEqual(Object.keys(gameStates).sort(), [...gameTypes].sort())
  for (const gameType of gameTypes) {
    const { stones, ...texts } = gameInfo[gameType]
    assert.equal(typeof stones, 'boolean', gameType)
    for (const [field, text] of Object.entries(texts)) {
      assert.ok(typeof text === 'string' && text.trim().length > 0, `${gameType}.${field}`)
    }
    const card = games.find(game => game.id === gameType)
    assert.equal(card.name, gameName(gameType))
    assert.equal(card.path, `/games/${gameType}`)
    assert.equal(roomPath(gameType, 'ABCDEF'), `${lobbyPath(gameType)}/room/ABCDEF`)
  }
  // 흑돌·백돌로 겨루는 게임만 대기실 참가자 옆에 돌 그림을 표시합니다.
  assert.deepEqual(
    gameTypes.filter(gameType => gameInfo[gameType].stones),
    ['othello', 'omok'],
  )
})

// 목록에 없는 값은 대소문자가 다르거나 객체 기본 속성 이름이어도 게임 종류로 인정하지 않습니다.
test('game type guard accepts only listed ids', () => {
  for (const value of ['chess', 'OTHELLO', '', 'constructor', 'toString', null, undefined, 1]) {
    assert.equal(isGameType(value), false, String(value))
  }
  assert.ok(gameTypes.every(isGameType))
})

// 상태 규칙 표에 없는 게임 종류의 방 응답은 다른 필드가 정상이어도 거절합니다.
test('room snapshots of unknown game types are rejected', () => {
  const room = {
    gameType: 'othello',
    code: 'ABCDEF',
    status: 'waiting',
    revision: 1,
    gameNumber: 1,
    rematchReadyPlayerIds: [],
    readyPlayerIds: [],
    closeReason: null,
    serverTime: new Date().toISOString(),
    expiresAt: new Date(Date.now() + 60000).toISOString(),
    game: createInitialGame(),
    players: [{ playerId: 'host', nickname: '민서', color: 'black', userId: null }],
    presence: [{ playerId: 'host', connected: true, reconnectDeadline: null }],
  }
  // 오셀로는 방을 만들 때 보드도 생기므로 대기실에서도 보드가 있는 응답이 정상입니다.
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, game: null }), false)
  assert.equal(isRoomSnapshot({ ...room, gameType: 'chess' }), false)
  assert.equal(isRoomSnapshot({ ...room, gameType: undefined }), false)
})
