# Doran(도란) 방 서버

Java 25 LTS, Spring Boot, Maven을 사용합니다. 데이터베이스 없이 방과 게임을 단일 서버 메모리에 저장합니다.

## 코드 정렬

Java는 공백 4칸으로 들여쓰며, UTF-8 인코딩을 사용합니다. 프런트엔드의 개발 의존성을 설치한 뒤 `frontend`에서 `npm run format`을 실행하면 백엔드 Java 소스와 테스트도 함께 정렬됩니다. 정렬 상태만 확인하려면 `npm run format:check`를 사용합니다.

## 실행

Git Bash에서 프로젝트 루트 기준:

```bash
cd backend
export JAVA_HOME="$(find ../.tools -maxdepth 1 -type d -name 'jdk-25*' | sort -V | tail -n 1)"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw spring-boot:run
```

위 명령은 프로젝트 로컬 Java 25 경로를 선택합니다. 해당 폴더는 Git에서 제외됩니다. 시스템에 Java 25가 설정되어 있다면 `cd backend` 후 `./mvnw spring-boot:run`만 실행하면 됩니다. 종료는 실행 중인 Git Bash에서 `Ctrl+C`입니다.

PowerShell에서는 다음 명령을 사용합니다.

```powershell
cd backend
$env:JAVA_HOME = (Get-ChildItem ..\.tools -Directory -Filter 'jdk-25*' | Sort-Object Name -Descending | Select-Object -First 1).FullName
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd spring-boot:run
```

기본 포트는 8080입니다. 프런트엔드 Vite 서버가 `/api` HTTP 요청과 `/ws` WebSocket 연결을 이 서버로 전달합니다. 연결 복구 상태 필드가 추가되었으므로 변경 후 백엔드와 프런트엔드를 함께 재시작해야 합니다.

## API

모든 방 API는 게임별 주소 `/api/games/{gameType}/rooms` 아래에 있습니다. `{gameType}`은 `othello`, `whack-a-mole`, `timing-bell`, `pong`, `card-match`, `omok`, `snake`, `connect-four`, `jump-up`, `stack-tower` 중 하나이며, 다른 게임의 방 코드로 요청하면 `404 GAME_TYPE_MISMATCH`로 거절합니다. 이 확인은 각 요청의 실제 처리와 같은 서비스 잠금 안에서 하므로, 게임 변경 직후 처리되는 지난 게임 주소의 요청(준비·시작·퇴장 등)이 새 게임에 적용되지 않습니다. 아래 표의 `…`는 `/api/games/{gameType}/rooms`입니다.

| 메서드 | 경로 | 내용 |
| --- | --- | --- |
| POST | `…` | `{ nickname }`으로 방 생성, 흑 참가자와 토큰 발급. 본문에 `gameType`을 보내면 주소와 같아야 함 |
| GET | `…/{code}` | 공개 초대 정보, 입장 가능 여부 |
| POST | `…/{code}/players` | `{ nickname }`으로 백 참가자와 토큰 발급, 방은 대기실(`waiting`) 유지 |
| PUT | `…/{code}/ready` | `{ ready }` 대기실에서 방장이 아닌 참가자의 준비 설정/취소 |
| POST | `…/{code}/start` | 방장이 게임 시작, 다른 참가자가 모두 준비해야 함. 모든 게임의 판은 이때 만들어짐 |
| GET | `…/{code}/state` | 인증한 참가자의 최신 방·보드 조회 |
| POST | `…/{code}/moves` | `{ row, col, revision }` 턴제 판 게임(오델로·오목·커넥트 4) 착수, 좌표는 0부터 |
| POST | `…/{code}/jumps` | `{ direction, chargeMillis, gameNumber, revision }` 점프 업 점프. 방향(`LEFT`/`RIGHT`)과 누른 시간만 보냄 |
| PUT | `…/{code}/rematch` | `{ gameNumber, ready }` 본인의 재대결 동의 설정/취소 |
| DELETE | `…/{code}/players/me` | 참가자가 방 나가기, 방 종료 |
| GET | `/api/rooms/{code}` | 게임 종류 없이 초대번호만으로 공개 초대 정보 조회. 홈의 "초대번호로 방 입장"이 응답의 `gameType`으로 게임별 주소를 찾음 |

참가 후 요청에는 `Authorization: Bearer <token>`이 필요합니다. 토큰은 입장 응답에만 포함되며 초대 URL, 공개 방 정보, 일반 상태 응답에 포함하지 않습니다.

`playerId`는 참가자를 식별하고 `nickname`은 표시용입니다. 계정은 사용하지 않습니다. 방 정원은 2명이며 같은 방 안에서 닉네임 중복을 검사합니다.

## 타이밍 벨 API와 규칙

`POST /api/games/timing-bell/rooms`에 `{ "nickname": "민서" }`를 보내 방을 만듭니다.
입장·조회·재대결·퇴장도 `/api/games/timing-bell/rooms/{code}` 아래의 공통 경로를 사용하고,
소켓은 `/ws/games/timing-bell/rooms/{code}`에서 인증합니다.

- 서버가 매 판 3~15초 중 정수 목표를 추첨합니다. 두 기기가 모두 연결되면 목표 안내 2초와 카운트다운 3초 뒤 시작합니다.
- `POST /api/games/timing-bell/rooms/{code}/rings`에 `{ "gameNumber": 1 }`을 전송합니다. 참가 토큰이 필요하며 클라이언트의 시간·점수는 받지 않습니다.
- 첫 요청을 서버가 처리한 시각과 `startsAt`의 차이를 밀리초 단위로 기록합니다. 네트워크 지연도 기록에 포함됩니다. 카운트다운 중 입력은 `BELL_NOT_STARTED`, 지난 판 요청은 `STALE_GAME`, 대기실이나 이미 끝난 판의 입력은 `NOT_PLAYING`으로 거절하며 중복 입력은 첫 기록을 유지합니다. 처리 중에 마감 시각이 지나 끝나면 오류 없이 종료된 상태를 응답합니다.
- `RoomView.bell`에는 `targetSeconds`, `startsAt`, `endsAt`, `pausedAt`, `finished`, `winnerPlayerId`, `results`가 있습니다. 다른 게임에는 `bell=null`입니다.
- `results`는 참가자별 `playerId`, `rang`, `elapsedMillis`, `errorMillis`입니다. 시간과 오차는 종료 전까지 `null`이고, 종료 후 미입력자의 기록도 `null`입니다.
- 두 사람이 누르거나 목표 시간 5초 뒤 마감하면 서버가 최소 절대 오차의 참가자를 승자로 정합니다. 동점 또는 모두 미입력이면 `winnerPlayerId=null`, 한 사람만 입력했다면 그 사람이 승리합니다.
- 단절 중 시간은 정지하고 복귀하면 시작·마감 시각을 이동합니다. 기존 기록은 보존하며 복귀 기한 초과나 명시적 퇴장은 기존 방 종료 정책을 따릅니다.
- 두 사람이 재대결에 동의하면 목표를 다시 추첨하고 기록과 카운트다운을 초기화합니다.

## 퐁 API와 규칙

