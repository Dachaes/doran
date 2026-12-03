import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createInitialGame } from './fixtures/othello.ts'
import {
  gameGenres,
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
    const { stones, genres, ...texts } = gameInfo[gameType]
    assert.equal(typeof stones, 'boolean', gameType)
    // 장르는 등록된 값만 쓰고, detail의 마지막 단어(예: '전략', '시간 감각')를 반드시 포함합니다.
    assert.ok(genres.length > 0 && genres.every(genre => gameGenres.includes(genre)), gameType)
    const lastDetail = texts.detail.split('·').at(-1).trim().replace(/\s/g, '')
    assert.ok(genres.includes(lastDetail), `${gameType}.genres`)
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
    othello: null,
    players: [{ playerId: 'host', nickname: '민서', color: 'black' }],
    presence: [{ playerId: 'host', connected: true, reconnectDeadline: null }],
  }
  assert.equal(isRoomSnapshot(room), true)
  assert.equal(isRoomSnapshot({ ...room, othello: undefined }), true)
  // 오델로도 다른 게임처럼 방장이 시작을 눌러야 보드가 생기므로, 대기실 응답에 보드가 있으면 잘못된 응답입니다.
  assert.equal(isRoomSnapshot({ ...room, othello: createInitialGame() }), false)
  assert.equal(isRoomSnapshot({ ...room, gameType: 'chess' }), false)
  assert.equal(isRoomSnapshot({ ...room, gameType: undefined }), false)
})
