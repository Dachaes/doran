// 게임 선택 화면의 목록입니다. 새 게임을 추가하면 카드와 전적의 표시 이름을 함께 확장할 수 있습니다.
export const games = [
  {
    id: 'othello',
    name: '오셀로',
    description: '돌을 뒤집으며 겨루어 봐요!',
    path: '/games/othello',
    detail: '2명 · 8×8 보드 · 전략',
  },
  {
    id: 'whack-a-mole',
    name: '두더지 잡기',
    description: '쏙쏙 올라오는 두더지를 잡아요!',
    path: '/games/whack-a-mole',
    detail: '2명 · 4×4 구멍 · 30초 · 순발력',
  },
  {
    id: 'timing-bell',
    name: '타이밍 벨',
    description: '시간 맞춰 종을 쳐요!',
    path: '/games/timing-bell',
    detail: '2명 · 3~15초 · 시간 감각',
  },
  {
    id: 'pong',
    name: '퐁',
    description: '패들을 움직여 공을 주고받아요!',
    path: '/games/pong',
    detail: '2명 · 7점 선취 · 순발력',
  },
  {
    id: 'card-match',
    name: '카드 짝 맞추기',
    description: '같은 과일을 찾아 짝을 맞춰요!',
    path: '/games/card-match',
    detail: '2명 · 4×4 카드 · 기억력',
  },
  // 개발 순서대로 표시하므로 새 게임은 목록 맨 뒤에 추가합니다.
  {
    id: 'omok',
    name: '오목',
    description: '다섯 돌을 먼저 이어 봐요!',
    path: '/games/omok',
    detail: '2명 · 15×15 판 · 쌍삼 선택',
  },
]