- 방 생성은 `POST /api/games/pong/rooms`, 입장·조회·재대결·퇴장은 같은 게임별 공통 경로를 사용합니다. 소켓 주소는 `/ws/games/pong/rooms/{code}`입니다.
- 브라우저는 인증된 방 소켓으로 `{ "type": "paddle", "gameNumber": 1, "targetX": 400 }`을 보냅니다. 서버는 목표만 저장하고 응답·방송하지 않으며 다음 tick에서 이동합니다. 지난 판·경기 외·연결 대기 중 입력과 잘못된 형식·다른 게임 방으로 보낸 입력은 모두 오류 없이 버립니다. 입력 하나 때문에 연결을 닫으면 화면 전체가 종료되기 때문입니다. 방이 닫혔거나 토큰이 틀린 경우만 오류 후 연결을 닫습니다.
- 같은 입력을 `PUT /api/games/pong/rooms/{code}/paddle`에 `{ "gameNumber": 1, "targetX": 400 }`으로 보낼 수도 있습니다. 브라우저는 쓰지 않고 응답과 오류 이유가 필요한 테스트·디버깅에 씁니다. 이 경로는 현재 시각까지 진행한 최신 상태를 응답합니다. 목표 x는 유한한 0~800이며 패들 중심은 가장자리에서 반폭만큼 제한합니다. 참가 ID, 실제 위치, 속도, 충돌, 점수, 클라이언트 시간은 입력으로 받지 않습니다. 지난 판 입력은 `STALE_GAME`, 잘못된 위치는 `INVALID_PADDLE`, 연결 단절 중 입력은 `PLAYER_DISCONNECTED`입니다.
- 서버 경기장은 800×1000, 패들은 160×16, 공 반지름은 12입니다. 패들은 속도 제한 없이 다음 tick에 목표 x로 이동하며, 공 초기 속도는 초당 420, 최고 속도는 초당 1000입니다. 패들 충돌마다 1.02배로 가속하고 벽에서는 속도를 유지합니다. 중앙 타격은 수직, 가장자리 타격은 최대 60도로 반사합니다.
- 방장은 서버 좌표 아래쪽, 상대는 위쪽입니다. 화면에서는 각자 아래에 보이도록 세로축만 뒤집습니다. 양쪽 연결 후 방장이 먼저, 이후 득점자가 1.2초 준비 뒤 서브하며 속도는 420으로 초기화합니다. 먼저 7점을 얻으면 종료합니다.
- `RoomView.pong`에는 경기장 크기, 패들 크기, 공 반지름, `winningScore`, `paddles: [{ playerId, x, y, score }]`, `ball: { x, y }`, `speed`, `servingPlayerId`, `serveRemainingMillis`, `paused`, `finished`, `winnerPlayerId`가 있습니다. 참가 대기 중과 다른 게임에는 `pong=null`입니다.
- 20ms 간격의 서버 타이머가 패들을 최신 목표로 옮긴 뒤 경과 시간을 최대 1/240초 단위로 나누어 충돌 지점까지 공을 이동시킵니다. 한 번의 긴 서버 지연은 최대 100ms만 진행합니다. 입력을 여러 번 보내도 마지막 목표만 반영합니다. 프레임을 `revision`과 함께 기존 방 소켓으로 전송합니다. 프런트엔드는 `serverTime` 기준으로 받은 두 상태 사이만 이어 그리며 마지막 상태 이후를 예측하지 않습니다.
- 마지막 연결이 끊기면 공·패들·서브 대기를 멈추고 목표 입력도 취소합니다. 복귀하면 남은 상태에서 이어가며 단절 중 경과 시간을 따라잡지 않습니다. 복구 기한 초과와 퇴장은 승패 없이 방을 닫습니다. 두 사람이 재대결에 동의하면 점수·속도·패들을 초기화하고 방장이 다시 먼저 서브합니다.

## 카드 짝 맞추기 API와 규칙

- 방 생성은 `POST /api/games/card-match/rooms`, 입장·조회·재대결·퇴장은 같은 게임별 공통 경로를 사용합니다. 소켓은 `/ws/games/card-match/rooms/{code}`입니다.
- 인증한 참가자는 `POST /api/games/card-match/rooms/{code}/cards`에 `{ "index": 0, "gameNumber": 1, "revision": 3 }`을 보냅니다. 카드 위치는 행 우선 0~15이며 과일·점수·참가자 ID·시간은 입력으로 받지 않습니다.
- `memory/MemoryMatch`가 `apple`, `lemon`, `grape`, `strawberry`, `watermelon`, `cherry`, `peach`, `pineapple`을 두 장씩 섞습니다. 첫 선공은 무작위이고, 재대결마다 직전 판의 후공이 먼저 시작하며 덱을 새로 섞습니다.
- 같은 과일이면 공개를 유지하고 1점을 얻으며 차례를 유지합니다. 다르면 1초 동안 공개한 뒤 서버 타이머가 두 장을 덮고 차례를 넘깁니다. 80ms 주기로 마감 시각을 확인하므로 실제 알림에는 스케줄러 지연이 더해질 수 있습니다. 모든 8쌍을 찾으면 높은 점수가 승리하고 동점은 `winnerPlayerId=null`입니다.
- `RoomView.memory`는 `cards: [{ index, fruitId, matched, revealedByPlayerId }]`, `scores: [{ playerId, score }]`, `startingPlayerId`, `currentPlayerId`(끝난 판은 `null`), `remainingPairs`, `resolving`, `finished`, `winnerPlayerId`입니다. 대기 중과 다른 게임에서는 `memory=null`입니다. 내부 덱은 직렬화하지 않으며 뒷면의 `fruitId`와 `revealedByPlayerId`는 HTTP와 WebSocket 모두 `null`입니다. 불일치 카드를 다시 덮으면 두 값도 다시 숨깁니다. 맞춘 카드의 `revealedByPlayerId`는 유지합니다.
- 상대 차례는 `NOT_YOUR_TURN`, 이미 맞힌 카드·같은 카드 중복·잘못된 위치는 `INVALID_CARD`, 불일치 공개 대기는 `CARDS_REVEALED`, 지난 판은 `STALE_GAME`, 오래된 버전·중복 요청은 `STALE_ROOM`으로 거절합니다. 한 서비스 잠금 안에서 검사와 선택을 처리합니다.
- 단절 중에는 입력을 거절하고 공개 대기의 남은 시간을 보존합니다. 재접속하면 같은 공개 상태·점수·차례에서 이어가며 기존 방 종료·복구 기한 정책을 따릅니다. 미완료 게임을 나가거나 복구 기한이 지나도 숨겨진 덱을 공개하지 않습니다.
- `MemoryMatchTests`, `MemoryRoomTests`에서 배치·규칙·1초 경계·재접속·동시 입력·종료·재대결을 검사하고, `RoomHttpTests`, `RoomSocketTests`에서 실제 응답의 과일 ID 비노출을 검사합니다.

## 오목 API와 규칙

