import type { Admission, RoomSession } from '../types.ts'

// 이 파일은 "어떤 게임이 있는지"와 "게임마다 화면에 보여 줄 이름·안내 문구"의 단일 출처입니다.
// 새 게임을 추가할 때는 gameTypes 맨 뒤에 ID를 넣고 gameInfo에 항목을 채우세요.
// 게임별 값을 Record<GameType, …>로 적은 다른 파일(상태 검사, 게임 화면, 아이콘)은
// 새 게임의 항목이 빠져 있으면 빌드 오류로 알려 줍니다.

// 서버와 URL이 쓰는 게임 ID입니다. 개발한 순서이며, 홈 화면의 게임 카드와 복귀 카드도 이 순서로 표시합니다.
// 새 게임은 맨 뒤에 추가합니다.
export const gameTypes = [
  'othello',
  'whack-a-mole',
  'timing-bell',
  'pong',
  'card-match',
  'omok',
  'snake',
  'connect-four',
  'jump-tower',
  'cake-stack',
] as const

// 배열에 적힌 값들로 타입을 만듭니다. gameTypes에 ID를 추가하면 GameType에도 자동으로 추가됩니다.
export type GameType = (typeof gameTypes)[number]

// 홈 화면 필터 버튼에 쓰는 게임 장르입니다. 버튼 너비를 맞추기 위해 5글자 이하로 적습니다.
// 새 장르를 쓰려면 여기에 먼저 추가하세요. 버튼은 이 배열 순서대로 표시됩니다.
export const gameGenres = ['전략', '순발력', '시간감각', '기억력', '보드', '아케이드'] as const
export type GameGenre = (typeof gameGenres)[number]

// 한 게임이 여러 화면에 보여 주는 이름과 안내 문구입니다.
export interface GameInfo {
  // 화면에 보이는 이름입니다. URL에는 이름 대신 GameType ID를 씁니다.
  name: string
  // 홈 화면 게임 카드의 한 줄 소개와 인원·규칙 요약입니다.
  description: string
  detail: string
  // 홈 화면 필터에 쓰는 장르입니다. detail의 마지막 단어는 반드시 포함하고, 여러 개를 중복해서 넣을 수 있습니다.
  genres: readonly GameGenre[]
  // 흑돌·백돌로 겨루는 게임인지 나타냅니다. 대기실 참가자 옆에 돌 그림을 그릴지 정합니다.
  stones: boolean
  // 방 만들기 화면(게임 로비)의 규칙 요약입니다.
  lobbyHint: string
  // 초대 링크로 들어온 사람이 방 코드 옆에서 보는 안내입니다.
  inviteHint: string
  // 방장과 참가자가 함께 보는 대기실 안내입니다. "모두 준비하고 방장이 시작하면" 다음 줄에 이어집니다.
  waitingHint: string
  // 판이 끝난 뒤 재대결 버튼 위에 보이는 안내입니다.
  rematchHint: string
  // 내 연결이 끊겼을 때, 다시 연결되면 무엇을 이어 가는지 알려 줍니다.
  reconnectHint: string
  // 상대 연결을 기다리며 게임을 멈췄을 때의 안내입니다.
  pausedHint: string
}

// 차례대로 두는 게임(오델로·카드 짝 맞추기·오목·커넥트 4)은 시간이 흐르지 않으므로 복구 안내가 같습니다.
const turnBasedRecovery = {
  reconnectHint: '연결을 확인한 뒤 같은 참가자와 차례로 이어갑니다.',
  pausedHint: '게임을 잠시 멈췄어요. 돌아오면 같은 보드와 차례로 이어갑니다.',
}

