package com.example.backend.jumptower;

import java.util.List;

// 점프 타워 한 판의 공개 상태입니다. 모든 길이는 JumpTowerPhysics의 논리 좌표(플레이어 너비 = 1)입니다.
// world: 화면이 좌표를 확대·축소해 그리는 데 필요한 고정 크기입니다.
// player: 캐릭터 발밑 가운데 위치입니다. 추락·가시로 끝난 판은 마지막으로 계산한 위치입니다.
// platforms: 항상 두 개이며 [지금 서 있는 발판, 올라가야 할 다음 발판] 순서입니다.
// height: 높이 단계(두 사람의 안착 성공 횟수 합)입니다. 0에서 시작합니다.
// climbers: [1P, 2P] 순서의 참가자별 안착 성공 횟수입니다. 1P가 먼저 뜁니다.
// currentPlayerId: 지금 뛸 차례인 참가자입니다. 끝난 판은 null입니다.
// jumpCount·lastJump: 이번 판에서 뛴 횟수와 마지막 점프의 궤적입니다. 첫 점프 전에는 0과 null입니다.
// spikesActive: 가시 단계(높이 단계 2 이상)인지입니다. 새로 만드는 발판에 가시가 나올 수 있습니다.
// winnerPlayerId·endReason: 끝난 판의 승자와 이유("spike", "fall", "forfeit")입니다. 진행 중에는 null입니다.
// 모든 목록은 바꿀 수 없는 복사본이므로 응답을 고쳐도 서버의 판이 바뀌지 않습니다.
public record JumpTowerState(
    World world,
    Point player,
    List<Platform> platforms,
    int height,
    List<Climber> climbers,
    String currentPlayerId,
    int jumpCount,
    Jump lastJump,
    boolean spikesActive,
    boolean finished,
    String winnerPlayerId,
    String endReason
) {
    // 화면이 서버 좌표를 그리는 데 쓰는 고정 크기입니다. 값은 JumpTowerPhysics의 상수 그대로입니다.
    public record World(
        double width,
        double viewHeight,
        double cameraBelow,
        double playerWidth,
        double playerHeight,
        double platformThickness,
        double spikeHeight,
        double maxChargeMillis
    ) {}

    public record Point(double x, double y) {}

    // level은 몇 번째로 만든 발판인지입니다. 시작 발판이 0이며 지금 발판은 항상 높이 단계와 같습니다.
    // left·top·width는 발판 윗면의 왼쪽 끝, 높이, 너비입니다. 발판 두께는 world.platformThickness입니다.
    // spikeSide는 가시가 놓인 쪽("LEFT"/"RIGHT")이고 가시가 없으면 null, spikeWidth는 0입니다.
    // 가시는 발판 윗면의 왼쪽(또는 오른쪽) 끝에서 spikeWidth만큼 덮고, 높이는 world.spikeHeight입니다.
    public record Platform(
        int level,
        double left,
        double top,
        double width,
        String spikeSide,
        double spikeWidth
    ) {
        public double right() {
            return left + width;
        }

        // 발판 아랫면 높이입니다. 아래에서 올라오다 머리가 닿으면 더 올라가지 못합니다.
        public double bottom() {
            return top - JumpTowerPhysics.PLATFORM_THICKNESS;
        }

        // 가시가 덮는 가로 구간 [spikeStart, spikeEnd]입니다. 가시가 없으면 길이 0인 구간입니다.
        public double spikeStart() {
            return "RIGHT".equals(spikeSide) ? right() - spikeWidth : left;
        }

        public double spikeEnd() {
            return "LEFT".equals(spikeSide) ? left + spikeWidth : spikeStart() + spikeWidth;
        }
    }

    // 1P·2P 각각의 안착 성공 횟수입니다.
    public record Climber(String playerId, int landings) {}

    // 마지막 점프 한 번의 결과입니다. 화면은 frames를 frameMillis 간격으로 이어 그려 점프를 재생합니다.
    // chargeMillis·power: 서버가 0~최대로 보정한 누른 시간과 그에 따른 힘(0~1)입니다.
    // outcome: "next"(다음 발판 안착), "same"(같은 발판에 다시 착지), "spike"(가시), "fall"(추락)입니다.
    // frames: 출발점부터 마지막 위치까지의 궤적입니다. 마지막 점은 durationMillis 시각의 위치입니다.
    // settleMillis: 다음 발판에 안착한 뒤 카메라가 올라가고 새 발판이 나타나는 시간입니다. 그 밖에는 0입니다.
    // platforms: 점프를 시작할 때의 두 발판입니다. 안착 뒤 발판이 바뀌어도 이 값으로 점프 장면을 재생합니다.
    // spikesBegan·narrowed: 이 점프로 가시 단계가 시작됐는지, 새 발판이 좁아졌는지입니다. 화면 안내에 씁니다.
    public record Jump(
        int number,
        String playerId,
        JumpDirection direction,
        double chargeMillis,
        double power,
        String outcome,
        List<Point> frames,
        double frameMillis,
        long durationMillis,
        long settleMillis,
        List<Platform> platforms,
        boolean spikesBegan,
        boolean narrowed
    ) {}
}
