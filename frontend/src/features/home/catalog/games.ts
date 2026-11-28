// 게임 선택 화면의 목록입니다. 새 게임을 추가하면 카드와 전적의 표시 이름을 함께 확장할 수 있습니다.
export const games = [
  {
    id: 'timing-bell',
    name: '타이밍 벨',
    description: '시간을 느끼고, 딱 맞춰 종을 쳐요!',
    path: '/games/timing-bell',
    detail: '2명 · 3~15초 · 시간 감각 대결',
  },
  {
    id: 'othello',
    name: '오셀로',
    description: '돌을 뒤집으며 겨루어 봐요!',
    path: '/games/othello',
    detail: '2명 · 초대 코드로 함께',
  },
  {
    id: 'whack-a-mole',
    name: '두더지잡기',
    description: '쏙쏙 올라오는 두더지를 잡아요!',
    path: '/games/whack-a-mole',
    detail: '2명 · 4×4 구멍 · 30초 대결',
  },
]