// Record<GameType, GameInfo>는 모든 게임 ID에 값이 있어야 컴파일됩니다. 화면 순서는 gameTypes가 정합니다.
export const gameInfo: Record<GameType, GameInfo> = {
  othello: {
    name: '오델로',
    description: '돌을 뒤집으며 겨루어 봐요!',
    detail: '2명 · 8×8 보드 · 전략',
    genres: ['전략', '보드'],
    stones: true,
    lobbyHint: '방을 만든 사람은 흑돌 · 흑이 먼저 둡니다',
    inviteHint: '나는 백돌',
    waitingHint: '오델로가 시작돼요.',
    rematchHint: '재대결은 흑백을 바꿔 시작해요.',
    ...turnBasedRecovery,
  },
  'whack-a-mole': {
    name: '두더지 잡기',
    description: '쏙쏙 올라오는 두더지를 잡아요!',
    detail: '2명 · 4×4 구멍 · 30초 · 순발력',
    genres: ['순발력', '아케이드'],
    stones: false,
    lobbyHint: '4×4 구멍 · 30초 · 먼저 잡으면 내 점수!',
    inviteHint: '함께 두더지를 잡아요',
    waitingHint: '3초 카운트다운 뒤 두더지 잡기가 시작돼요.',
    rematchHint: '점수와 콤보를 초기화하고 30초 동안 다시 겨뤄요.',
    reconnectHint: '두 사람이 다시 연결되면 남은 시간과 점수를 이어갑니다.',
    pausedHint: '시간을 잠시 멈췄어요. 돌아오면 남은 시간과 점수를 이어갑니다.',
  },
  'timing-bell': {
    name: '타이밍 벨',
    description: '시간 맞춰 종을 쳐요!',
    detail: '2명 · 3~15초 · 시간 감각',
    genres: ['시간감각'],
    stones: false,
    lobbyHint: '3~15초 · 목표 시간에 가장 가깝게 종을 쳐요!',
    inviteHint: '함께 시간 감각을 겨뤄요',
    waitingHint: '목표 시간을 확인하고 카운트다운 뒤 종을 쳐요.',
    rematchHint: '새 목표 시간을 뽑고 카운트다운부터 다시 시작해요.',
    reconnectHint: '두 사람이 다시 연결되면 멈춘 시간과 종 기록을 이어갑니다.',
    pausedHint: '시간을 잠시 멈췄어요. 돌아오면 멈춘 시간과 종 기록을 이어갑니다.',
  },
  pong: {
    name: '퐁',
    description: '패들을 움직여 공을 주고받아요!',
    detail: '2명 · 7점 선취 · 순발력',
    genres: ['순발력', '아케이드'],
    stones: false,
    lobbyHint: '패들로 공을 받아쳐요 · 7점 선취 · 방장부터 서브!',
    inviteHint: '아래가 내 패들이에요',
    waitingHint: '방장 서브로 퐁이 시작돼요. 아래가 내 패들이에요.',
    rematchHint: '점수와 패들을 초기화하고 방장 서브로 다시 시작해요.',
    reconnectHint: '두 사람이 다시 연결되면 멈춘 공과 패들, 점수에서 이어갑니다.',
    pausedHint: '경기를 잠시 멈췄어요. 돌아오면 멈춘 공과 패들, 점수에서 이어갑니다.',
  },
  'card-match': {
    name: '카드 짝 맞추기',
    description: '같은 과일을 찾아 짝을 맞춰요!',
    detail: '2명 · 4×4 카드 · 기억력',
    genres: ['기억력'],
    stones: false,
    lobbyHint: '4×4 카드 · 과일 8쌍 · 맞히면 한 번 더!',
    inviteHint: '함께 과일 짝을 찾아요',
    waitingHint: '무작위 선공부터 과일 짝을 찾아요.',
    rematchHint: '카드를 새로 섞고, 직전 판의 후공부터 시작해요.',
    ...turnBasedRecovery,
  },
  omok: {
    name: '오목',
    description: '다섯 돌을 먼저 이어 봐요!',
    detail: '2명 · 15×15 판 · 전략',
    genres: ['전략', '보드'],
    stones: true,
    lobbyHint: '15×15 · 다섯 돌을 먼저 이어요 · 방장이 흑돌로 먼저!',
    inviteHint: '나는 백돌',
    waitingHint: '흑(방장)이 쌍삼 규칙을 정하고 첫 수를 둬요.',
    rematchHint: '흑백을 바꿔 시작하고, 새 흑이 첫 수 전에 쌍삼 규칙을 다시 정해요.',
    ...turnBasedRecovery,
  },
  snake: {
    name: '뱀 게임',
    description: '방향키나 스와이프로 뱀을 움직여 먹이를 먹고 끝까지 버텨요!',
    detail: '2명 · 20×20 판 · 순발력',
    genres: ['순발력', '아케이드'],
    stones: false,
    lobbyHint: '방향키·스와이프로 조작해요 · 먹이를 먹으면 길어져요 · 먼저 부딪히면 패배!',
    inviteHint: '초록색이 내 뱀이에요',
    waitingHint: '3초 카운트다운 뒤 두 뱀이 동시에 출발해요.',
    rematchHint: '출발 위치와 먹이를 초기화하고 카운트다운부터 다시 시작해요.',
    reconnectHint: '두 사람이 다시 연결되면 멈춘 뱀과 먹이, 점수에서 이어갑니다.',
    pausedHint: '경기를 잠시 멈췄어요. 돌아오면 멈춘 뱀과 먹이, 점수에서 이어갑니다.',
  },
  // 서버의 흑(선공)·백(후공)을 화면에서는 빨강·노랑 말로 보여 줍니다. 돌 그림이 아니므로 stones는 false입니다.
  'connect-four': {
    name: '커넥트 4',
    description: '말을 떨어뜨려 네 개를 먼저 이어요!',
    detail: '2명 · 7×6 판 · 전략',
    genres: ['전략', '보드'],
    stones: false,
    lobbyHint: '7×6 판 · 네 개를 먼저 이어요 · 방장이 빨간 말로 먼저!',
    inviteHint: '나는 노란 말',
    waitingHint: '빨강(방장)이 먼저 말을 떨어뜨려요.',
    rematchHint: '재대결은 빨강·노랑을 바꿔, 직전 판의 노랑이 먼저 둬요.',
    ...turnBasedRecovery,
  },
  // 캐릭터 하나를 번갈아 조종하는 턴제 게임입니다. 점프 재생이 끝난 뒤 멈추므로 복구 안내는 차례 게임과 같은 흐름입니다.
  'jump-tower': {
    name: '점프 타워',
    description: '꾹 눌러 힘을 모아 번갈아 높이 뛰어올라요!',
    detail: '2명 · 번갈아 점프 · 순발력',
    genres: ['순발력', '아케이드'],
    stones: false,
    lobbyHint: '누른 만큼 높이 뛰어요 · 떨어지거나 가시에 닿으면 패배 · 방장이 1P로 먼저!',
    inviteHint: '나는 2P · 오른쪽 존',
    waitingHint: '1P(방장)부터 번갈아 뛰어요. 1P 발판은 왼쪽, 2P 발판은 오른쪽 존에 생겨요.',
    rematchHint: '재대결은 1P·2P를 바꿔, 직전 판의 2P가 먼저 뛰어요.',
    reconnectHint: '연결을 확인한 뒤 같은 높이와 차례로 이어갑니다.',
    pausedHint: '게임을 잠시 멈췄어요. 돌아오면 같은 발판과 차례로 이어갑니다.',
  },
  // 두 사람이 층을 번갈아 떨어뜨려 케이크를 쌓는 턴제 게임입니다. 연결이 끊겨도 쌓인 층과 차례는 서버가 보관합니다.
  'cake-stack': {
    name: '케이크 쌓기',
    description: '움직이는 층을 번갈아 떨어뜨려 케이크를 높이 쌓아요!',
    detail: '2명 · 번갈아 쌓기 · 순발력',
    genres: ['순발력', '아케이드'],
    stones: false,
    lobbyHint:
      '타이밍에 맞춰 눌러요 · 삐져나온 부분은 잘려요 · 케이크를 놓치면 패배 · 방장이 1P로 먼저!',
    inviteHint: '나는 2P',
    waitingHint: '1P(방장)부터 번갈아 층을 떨어뜨려요. 층은 갈수록 좁고 빨라져요.',
    rematchHint: '재대결은 1P·2P를 바꿔, 직전 판의 2P가 먼저 쌓아요.',
    reconnectHint: '연결을 확인한 뒤 같은 케이크와 차례로 이어갑니다.',
    pausedHint: '게임을 잠시 멈췄어요. 돌아오면 같은 케이크와 차례로 이어갑니다.',
  },
}

// 외부 응답의 게임 종류를 검사합니다. 검사 후 TypeScript에서도 GameType으로 다룰 수 있습니다.
// includes는 unknown 값을 받지 못하므로, 비교용으로만 배열을 unknown[]으로 바꿔 씁니다.
export const isGameType = (value: unknown): value is GameType =>
  (gameTypes as readonly unknown[]).includes(value)
// 서버 식별자와 화면 표시 이름을 분리해 URL에는 일정한 식별자를 사용합니다.
export const gameName = (gameType: GameType) => gameInfo[gameType].name
// 방 만들기 화면의 주소입니다. 초대받은 방 주소도 이 주소 뒤에 방 코드를 붙여 만듭니다.
export const lobbyPath = (gameType: GameType) => `/games/${gameType}`
export const roomPath = (gameType: GameType, code: string) => `${lobbyPath(gameType)}/room/${code}`
// 방 전체 응답 중 이후 인증에 필요한 참가 정보만 꺼냅니다.
export const admissionSession = (admission: Admission): RoomSession => ({
  gameType: admission.room.gameType,
  playerId: admission.playerId,
  token: admission.token,
})