- 방 생성은 `POST /api/games/omok/rooms`, 입장·조회·재대결·퇴장은 같은 게임별 공통 경로를 사용합니다. 소켓은 `/ws/games/omok/rooms/{code}`입니다. 방장이 흑, 손님이 백이며 재대결마다 흑백을 바꿉니다.
- 착수는 오델로와 같은 `POST /api/games/omok/rooms/{code}/moves`에 `{ "row": 7, "col": 7, "revision": 3 }`을 보냅니다. 좌표는 0~14입니다. 상대 차례는 `NOT_YOUR_TURN`, 오래된 버전은 `STALE_ROOM`, 이미 돌이 있는 자리·판 밖·쌍삼 금수는 `INVALID_MOVE`(쌍삼은 메시지 `쌍삼 자리에는 둘 수 없어요.`)로 거절합니다.
- 쌍삼 옵션은 `PUT /api/games/omok/rooms/{code}/omok-options`에 `{ "allowDoubleThree": true, "gameNumber": 1 }`을 보냅니다. 토글이 아닌 원하는 값이며 같은 값을 다시 보내면 `revision`을 올리지 않습니다. 형식 오류 `INVALID_OPTION`, 지난 판 `STALE_GAME`, 진행 중이 아님 `NOT_PLAYING`, 연결 끊김 `PLAYER_DISCONNECTED`, 백의 요청 `NOT_FIRST_PLAYER`, 첫 수 이후 `GAME_STARTED`로 거절합니다. 새 판은 항상 `allowDoubleThree=false`입니다.
- `omok/OmokRules`가 순수 규칙을 계산합니다. 정확히 다섯 개면 승리, 여섯 개 이상(장목)은 착수만 허용합니다. 4-4·4-3은 흑백 모두 허용합니다. 쌍삼 금지 판에서는 한 수로 서로 다른 두 방향 이상에 열린 3이 생기면 흑백 모두 거절하되, 그 수로 정확히 다섯 개가 되면 승리가 우선합니다.
- 열린 3은 같은 줄의 빈칸 하나에 돌을 더 두면 방금 둔 돌을 포함한 열린 4(양 끝 어느 쪽에 두어도 정확히 다섯 개가 되는 연속 4개)가 되는 형태이며 띄어진 3(●●_●)을 포함합니다. 상대 돌·판 끝·장목 때문에 열린 4가 될 수 없는 3은 세지 않고, 후속 빈칸의 금수 여부는 재귀적으로 검사하지 않습니다.
- 판이 가득 차거나 다음 차례에 둘 수 있는 자리가 없으면 무승부(`winner=null`)로 끝냅니다.
- `RoomView.omok`은 `board`(15×15, `black`/`white`/`null`), `currentTurn`, `status`, `lastMove`, `winner`, `winningLine`, `allowDoubleThree`, `moveCount`입니다. 대기 중과 다른 게임에서는 `omok=null`입니다.
- `OmokRulesTests`는 네 방향 승리·장목·가장자리·무승부·쌍삼(이어진/띄어진/막힌 3, 4-3·4-4, 오목 우선, 흑백, 옵션)을, `OmokRoomTests`·`RoomHttpTests`는 옵션 권한·첫 수 이후 거절·지난 판·연결 끊김·재대결 시 흑백 교대와 옵션 초기화를 검사합니다.

## 뱀 게임 API와 규칙

- 방 생성은 `POST /api/games/snake/rooms`, 입장·조회·재대결·퇴장은 같은 게임별 공통 경로를 사용합니다. 소켓은 `/ws/games/snake/rooms/{code}`입니다.
- 브라우저는 인증된 방 소켓으로 `{ "type": "direction", "gameNumber": 1, "direction": "UP" }`을 보냅니다. 방향은 `UP`·`DOWN`·`LEFT`·`RIGHT`(대문자)입니다. 서버는 방향만 예약하고 응답·방송하지 않으며 다음 전진에서 적용합니다. 지난 판·경기 외·연결 대기 중 입력과 잘못된 형식·다른 게임 방으로 보낸 입력은 퐁과 같이 오류 없이 버립니다. 퐁 패들과 같은 연결당 초당 120개 제한을 공유합니다.
- 같은 입력을 `PUT /api/games/snake/rooms/{code}/direction`에 `{ "direction": "UP", "gameNumber": 1 }`으로 보낼 수도 있습니다. 현재 시각까지 진행한 최신 상태를 응답합니다. 잘못된 방향·게임 번호 `INVALID_DIRECTION`, 지난 판 `STALE_GAME`, 진행 중이 아님 `NOT_PLAYING`, 연결 끊김 `PLAYER_DISCONNECTED`, 다른 게임 방 `WRONG_GAME`입니다. 위치·길이·점수·시간은 입력으로 받지 않습니다.
- 판은 20×20 격자이며 (0,0)이 왼쪽 위입니다. 방장은 (4,5)에서 오른쪽으로, 손님은 점대칭 위치 (15,14)에서 왼쪽으로 길이 3으로 출발합니다. 첫 먹이 두 개도 판 중심 기준 점대칭 빈 칸에 무작위로 놓습니다.
- 두 사람이 연결되면 3초 카운트다운 뒤 150ms마다 두 뱀이 동시에 한 칸 전진합니다. 카운트다운 중에도 방향을 예약할 수 있습니다.
- **입력 큐 정책**: 참가자마다 방향을 최대 2개까지 예약하고 전진마다 하나씩 적용합니다. 예약된 마지막 방향(없으면 현재 방향)과 같거나 정반대인 입력, 예약이 가득 찬 뒤의 입력은 무시합니다. 그래서 한 칸 사이에 "위 → 왼쪽"처럼 빠르게 두 번 꺾을 수 있고 바로 뒤로는 돌 수 없습니다.
- 먹이를 먹으면 한 칸 길어지고 `score`가 1 오릅니다. 먹은 만큼 뱀 몸통·다른 먹이와 겹치지 않는 빈 칸에 새 먹이를 놓아 항상 2개를 유지합니다(빈 칸이 없으면 생략).
- **충돌 판정**: 한 틱 안에서 두 뱀의 다음 머리를 먼저 모두 계산한 뒤, 이동 후 몸통을 기준으로 벽·자기 몸·상대 몸 충돌을 판정합니다. 이번 틱에 먹이를 먹지 않는 뱀은 꼬리가 비켜 나므로 그 꼬리 칸으로는 들어갈 수 있고, 먹이를 먹는 뱀의 꼬리 칸은 충돌입니다. 두 머리가 같은 칸으로 들어가거나 서로 자리를 맞바꾸면 둘 다 쓰러집니다.
- 한 명만 쓰러지면 남은 사람이 승리합니다. 같은 틱에 둘 다 쓰러지면 먹은 먹이 수와 상관없이 무승부(`winnerPlayerId=null`, `draw=true`)입니다. 쓰러진 틱에는 아무도 이동하지 않아 충돌 직전 모습을 보존합니다. 단판으로 끝나며 이후는 공통 재대결 흐름을 따릅니다.
- `RoomView.snake`는 `width`, `height`, `tickMillis`, `snakes: [{ playerId, body: [{ x, y }], direction, alive, score }]`(body 첫 칸이 머리), `foods: [{ x, y }]`, `countdownRemainingMillis`, `paused`, `finished`, `winnerPlayerId`, `draw`입니다. 대기 중과 다른 게임에서는 `snake=null`입니다.
- 서버 타이머는 25ms마다 진행을 확인하며, 카운트다운 초 변경·한 칸 전진·일시정지 전환 때만 `revision`을 올려 방송합니다. 서버가 오래 멈췄다 돌아와도 한 번의 확인에서 최대 한 칸만 전진합니다.
- 마지막 연결이 끊기면 카운트다운·뱀·먹이를 멈추고 예약된 방향도 취소합니다. 복귀하면 멈춘 상태에서 이어가며 단절 중 경과 시간을 따라잡지 않습니다. 복구 기한 초과와 퇴장은 승패 없이 방을 닫습니다. 재대결은 출발 위치·점수·먹이를 초기화하고 카운트다운부터 다시 시작합니다.
- `SnakeMatchTests`는 카운트다운·한 칸 전진·긴 지연·역방향/중복/예약 초과·먹이와 성장·벽/자기 몸/상대 몸 충돌·정면 충돌과 자리 바꿈 무승부·꼬리 칸 진입·단절 일시정지·스냅샷 불변성을, `SnakeRoomTests`·`RoomHttpTests`·`RoomSocketTests`는 입력 검증·소켓 입력 무시 규칙·양쪽 동일 상태·재대결·복구 기한 종료를 검사합니다.

