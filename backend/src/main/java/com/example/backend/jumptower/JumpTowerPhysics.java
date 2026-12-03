package com.example.backend.jumptower;

/**
 * 점프 타워의 물리값과 발판 생성 수치를 한곳에 모은 상수 모음입니다. 손맛을 조정할 때는 이 파일만 고칩니다.
 *
 * <p>단위: 모든 길이는 플레이어 크기의 배수로 적습니다. 서버 좌표 1.0은 플레이어 너비 1배입니다.
 * 서버는 화면 크기와 관계없이 이 논리 좌표로만 계산하고, 화면은 받은 좌표를 확대·축소해 그립니다.
 *
 * <p>좌표계: x는 왼쪽 벽이 0이고 오른쪽으로 커집니다. y는 시작 발판 윗면이 0이고 위로 커집니다.
 * 플레이어 위치 (x, y)는 발밑 가운데 점입니다.
 *
 * <p>조정 방법
 * <ul>
 *   <li>점프가 둥실둥실하거나 답답하면 MAX_JUMP_RISE_SECONDS를 바꿉니다. 높이·거리는 그대로 두고
 *       중력과 초속을 함께 다시 계산하므로, 같은 거리를 더 빨리(값을 줄이면) 또는 더 천천히 날아갑니다.</li>
 *   <li>더 높이·멀리 뛰게 하려면 MIN/MAX_JUMP_HEIGHT, MIN/MAX_JUMP_DISTANCE를 바꿉니다. 초속은 자동으로 역산됩니다.
 *       최대 점프를 바꾸면 다음 발판 생성 범위(RISE_MAX)도 함께 확인하세요.</li>
 *   <li>힘을 모으는 시간은 MAX_CHARGE_MILLIS입니다. 누른 시간과 초속은 선형 관계입니다.</li>
 *   <li>벽·발판 옆면에서 덜 튕기게 하려면 BOUNCE를 0에 가깝게, 더 튕기게 하려면 1에 가깝게 합니다.</li>
 *   <li>난이도는 발판 너비(…_PLATFORM_WIDTH, SHRINK_…), 가시(SPIKE_…), 생성 여유(PLANNED_MAX_POWER 등)로 조정합니다.</li>
 * </ul>
 */
public final class JumpTowerPhysics {

    private JumpTowerPhysics() {}

    // ── 크기 ────────────────────────────────────────────────
    // 모든 길이의 기준입니다. 너비 1, 키 1.2인 캐릭터입니다.
    public static final double PLAYER_WIDTH = 1.0;
    public static final double PLAYER_HEIGHT = 1.2 * PLAYER_WIDTH;
    // 양쪽 벽 사이의 고정 월드 너비입니다. 기기 화면이 넓든 좁든 같은 너비로 계산합니다.
    // 화면을 반으로 나눠 왼쪽 절반은 1P 존, 오른쪽 절반은 2P 존으로 씁니다(ZONE_WIDTH).
    // 한 존(9배)에 가장 넓은 발판(5배)을 두고도 좌우로 4배만큼 위치를 바꿀 수 있도록 18배로 정했습니다.
    // 존 바깥쪽 벽 근처에서는 반대 존까지 바로 건너기 어려우므로, 발판 생성이 한 단계 앞을 확인해
    // 건널 수 있는 발판만 만듭니다(JumpTowerCourse). 값을 바꾸면 JumpTowerCourseTests로 다시 확인하세요.
    public static final double WORLD_WIDTH = 18 * PLAYER_WIDTH;
    // 한 사람의 존 너비입니다. 1P가 올라갈 발판은 [0, ZONE_WIDTH], 2P가 올라갈 발판은 [ZONE_WIDTH, WORLD_WIDTH]
    // 안에만 만들어 두 사람이 좌우 대칭인 조건에서 겨루게 합니다. 시작 발판만 가운데에 걸쳐 놓습니다.
    public static final double ZONE_WIDTH = WORLD_WIDTH / 2;
    // 화면 한 장에 보이는 높이입니다. 화면 비율(너비:높이)은 WORLD_WIDTH:VIEW_HEIGHT = 9:8입니다.
    // 최대 점프의 꼭대기(지금 발판 + 7.2 + 키)까지 보이도록 CAMERA_BELOW와 함께 정합니다.
    public static final double VIEW_HEIGHT = 16 * PLAYER_WIDTH;
    // 카메라는 지금 서 있는 발판 윗면이 화면 아래에서 이만큼 위에 오도록 맞춥니다.
    // 플레이어가 이 화면 아래 경계보다 완전히 아래로 내려가면 추락 패배입니다.
    public static final double CAMERA_BELOW = 2.5 * PLAYER_HEIGHT;

