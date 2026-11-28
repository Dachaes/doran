# AGENTS.md

이 문서는 이 저장소에서 작업하는 Codex 및 코딩 에이전트를 위한 안내입니다. 변경할 영역의 README와 기존 코드를 먼저 확인하고, 요청과 관련된 범위만 수정하세요.

## 프로젝트 구성

- `frontend/`: React, TypeScript, Vite 기반 웹 앱. 화면, 게임 UI, 방 연결 및 복구 로직이 있습니다.
- `backend/`: Java 25, Spring Boot, Maven 기반 서버. 방과 게임 상태, HTTP API, WebSocket을 담당합니다.
- 루트 `README.md`: 서비스 개요. 실행 및 세부 동작은 `frontend/README.md`, `backend/README.md`를 참고하세요.

## 작업 원칙

- 기존 구조, 명명 방식, 코드 스타일을 따르고 변경 범위를 작게 유지하세요.
- 코드를 작성할 때는 주니어 개발자가 흐름과 의도를 이해할 수 있도록 적절한 단위로 설명 주석을 작성하세요.
- 프런트엔드와 백엔드 사이의 API, WebSocket 메시지, 게임 상태 형식을 바꿀 때는 양쪽 구현과 관련 테스트를 함께 확인하세요.
- 게임 규칙과 방 상태의 최종 판정은 백엔드에서 수행합니다. 프런트엔드는 서버가 전달한 최신 상태를 기준으로 표시하세요.
- 비밀값, 토큰, 로컬 환경 파일, 빌드 산출물은 커밋하지 마세요.
- 동작을 바꾸었다면 해당 동작을 검증하는 기존 테스트를 수정하거나 필요한 테스트를 추가하세요. 문서만 바꾼 경우 테스트 실행은 필수가 아닙니다.


## 실행 및 검증

명령은 표시된 디렉터리에서 실행하세요. 의존성 설치가 필요하면 해당 README를 먼저 확인하세요.

| 위치 | 명령 | 용도 |
| --- | --- | --- |
| `frontend/` | `npm run dev` | 개발 서버 실행 |
| `frontend/` | `npm run build` | 타입 검사 및 빌드 |
| `frontend/` | `npm run lint` | 정적 검사 |
| `frontend/` | `npm test` | 단위 테스트 |
| `frontend/` | `npm run test:e2e` | Playwright 브라우저 테스트 |
| `frontend/` | `npm run format:check` | 프런트엔드와 백엔드 Java 파일의 포맷 확인 |
| `backend/` | `./mvnw -B -ntp test` (Windows: `.\mvnw.cmd -B -ntp test`) | 백엔드 테스트 |

백엔드는 Java 25가 필요합니다. 프런트엔드 개발 서버는 기본적으로 `/api`와 `/ws`를 `http://127.0.0.1:8080`으로 전달합니다. 변경한 영역에 맞는 검증을 실행하고, 실행하지 못한 항목은 결과와 함께 알려주세요.