## 커넥트 4 API와 규칙

- 방 생성은 `POST /api/games/connect-four/rooms`, 입장·조회·재대결·퇴장은 같은 게임별 공통 경로를 사용합니다. 소켓은 `/ws/games/connect-four/rooms/{code}`입니다. 방장이 흑(선공), 손님이 백(후공)이며 재대결마다 흑백을 바꿉니다. 화면에서는 흑을 빨간 말, 백을 노란 말로 표시합니다.
- 착수는 오델로·오목과 같은 `POST /api/games/connect-four/rooms/{code}/moves`에 `{ "col": 3, "revision": 3 }`을 보냅니다. 열은 0~6이며 `row`는 보내지 않아도 되고 보내도 무시합니다. 말이 놓일 행은 서버가 그 열의 가장 아래 빈 칸으로 정합니다. 상대 차례는 `NOT_YOUR_TURN`, 오래된 버전은 `STALE_ROOM`, 열·버전 누락과 판 밖의 열·가득 찬 열(메시지 `가득 찬 열에는 둘 수 없어요.`)은 `INVALID_MOVE`로 거절합니다.
- `connectfour/ConnectFourRules`가 순수 규칙을 계산합니다. 판은 6행 × 7열이며 0행이 맨 위입니다. 방금 놓은 말을 지나는 가로·세로·두 대각선 중 같은 색이 4개 이상 이어지면 승리합니다. 한 수로 여러 줄을 완성하면 `winningLine`에 그 줄들의 칸을 겹침 없이 모두 담습니다. 승자 없이 42칸이 모두 차면 무승부(`winner=null`)입니다.
- `RoomView.connectFour`는 `board`(6×7, `black`/`white`/`null`), `currentTurn`, `status`, `lastMove`(실제 착지 칸), `winner`, `winningLine`, `moveCount`입니다. 대기 중과 다른 게임에서는 `connectFour=null`입니다.
- `ConnectFourRulesTests`는 낙하·쌓기, 네 방향 승리, 다섯 개 이상 연결, 두 줄 동시 완성, 판 밖·가득 찬 열 거절, 종료 후 거절, 무승부, 스냅샷 독립성을, `ConnectFourRoomTests`·`RoomHttpTests`는 열만 보내는 착수·차례·버전·입력 형식·연결 끊김·다른 게임 입력 거절·재대결 시 흑백 교대를 검사합니다.

## 점프 업 API와 규칙

- 방 생성은 `POST /api/games/jump-up/rooms`, 입장·조회·재대결·퇴장·기권은 같은 게임별 공통 경로를 사용합니다. 소켓은 `/ws/games/jump-up/rooms/{code}`입니다. 캐릭터는 하나이며 첫 판은 방장이 1P로 먼저 뛰고, 재대결마다 1P·2P를 바꿉니다.
- 점프는 `POST /api/games/jump-up/rooms/{code}/jumps`에 `{ "direction": "LEFT", "chargeMillis": 320, "gameNumber": 1, "revision": 5 }`를 보냅니다. 누른 시간은 서버가 0~600ms로 보정합니다(음수는 최소 점프, 너무 큰 값은 최대 점프). 형식이 틀리거나(방향은 정확히 `LEFT`/`RIGHT`, 누른 시간은 숫자) 값이 없으면 `INVALID_JUMP`, 지난 판은 `STALE_GAME`, 오래된 버전은 `STALE_ROOM`, 상대 차례는 `NOT_YOUR_TURN`, 직전 점프 재생(비행 + 안착 뒤 0.5초)이 끝나기 전은 `JUMP_IN_PROGRESS`, 다른 게임 방은 `WRONG_GAME`으로 거절하며 상태를 바꾸지 않습니다.
- `jumpup/JumpUpPhysics`에 모든 물리·발판 상수를 모았습니다. 길이는 플레이어 너비(1)·키(1.2) 기준입니다. 최소 점프(높이 0.5×키, 거리 1×너비)와 최대 점프(높이 6×키, 거리 8×너비, 꼭대기까지 0.55초)에서 중력과 가로·세로 초속을 역산하고, 누른 시간 → 힘(0~1) → 초속은 선형입니다. 벽과 발판 옆면은 가로 속도를 0.6배로 반사하고 세로 움직임은 유지합니다. 발판은 윗면에 위에서 내려앉을 때만 서며 아래에서는 머리가 막힙니다. 조정 방법은 파일 상단 주석에 있습니다.
- `JumpUpSimulator`가 1/240초 고정 간격으로 궤적을 계산하고 4간격(약 16.7ms)마다 점을 남깁니다. 가시 상자에 닿으면 `spike`, 화면 아래 경계(지금 발판 윗면 − 3.0)보다 몸 전체가 내려가면 `fall`로 뛴 사람이 집니다. 다음 발판에 안착하면 높이 +1, 차례 교대, 지나온 발판 제거, 새 다음 발판 생성이며, 같은 발판에 다시 서면 차례가 유지됩니다. 목표 높이는 없습니다.
- **1P·2P 존**: 월드 너비는 18(플레이어 너비 기준)이며 반으로 나눠 왼쪽 절반(0~9)이 1P 존, 오른쪽 절반(9~18)이 2P 존입니다. 1P가 올라갈 발판(홀수 번째)은 1P 존, 2P가 올라갈 발판(짝수 번째)은 2P 존을 벗어나지 않게 만듭니다. 그래서 매 점프가 가운데 선을 넘는 지그재그가 되고, 두 사람은 서로 좌우를 뒤집은 것과 같은 조건에서 뜁니다. 시작 발판만 가운데에 걸칩니다.
- `JumpUpCourse`가 다음 발판을 만듭니다. 너비는 5×너비로 시작해 높이 단계 2 이후 6단계마다 0.5씩 줄어(8단계 4.5, 14단계 4, …) 2.5에서 멈춥니다. 높이 단계 2부터 새 발판의 50%에 왼쪽 또는 오른쪽 끝 가시(1~2칸)가 생기며 1.5칸 이상의 안전 구역을 남깁니다. 높이 차(1.5~4.0×키)와 가로 위치를 무작위로 고른 뒤, 같은 시뮬레이터로 최대 힘의 85% 안에서 ±0.04 힘(약 ±24ms) 폭으로 안전 구역에 내려앉는지 확인한 배치만 씁니다. 가시 옆처럼 바로 닿을 수 없는 자리면 짧은 위치 조정 점프 한 번 뒤 닿는 배치를 고릅니다. 존 바깥쪽 벽 근처에서는 반대 존까지 바로 건너기 어려우므로, 새 발판은 그 위 어딘가에서 반대 존으로 건너갈 수 있는지(`crossable`, 한 단계 앞 확인)도 통과해야 합니다. 바깥쪽 끝에 내려앉아 바로 닿는 배치가 없으면, 같은 발판의 가운데 쪽 자리에서 건너는 가장 쉬운 배치(`crossing`: 가운데 선 근처, 가장 낮은 높이 차)를 씁니다. 플레이어는 같은 발판 위 짧은 점프(차례 유지)로 그 자리까지 옮깁니다. 난수 시드는 경기 객체에만 두고 응답에는 넣지 않습니다.
- `RoomView.jumpUp`는 `world`(화면 고정 크기), `player`, `platforms`(지금·다음 두 개), `height`, `climbers`(1P·2P 안착 횟수), `currentPlayerId`, `jumpCount`, `lastJump`(방향·보정된 누른 시간·힘·결과·`frames`·`frameMillis`·`durationMillis`·`settleMillis`·시작 때 발판·`spikesBegan`·`narrowed`), `spikesActive`, `finished`, `winnerPlayerId`, `endReason`(`spike`/`fall`/`forfeit`)입니다. 대기 중과 다른 게임에서는 `jumpUp=null`입니다.
- `JumpUpPhysicsTests`는 역산한 최소·최대 점프, 누른 시간 보정·선형성, 벽 반사, 옆면·아랫면, 안착, 가시, 추락을, `JumpUpCourseTests`는 너비 감소 단계·최소 너비, 높이 2 전 가시 없음과 가시 비율, 존 구분, 여러 시드로 탑을 쌓으며 존 안 배치·도달 가능성·안전 구역, 건널 수 없는 발판 거절과 건너기 배치의 연속성, 같은 시드 재현을, `JumpUpMatchTests`는 차례·안착·같은 발판·추락/가시/기권 패배·재생 중 입력·재대결을, `JumpUpRoomTests`·`RoomHttpTests`는 요청 검증·보정·차례 밖 입력 무시·방송·재대결을 검사합니다.

