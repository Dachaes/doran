package com.example.backend.stacktower;

import java.time.Instant;
import java.util.List;

// 스택 타워 한 판의 공개 상태입니다. 모든 가로 길이는 StackTowerMatch의 논리 좌표(무대 너비 = 100)입니다.
// world: 화면이 좌표를 확대·축소해 그리는 데 필요한 고정 크기입니다.
// tower: 쌓인 층 중 위쪽 일부입니다. [아래 → 위] 순서이며 마지막이 지금 맨 위 층입니다.
// height: 시작 받침을 뺀 쌓은 층 수입니다. 0에서 시작합니다.
// builders: [1P, 2P] 순서의 참가자별 쌓은 층 수와 완벽하게 맞춘 횟수입니다. 1P가 먼저 쌓습니다.
// currentPlayerId: 지금 층을 떨어뜨릴 차례인 참가자입니다. 끝난 판은 null입니다.
// moving: 좌우로 움직이는 다음 층입니다. 끝난 판은 null입니다.
// combo: 지금 이어진 완벽 연속 횟수입니다.
// dropCount·lastDrop: 이번 판에서 떨어뜨린 횟수와 마지막 떨어뜨리기의 결과입니다. 첫 번째 전에는 0과 null입니다.
// winnerPlayerId·endReason: 끝난 판의 승자와 이유("miss", "forfeit")입니다. 진행 중에는 null입니다.
// 모든 목록은 바꿀 수 없는 복사본이므로 응답을 고쳐도 서버의 판이 바뀌지 않습니다.
public record StackTowerState(
    World world,
    List<Block> tower,
    int height,
    List<Builder> builders,
    String currentPlayerId,
    Moving moving,
    int combo,
    int dropCount,
    Drop lastDrop,
    boolean finished,
    String winnerPlayerId,
    String endReason
) {
    // width: 무대 너비, layerHeight: 한 층의 높이(화면용), startWidth: 첫 층 너비,
    // perfectTolerance: 이 거리 안이면 완벽으로 보는 오차입니다.
    public record World(
        double width,
        double layerHeight,
        double startWidth,
        double perfectTolerance
    ) {}

    // level은 몇 번째 층인지입니다. 시작 받침이 0이며 playerId는 쌓은 사람(받침은 null)입니다.
    public record Block(int level, double left, double width, String playerId) {
        public double right() {
            return left + width;
        }
    }

    public record Builder(String playerId, int placed, int perfects) {}

    // 움직이는 층입니다. 왼쪽 끝 위치는 minLeft~maxLeft 사이를 sweepMillis에 한 번씩 오가는 삼각파입니다.
    // 화면과 서버가 같은 식으로 위치를 계산합니다. 식은 StackTowerMatch.leftAt 주석에 있습니다.
    // startsAt: 움직이기 시작하는 서버 시각입니다. 그 전에는 가장자리에서 멈춰 있고 떨어뜨릴 수 없습니다.
    // 판이 막 시작해 아직 정해지지 않았다면 null입니다.
    // startFromMax: true면 maxLeft(오른쪽 끝)에서 출발합니다.
    public record Moving(
        int level,
        double width,
        double minLeft,
        double maxLeft,
        long sweepMillis,
        boolean startFromMax,
        Instant startsAt
    ) {}

    // 마지막 떨어뜨리기 한 번의 결과입니다. 화면은 이 값으로 층이 내려앉고 잘려 떨어지는 장면을 재생합니다.
    // outcome: "perfect"(완벽), "cut"(일부 잘림), "miss"(하나도 못 걸침)입니다.
    // droppedLeft·droppedWidth: 떨어뜨린 순간 움직이던 층의 위치와 너비입니다.
    // placedLeft·placedWidth: 쌓인 층입니다. miss면 너비 0입니다.
    // cutLeft·cutWidth: 잘려 떨어지는 조각입니다. 완벽이면 너비 0, miss면 층 전체입니다.
    public record Drop(
        int number,
        String playerId,
        String outcome,
        int level,
        double droppedLeft,
        double droppedWidth,
        double placedLeft,
        double placedWidth,
        double cutLeft,
        double cutWidth
    ) {}
}