    // ── 점프 ────────────────────────────────────────────────
    // 이 시간 이상 눌러도 힘이 더 늘지 않습니다. 아주 짧게 눌러도 최소 점프는 보장합니다.
    public static final double MAX_CHARGE_MILLIS = 600;
    // 평평한 바닥에서 뛰었을 때의 최고 높이와 다시 같은 높이로 내려왔을 때의 가로 이동 거리입니다.
    public static final double MIN_JUMP_HEIGHT = 0.5 * PLAYER_HEIGHT;
    public static final double MIN_JUMP_DISTANCE = 1.0 * PLAYER_WIDTH;
    public static final double MAX_JUMP_HEIGHT = 6.0 * PLAYER_HEIGHT;
    public static final double MAX_JUMP_DISTANCE = 8.0 * PLAYER_WIDTH;
    // 최대 점프가 꼭대기까지 오르는 데 걸리는 시간(초)입니다. 중력을 정하는 유일한 시간 값입니다.
    public static final double MAX_JUMP_RISE_SECONDS = 0.55;

    // 아래 값은 위 높이·거리에서 역산합니다. 직접 고치지 말고 위 값을 바꾸세요.
    // 높이 h = vy² / 2g, 꼭대기까지 시간 T = vy / g 이므로 g = 2h / T² 입니다.
    public static final double GRAVITY =
        (2 * MAX_JUMP_HEIGHT) / (MAX_JUMP_RISE_SECONDS * MAX_JUMP_RISE_SECONDS);
    // vy = √(2gh)
    public static final double MAX_SPEED_Y = Math.sqrt(2 * GRAVITY * MAX_JUMP_HEIGHT);
    public static final double MIN_SPEED_Y = Math.sqrt(2 * GRAVITY * MIN_JUMP_HEIGHT);
    // 같은 높이로 돌아오는 시간은 2vy / g 이므로 거리 d = vx · 2vy / g → vx = d·g / 2vy 입니다.
    public static final double MAX_SPEED_X = (MAX_JUMP_DISTANCE * GRAVITY) / (2 * MAX_SPEED_Y);
    public static final double MIN_SPEED_X = (MIN_JUMP_DISTANCE * GRAVITY) / (2 * MIN_SPEED_Y);

    // 벽이나 발판 옆면에 부딪히면 가로 속도에 이 값을 곱해 방향을 뒤집습니다. 세로 속도는 유지합니다.
    public static final double BOUNCE = 0.6;

    // ── 시뮬레이션 ──────────────────────────────────────────
    // 고정 시간 간격입니다. 한 간격에 최대 약 0.11만큼 움직이므로 두께 0.6인 발판을 뚫고 지나가지 않습니다.
    public static final double STEP_SECONDS = 1.0 / 240;
    // 화면에 보낼 궤적은 4간격(1/60초)마다 한 점씩 기록합니다. 화면은 점 사이를 이어 그립니다.
    public static final int STEPS_PER_FRAME = 4;
    public static final double FRAME_MILLIS = STEP_SECONDS * STEPS_PER_FRAME * 1000;
    // 정상적인 점프는 2초 안에 끝납니다. 계산이 끝나지 않는 일을 막는 안전 한도이며, 넘으면 추락으로 봅니다.
    public static final double MAX_FLIGHT_SECONDS = 6;
    // 다음 발판에 안착한 뒤 카메라가 올라가고 새 발판이 나타나는 연출 시간입니다. 이 시간까지 다음 입력을 받지 않습니다.
    public static final long SETTLE_MILLIS = 500;

    // ── 발판 ────────────────────────────────────────────────
    public static final double PLATFORM_THICKNESS = 0.5 * PLAYER_HEIGHT;
    public static final double MAX_PLATFORM_WIDTH = 5.0 * PLAYER_WIDTH;
    public static final double MIN_PLATFORM_WIDTH = 2.5 * PLAYER_WIDTH;
    // 높이 단계 SHRINK_START_STAGE 이후 SHRINK_EVERY_STAGES마다 SHRINK_STEP씩 좁아집니다.
    // 높이 단계 2마다 1라운드이므로 6은 3라운드입니다. 예: 단계 2~7은 5배, 8~13은 4.5배, 14~19는 4배 …
    public static final int SHRINK_START_STAGE = 2;
    public static final int SHRINK_EVERY_STAGES = 6;
    public static final double SHRINK_STEP = 0.5 * PLAYER_WIDTH;