### 스택 타워

- 방 생성은 `POST /api/games/stack-tower/rooms`, 입장·조회·재대결·퇴장·기권은 공통 경로를 사용합니다. 소켓은 `/ws/games/stack-tower/rooms/{code}`입니다. 첫 판은 방장이 1P로 먼저 쌓고, 재대결마다 1P·2P를 바꿉니다.
- 떨어뜨리기는 `POST /api/games/stack-tower/rooms/{code}/drops`에 `{ "gameNumber": 1, "dropCount": 0, "pressedAt": 1780000000000 }`을 보냅니다. 위치는 받지 않고 `pressedAt`(화면에서 누른 순간의 서버 기준 epoch 밀리초)의 위치로 계산합니다. 네트워크 지연을 보정하기 위해서이며, 서버는 이 시각을 `[도착 시각 − 250ms, 도착 시각]` 안으로 맞추고 층이 움직이기 시작한 시각보다 앞으로는 당기지 않습니다(`StackTowerMatch.MAX_LATENCY_MILLIS`). `pressedAt`이 없으면 요청이 도착한 시각으로 판정합니다. 형식이 틀리면(`pressedAt` 음수 포함) `INVALID_DROP`, 지난 판은 `STALE_GAME`, 화면이 본 떨어뜨린 횟수가 다르면 `STALE_ROOM`, 상대 차례는 `NOT_YOUR_TURN`, 층이 움직이기 전(시작 대기·직전 장면 재생 중)은 `BLOCK_NOT_MOVING`, 다른 게임 방은 `WRONG_GAME`으로 거절하며 상태를 바꾸지 않습니다.
- `stacktower/StackTowerMatch`가 규칙과 상수를 가집니다. 무대 너비 100, 받침·첫 층 너비 50(가운데). 움직이는 층은 왼쪽 끝이 `0 ~ 100−너비` 사이를 삼각파로 오가며(`leftAt`), 한쪽 끝에서 반대쪽 끝까지 1600ms로 시작해 층마다 40ms씩 빨라져 600ms에서 멈춥니다. 홀수 층은 오른쪽, 짝수 층은 왼쪽에서 출발합니다.
- 아래 층과의 왼쪽 끝 차이가 1.2 이내면 `perfect`(위치를 맞추고 너비 유지, 완벽 연속 +1), 겹침이 0.5 이상이면 `cut`(겹친 부분만 남고 삐져나온 조각이 떨어짐), 그보다 못 걸치면 `miss`로 떨어뜨린 사람이 집니다. 쌓은 뒤에는 차례가 넘어가고 다음 층은 900ms 뒤부터 움직입니다.
- 판이 시작되면 첫 층의 `startsAt`은 `null`이고, `RoomGameTicker`가 두 사람이 연결된 첫 tick에서 1.5초 뒤로 정합니다. 연결이 끊긴 동안은 정하지 않습니다.
- `RoomView.stackTower`은 `world`, `tower`(위쪽 12개 층, 아래→위), `height`, `builders`(1P·2P 쌓은 층·완벽 횟수), `currentPlayerId`, `moving`, `combo`, `dropCount`, `lastDrop`(결과·떨어뜨린 위치·쌓인 층·잘린 조각), `finished`, `winnerPlayerId`, `endReason`(`miss`/`forfeit`)입니다. 대기 중과 다른 게임에서는 `stackTower=null`입니다.
- `StackTowerMatchTests`는 위치 삼각파, 시작 시각, 잘림·완벽·실패, 가속, 응답 층 수 제한, 기권, 재대결을, `StackTowerRoomTests`는 요청 검증·차례·시작 대기·중복 입력 거절을 검사합니다.

## 실시간 통신

`/ws/games/{gameType}/rooms/{code}`는 같은 출처에서 연결하는 WebSocket 주소입니다. 인증·ping·입력 메시지마다 주소의 게임 종류를 처리와 같은 잠금 안에서 확인합니다. 게임이 바뀌면 이 연결에도 바뀐 상태가 먼저 전송되고, 그 뒤 이 연결로 온 메시지는 `GAME_TYPE_MISMATCH` 오류를 받습니다. 브라우저는 둘 다 게임 변경으로 보고 새 게임 주소로 다시 연결합니다. 토큰을 URL에 넣지 않고 연결 후 첫 JSON 메시지로 전달합니다.

```json
{ "type": "authenticate", "token": "입장 시 발급받은 참가 토큰" }
```

5초 안에 인증하지 않거나 다른 방의 토큰을 보내면 오류 메시지 후 연결을 닫습니다. 인증 전에는 방 정보를 전송하지 않습니다. 토큰이 유효하면 현재 상태를 보내고 이후 같은 방의 입장·착수·재대결 동의·취소·시작·퇴장을 전송합니다.

| 방향 | 메시지 | 용도 |
| --- | --- | --- |
| 서버 → 브라우저 | `{ "type": "room", "room": RoomView }` | 최초 상태 및 변경된 전체 상태. `revision` 포함 |
| 브라우저 → 서버 | `{ "type": "ping" }` | 연결 및 방·참가 토큰의 유효성 확인 |
| 서버 → 브라우저 | `{ "type": "pong" }` | 연결 확인 응답 |
| 브라우저 → 서버 | `{ "type": "paddle", "gameNumber": 1, "targetX": 400 }` | 퐁 패들 목표. 응답 없음, 연결마다 초당 최대 120개 처리 |
| 브라우저 → 서버 | `{ "type": "direction", "gameNumber": 1, "direction": "UP" }` | 뱀 방향 예약. 응답 없음, 패들과 같은 처리량 제한 |
| 서버 → 브라우저 | `{ "type": "error", "error": { "code": "…", "message": "…" }, "status": 401 }` | 인증 실패·만료 등의 안내 후 종료 |

위 표는 메시지별 주요 필드이며 사용하지 않는 필드는 `null`입니다. `room`에는 참가 토큰을 포함하지 않습니다. 착수 명령은 기존 `POST /moves`로 받고, 서버가 검증을 마친 상태만 소켓으로 보냅니다. `/state`는 필요할 때 한 번 확인하는 용도로 남겨 두며 정상 게임 중에는 주기적으로 조회하지 않습니다.

구독 등록과 최초 상태 전달을 방 서비스의 같은 잠금 안에서 처리해 연결 순간의 변경을 놓치지 않습니다. 네트워크 전송은 기기별 큐와 가상 스레드로 분리하므로 느린 기기가 방 서비스를 붙잡지 않습니다. 큐가 가득 차면 중간 상태를 생략하고 최신 전체 상태를 보냅니다. 프런트엔드도 `revision`을 비교해 늦은 HTTP 응답이 최신 보드를 덮어쓰지 않도록 합니다.

연결이 끊기면 클라이언트가 다시 인증하고 현재 전체 상태를 받습니다. 소켓 종료 즉시 퇴장시키지 않고 아래의 복귀 유예를 적용합니다.

## 연결 상태와 복구 기한

`RoomView`에는 참가자별 `presence: [{ playerId, connected, reconnectDeadline }]`, 종료 사유 `closeReason`, 시계 보정용 `serverTime`이 포함됩니다.

- 입장 HTTP 응답 후 첫 소켓 인증까지 자리를 예약합니다. 두 사람이 모두 연결되어야 착수할 수 있습니다.
- 한 참가자에게 소켓 ID 여러 개를 기록합니다. 새로고침으로 새 연결이 먼저 열려도 이전 연결 종료가 새 연결을 지우지 않습니다.
- 마지막 소켓 종료 시 복귀 기한을 설정합니다. close 이벤트 없는 단절은 클라이언트 heartbeat의 무수신 시간으로 감지합니다.
- 기한 내 복귀하면 같은 참가 ID·토큰·돌 색상·보드·차례·재대결 동의를 유지합니다. 접속 상태 변경도 `revision`을 올려 양쪽에 전파합니다.
- 착수·카드 선택·점프의 `revision` 검사는 "화면이 본 뒤로 판 내용이 바뀌었는지"만 봅니다. 서버는 판 내용이 마지막으로 바뀐 버전(`gameRevision`, 응답에는 없음)을 따로 기억하고, 요청한 `revision`이 `gameRevision` 이상·현재 `revision` 이하면 받습니다. 그래서 상대가 끊겼다 돌아오는 동안처럼 접속 상태만 바뀐 사이에 보낸 입력은 `STALE_ROOM`으로 거절하지 않습니다. 같은 화면에서 두 번 보낸 입력은 첫 입력이 판을 바꾸므로 거절됩니다.
- 한 사람이라도 연결이 없으면 착수를 `PLAYER_DISCONNECTED`로 거절합니다. 새 재대결 동의도 막되 본인의 기존 동의 취소는 허용합니다.
- 기한이 지나면 `status=closed`, `closeReason=reconnect_timeout`으로 전환하고 마지막 보드를 보존합니다. 단절을 임의의 기권승/패로 처리하지 않습니다. 두 사람 모두 끊겼어도 서버 타이머가 종료합니다.
- 기한 확인과 재접속 등록을 같은 서비스 잠금 안에서 처리하므로 경계 시각의 늦은 재접속으로 방이 다시 열리지 않습니다.
- 명시적 퇴장은 `closeReason=left`, 전체 방 만료는 `expired`입니다. 닫힌 방의 조회와 소켓 인증은 기존 참가 토큰으로만 허용하며 최종 상태 한 번을 전달한 뒤 소켓을 닫습니다. 입장·착수·재대결은 410입니다.
- 닫힌 방은 닫힌 시각부터 20분 동안만 보관하고 저장소에서 지웁니다. 그 뒤 조회는 `ROOM_NOT_FOUND`입니다.

기본 설정은 `src/main/resources/application.properties`에서 조절합니다.

| 설정 | 기본값 | 의미 |
| --- | --- | --- |
| `room.recovery.grace-period-ms` | 120000 | 단절 확인 후 복귀 유예 2분 |
| `room.recovery.heartbeat-timeout-ms` | 45000 | 클라이언트 heartbeat 무수신 제한 45초 |
| `room.recovery.check-interval-ms` | 1000 | 서버의 기한 점검 주기 1초 |

소켓 잠금 밖에서 서비스 구독을 해제해 상태 전송과 종료가 동시에 일어나도 서로의 잠금을 기다리지 않게 합니다. 서버 메모리는 재시작 시 없어지며 이 기능은 서버 재시작 후의 영구 복구를 제공하지 않습니다.

## 재대결과 로비 복귀

종료된 게임에서 `PUT /api/games/{gameType}/rooms/{code}/rematch`를 호출합니다. 입력 예:

```json
{ "gameNumber": 1, "ready": true }
```