    // ── 가시 ────────────────────────────────────────────────
    // 첫 라운드가 끝난 높이 단계 2부터 새로 만드는 발판에 가시가 나올 수 있습니다.
    public static final int SPIKE_START_STAGE = 2;
    public static final double SPIKE_CHANCE = 0.5;
    public static final double SPIKE_HEIGHT = 0.4 * PLAYER_HEIGHT;
    public static final double SPIKE_MIN_WIDTH = 1.0 * PLAYER_WIDTH;
    public static final double SPIKE_MAX_WIDTH = 2.0 * PLAYER_WIDTH;
    // 가시가 있어도 발판 위에 남겨야 하는 안전한 너비입니다.
    public static final double SAFE_MIN_WIDTH = 1.5 * PLAYER_WIDTH;

    // ── 다음 발판 생성 ──────────────────────────────────────
    // 다음 발판 윗면은 지금 발판 윗면보다 이 범위만큼 높습니다.
    public static final double RISE_MIN = 1.5 * PLAYER_HEIGHT;
    public static final double RISE_MAX = 4.0 * PLAYER_HEIGHT;
    // 여유 마진: 최대 힘의 85% 이하로 닿는 위치에만 만들고,
    // 어떤 힘을 중심으로 ±4%(누른 시간 약 ±24ms, 폭 약 48ms) 안의 힘이 모두 안전 구역에 안착해야 통과합니다.
    // 이 폭은 POWER_SCAN_STEP 간격으로 실제 점프를 계산해 확인합니다.
    public static final double PLANNED_MAX_POWER = 0.85;
    public static final double POWER_TOLERANCE = 0.04;
    public static final double POWER_SCAN_STEP = 0.01;
    // 계획한 착지 지점은 안전 구역 끝에서 이만큼 안쪽에 둡니다.
    public static final double LANDING_EDGE_MARGIN = 0.25 * PLAYER_WIDTH;
    // 점프의 최고점이 다음 발판 윗면보다 최소 이만큼은 높아야 위에서 내려앉을 수 있습니다.
    public static final double APEX_CLEARANCE = 0.5 * PLAYER_HEIGHT;
    // 무작위 배치를 이만큼 시도해도 조건을 만족하지 못하면 정해진 후보를 차례로 검사합니다.
    public static final int GENERATION_ATTEMPTS = 200;
    // 가시 바로 옆처럼 지금 자리에서 바로 벗어날 수 없을 때는, 이 힘 이하의 짧은 위치 조정 점프 한 번 뒤의 자리에서
    // 닿는 배치를 찾습니다. 위치 조정 점프 하나마다 무작위 배치를 HOP_ATTEMPTS번 시도합니다.
    public static final double HOP_MAX_POWER = 0.3;
    public static final double HOP_POWER_STEP = 0.05;
    public static final int HOP_ATTEMPTS = 40;

    // 누른 시간을 0~MAX_CHARGE_MILLIS로 보정합니다. 음수는 최소 점프, 너무 긴 시간은 최대 점프가 됩니다.
    // NaN처럼 시간이 아닌 값은 서비스가 먼저 거절하지만, 혹시 들어오면 최소 점프로 처리합니다.
    public static double clampCharge(double chargeMillis) {
        if (Double.isNaN(chargeMillis)) {
            return 0;
        }
        return Math.clamp(chargeMillis, 0, MAX_CHARGE_MILLIS);
    }

    // 보정한 누른 시간을 0~1의 힘으로 바꿉니다. 0은 최소 점프, 1은 최대 점프입니다.
    public static double powerOf(double chargeMillis) {
        return clampCharge(chargeMillis) / MAX_CHARGE_MILLIS;
    }

    // 힘(0~1)에 따른 처음 가로 속도입니다. 누른 시간과 선형 관계입니다.
    public static double speedX(double power) {
        return MIN_SPEED_X + (MAX_SPEED_X - MIN_SPEED_X) * power;
    }

    // 힘(0~1)에 따른 처음 세로 속도입니다. 누른 시간과 선형 관계입니다.
    public static double speedY(double power) {
        return MIN_SPEED_Y + (MAX_SPEED_Y - MIN_SPEED_Y) * power;
    }
}