- `ready=true`는 동의, `ready=false`는 본인 동의 취소입니다. 토큰으로 참가자를 결정하며 다른 사람의 동의는 바꿀 수 없습니다.
- 응답과 소켓 상태에 `gameNumber`, `rematchReadyPlayerIds`가 포함됩니다. 한 사람만 동의하면 최종 보드를 유지합니다.
- 같은 입력을 반복해도 한 번만 반영합니다. 두 사람이 동의하면 같은 잠금 안에서 흑백 교대·초기 보드 설정·게임 번호 증가·동의 목록 비우기를 수행합니다.
- 참가 ID·닉네임·인증 토큰·방 주소는 유지합니다. 점수·차례·마지막 수·패스는 초기 보드 상태로 돌아갑니다.
- `revision`은 새 판에서도 초기화하지 않습니다. 지난 판의 착수는 `STALE_ROOM`, 지난 판의 재대결 요청은 `STALE_GAME`으로 거절합니다.
- 재대결 요청에 `revision` 대신 `gameNumber`를 사용하는 이유는 첫 동의로 방 버전이 바뀌어도 동시에 보낸 상대의 정상 동의를 받아야 하기 때문입니다.
- 로비 복귀는 기존 퇴장 API를 사용해 방을 닫고 동의 목록을 비웁니다. 마지막 보드는 종료 메시지에 남기므로 상대 화면에서 결과를 계속 볼 수 있습니다. 기존 참가자는 같은 토큰으로 `/state` 또는 소켓에서 최종 상태를 복구할 수 있습니다.

재대결은 기존 방의 6시간 만료 시간을 연장하지 않습니다. 현재 방의 결과만 표시하며 전적을 영구 저장하지 않습니다.

## 상태와 범위

- `waiting` → 상대 입장(여전히 `waiting`) → 참가자 준비 → 방장 시작 → `playing` → 판 종료 → `finished`.
- 대기실 준비 상태는 `RoomView.readyPlayerIds`입니다. 방장(`players`의 첫 번째)은 포함하지 않으며, 시작하거나 방이 닫히면 비웁니다. 같은 값을 반복 요청하면 `revision`을 올리지 않습니다.
- 준비·시작 오류: 형식 오류 `INVALID_READY`(400), 방장의 준비 `HOST_CANNOT_READY`(409), 방장이 아닌 사람의 시작 `NOT_HOST`(403), 혼자인 방 `NOT_ENOUGH_PLAYERS`(409), 준비 안 됨 `PLAYERS_NOT_READY`(409), 이미 시작한 방 `NOT_WAITING`(409).
- 게임별 상태(`mole`, `pong` 등)는 시작 후에 만들어집니다. 오델로만 방을 만들 때 빈 보드가 있습니다.
- `finished` → 두 참가자 재대결 동의 → 흑백 교대 후 `playing`.
- 게임 시작 후에는 어느 참가자든 명시적으로 나가면 방을 닫고(`closeReason=left`) 상대에게 종료를 알립니다.
- 대기실(`waiting`)에서 참가자가 나가거나 복귀 기한이 지나면 그 참가자만 내보냅니다. 토큰은 무효가 되고, 방장은 대기실에 남아 같은 초대 링크로 다시 받을 수 있습니다.
- 대기실에서 방장이 나가면 방을 닫고 `closeReason=host_left`를 알립니다. 방장의 복귀 기한이 지나면 기존처럼 `reconnect_timeout`으로 닫습니다.
- 방 유효 시간은 생성 후 6시간입니다. 동시 입장은 원자적으로 처리합니다.
- 서버가 차례와 규칙을 검증합니다. `revision`으로 중복·오래된 착수를 거절합니다.
- 방은 최대 1,000개이며 만료 방은 주기 점검과 새 방 생성 시 정리합니다. 정원이 차면 가장 먼저 닫힌 방을 비워 새 방을 받고, 열린 방만으로 찼을 때만 `ROOM_LIMIT`(503)으로 거절합니다.
- 한 IP는 닫히지 않은 방을 동시에 50개까지 만들 수 있습니다. 넘으면 `ROOM_CREATE_LIMIT`(429)이며, 방을 나가거나 방이 닫히면 다시 만들 수 있습니다.
- 사용자 IP는 `app.client-ip-header`(환경 변수 `CLIENT_IP_HEADER`, 기본 `CF-Connecting-IP`) 헤더에서 읽고, 없으면 접속 주소를 씁니다. Render는 Cloudflare가 이 헤더에 실제 IP를 넣습니다. 프록시 없이 직접 공개하는 서버는 사용자가 헤더를 꾸밀 수 있으므로 빈 값으로 설정하세요. `X-Forwarded-For`는 앞부분을 꾸밀 수 있어 사용하지 않습니다.
- 서버 재시작 시 방·게임이 사라집니다. 현재는 단일 서버 메모리로 운영합니다.
- 탭을 닫는 것은 명시적인 방 나가기와 다릅니다. 참가 정보를 유지한 재접속은 유예 기한 안에 가능하며, 돌아오지 않으면 승패 판정 없이 방을 종료합니다.

## 게임 코드 구조

`othello/`, `mole/`, `bell/`, `pong/`, `memory/`, `omok/`, `snake/`, `connectfour/`, `jumpup/`, `stacktower/`은 각 게임의 독립된 규칙 모듈입니다. 모든 모듈에서 `<Game>Match`가 한 판의 가변 상태와 규칙을 관리하고, `<Game>State`가 외부로 전달할 상태를 나타냅니다. HTTP나 Spring에 의존하지 않아 게임별로 단독 테스트할 수 있습니다. 오델로·오목·커넥트 4는 보드 계산을 각각 `OthelloRules`, `OmokRules`, `ConnectFourRules`에 추가로 분리합니다.

`game/GameMatch<State>`의 `tick`, `finished`, `snapshot`으로 시간·종료·상태 조회 방식을 통일합니다. 턴제인 오델로의 `tick`은 상태를 변경하지 않습니다. `game/GameType`은 URL의 게임 ID와 경기 생성 방법을 연결하며, 첫 입장과 재대결이 같은 생성 경로를 사용합니다. 턴제 판 게임(오델로·오목·커넥트 4)은 `game/TurnBoardMatch`(현재 차례·착수)를 구현하고 `GameType`의 `turnBoard`를 `true`로 둡니다. 착수 입력(`room/RoomGameInputs.move`)은 이 인터페이스만 사용하므로 새 턴제 게임을 추가해도 착수 코드를 바꾸지 않습니다. 두 표시가 맞는지는 `GameTypeTests`가 확인합니다. 세 게임의 공통 판 계산(복사·경계·줄 찾기)은 `game/board/BoardGrid`, 좌표는 `game/board/Position`에 있습니다.

방에는 선택한 경기 객체 하나만 저장합니다. `RoomService`는 컨트롤러·소켓이 부르는 입구로 잠금·방 찾기·인증만 하고, 실제 처리는 흐름별 클래스에 맡깁니다(아래 폴더 목록 참고). `RoomGameTicker`는 두더지/벨/카드 80ms, 퐁 20ms, 뱀 25ms의 주기로 진행을 요청합니다. 모든 게임은 방 만료와 복귀 기한을 확인한 뒤 진행하며, 변경된 상태만 `revision`을 증가시켜 전송합니다.

`RoomView.othello`, `mole`, `bell`, `pong`, `memory`, `omok`, `snake`, `connectFour`, `jumpUp`, `stackTower`은 각 게임의 상태이며 선택하지 않은 게임 필드와 대기실(`waiting`)의 모든 게임 필드는 `null`입니다. `snapshot`은 내부 배열·컬렉션을 복사해 외부 코드가 경기를 변경하지 못하게 합니다.

승패는 모든 게임에서 서버가 정해 각 게임 상태에 담습니다. 턴제 판 게임(오델로·오목·커넥트 4)은 `winner`(이긴 돌 색), 나머지 게임은 `winnerPlayerId`(이긴 참가자 ID)입니다. 진행 중이거나 무승부면 `null`이고, 기권으로 끝난 판은 점수·돌 개수와 관계없이 기권하지 않은 쪽입니다. 예를 들어 오델로는 정상 종료 시 돌이 더 많은 색, 두더지 잡기는 30초 종료 시 점수가 높은 참가자(동점이면 `null`)가 승자입니다. 기권한 사람은 방 응답의 `forfeitPlayerId`로도 알립니다.

## 폴더

- `room/`: 방 컨트롤러, 서비스, API DTO, 오류 응답.
- `room/RoomService`: 방 기능의 입구. 서비스 잠금 하나로 요청을 한 번에 하나씩 처리하고, 방을 찾아 참가 토큰을 확인한 뒤 아래 클래스에 넘깁니다. 아래 클래스는 스스로 잠그지 않으므로 이 잠금 안에서만 부릅니다.
- `room/RoomRegistry`: 방 저장소. 방 코드 발급, 정원·IP별 생성 제한, 게임별 주소의 방 찾기, 유효 시간·보관 기한·복귀 기한에 따른 종료와 삭제, 게임별 주기 진행.
- `room/RoomLifecycle`: 방 만들기·입장·대기실 준비·시작·실시간 연결·퇴장.
- `room/RoomNextGame`: 기권·재대결·재대결 거절·게임 변경.
- `room/RoomGameInputs`: 게임별 입력(착수·두더지·벨·패들·방향·카드·점프·층 떨어뜨리기·오목 규칙)의 입력 계약 검사와 방 상태 반영. 규칙 계산은 각 게임의 `Match`가 합니다.
- `room/RoomPublisher`: 외부용 응답(`RoomView`·`Preview`) 만들기와 변경 알림. `room/RoomChecks`: 여러 클래스가 함께 쓰는 검사(판 번호·진행 상태·연결·게임 이름).
- `room/Room`, `room/Member`: 서버 메모리의 방 상태와 토큰을 포함한 참가자. 응답으로 그대로 내보내지 않습니다.
- `room/recovery/RoomPresence`: 참가자별 소켓 수명과 복귀 기한.
- `room/recovery/RecoveryPolicy`, `RecoveryConfig`, `RoomRecoveryMonitor`: 복구 설정과 서버의 주기적인 기한 확인.
- `room/ready/ReadyPlayers`: 참가 ID별 대기실 준비·재대결 동의·전원 동의 확인. 방 전환은 `RoomLifecycle`·`RoomNextGame`이, 잠금은 `RoomService`가 담당합니다.
- `room/realtime/RoomUpdates`: 방별 구독 등록·해제와 상태 알림.
- `room/realtime/RoomSocketHandler`: 최초 인증, 메시지 분기, 연결 정리.
- `room/realtime/RoomSocketConnection`: 기기별 전송 큐와 순차 전송.
- `room/realtime/RoomSocketConfig`, `RoomSocketMessage`: 접속 경로와 전송 형식.
- `game/`: 공통 경기 수명 인터페이스와 게임별 생성 방법.
- `othello/`, `mole/`, `bell/`, `pong/`, `memory/`, `omok/`, `snake/`, `connectfour/`, `jumpup/`, `stacktower/`: 게임별 경기 모델과 공개 상태, 필요한 순수 규칙 계산. `snake/Direction`은 뱀 방향 값입니다. 점프 업은 물리 상수(`JumpUpPhysics`), 궤적 계산(`JumpUpSimulator`), 발판 생성(`JumpUpCourse`)을 나눠 둡니다.
- `room/RoomGameTicker`: 게임별 진행 주기를 관리하는 공통 스케줄러.
- `src/test/.../room/`: 방 서비스, 동시 입장, 두 HTTP 클라이언트 통합 테스트.
- `src/test/.../room/RoomRecoveryTests`: 조작 가능한 시계로 복귀 직전/경계, 중복 소켓 종료, 양쪽 단절과 종료 후 조회 검증.
- `src/test/.../room/realtime/RoomHeartbeatTests`: 실제 소켓의 무응답 감지, 복귀 기한 자동 종료와 최종 상태 재전송 검증.
- `src/test/.../room/realtime/`: 실제 WebSocket 인증·출처 검사, 방 격리, 입장·착수·퇴장 전송, 재접속, 한 판 전체의 양쪽 보드 일치 검사.
- `src/test/.../room/rematch/`: 인증·종료 상태 검사, 중복/취소 요청, 동시 동의, 흑백 교대, 지난 판 요청 거절, 수락과 퇴장 경합 검사.
- `src/test/.../othello/`: 규칙 및 100판 시뮬레이션 테스트.
- `src/test/.../{othello,mole,bell,pong,memory,omok,snake,connectfour,jumpup,stacktower}/`: 게임별 경기 모델과 스냅샷 독립성 테스트.
- `src/test/.../room/RoomGameLifecycleTests`: 모든 게임의 상태 분리, 연결 복귀, 만료 후 추가 진행 방지 검증.

## 테스트

Java 25의 `JAVA_HOME`을 설정한 뒤 `./mvnw -B -ntp test`를 실행합니다. 프로젝트 로컬 JDK를 사용하는 PowerShell 예:

```powershell
$env:JAVA_HOME = (Get-ChildItem ../.tools -Directory -Filter 'jdk-25*' | Sort-Object Name -Descending | Select-Object -First 1).FullName
.\mvnw.cmd -B -ntp test
```

배포할 때는 프런트엔드와 같은 도메인의 `/api`, `/ws`를 이 서버로 프록시하고, 프런트엔드 `/room/*` 요청을 SPA의 `index.html`로 연결해야 합니다. `/ws`에는 WebSocket의 `Upgrade`·`Connection` 헤더와 원래 `Host`를 전달해야 합니다. HTTPS 페이지는 자동으로 `wss:`를 사용합니다. 프록시가 TLS를 종료하는 경우 Spring이 원래 HTTPS 출처를 알 수 있도록, 신뢰하는 프록시에서만 전달 헤더를 설정·처리하세요.

위 설명은 동일 출처 프록시 배포 방식입니다. Vercel에 프런트엔드를 별도로 배포할 때는 프런트엔드의 `VITE_BACKEND_ORIGIN`에 백엔드 HTTPS 출처를 지정하고, 백엔드의 `FRONTEND_ALLOWED_ORIGINS`에 프런트엔드 출처를 지정합니다. 예: `https://doran.vercel.app`. 여러 출처는 쉼표로 구분하며 경로나 마지막 `/`는 붙이지 않습니다. 변경 후 백엔드를 재시작합니다. HTTP CORS와 WebSocket에 같은 허용 목록이 적용됩니다. 비어 있으면 기존 동일 출처 방식으로 동작합니다. 자세한 절차는 [Vercel 배포 안내](../frontend/VERCEL.md)를 참고하세요.
