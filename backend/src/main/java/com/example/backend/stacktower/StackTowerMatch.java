package com.example.backend.stacktower;

import com.example.backend.game.GameMatch;
import com.example.backend.stacktower.StackTowerState.Block;
import com.example.backend.stacktower.StackTowerState.Builder;
import com.example.backend.stacktower.StackTowerState.Drop;
import com.example.backend.stacktower.StackTowerState.Moving;
import com.example.backend.stacktower.StackTowerState.World;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 스택 타워 한 판의 상태와 규칙입니다. 두 사람이 번갈아 좌우로 움직이는 층을 떨어뜨려 케이크를 쌓습니다.
 *
 * <ul>
 *   <li>층은 바로 아래 층과 겹친 부분만 남고 삐져나온 부분은 잘려 떨어집니다. 그래서 층이 점점 좁아집니다.</li>
 *   <li>아래 층과 거의 정확히 맞추면(완벽) 잘리지 않고 너비를 그대로 유지합니다.</li>
 *   <li>층이 쌓일수록 움직이는 속도가 빨라집니다(최소 SWEEP 시간까지).</li>
 *   <li>자기 차례에 아래 층에 하나도 걸치지 못하면 그 사람이 지고 상대가 이깁니다.</li>
 * </ul>
 *
 * 층의 위치는 시작 시각과 속도로 계산합니다. 브라우저가 보낸 위치는 믿지 않습니다.
 * 화면은 같은 식으로 위치를 그려 서버와 같은 움직임을 보여 줍니다.
 *
 * <p>판정 시각: 요청은 네트워크 지연만큼 늦게 도착하므로, 도착 시각으로 판정하면 화면에서 본 위치와 어긋납니다
 * (가장 빠를 때 50ms 지연이면 약 6만큼 밀려 완벽 허용 오차 1.2를 크게 넘습니다).
 * 그래서 브라우저가 함께 보낸 "누른 시각"(서버 시계 기준)으로 판정하되, 도착 시각보다 MAX_LATENCY_MILLIS 넘게
 * 이전이면 그 한도까지만 당깁니다. 미래 시각은 도착 시각으로, 층이 움직이기 전 시각은 출발 시각으로 맞춥니다.
 * 최종 판정은 여전히 서버가 하며, 조작된 시각으로 얻을 수 있는 이득도 이 짧은 범위 안으로 제한됩니다.
 */
public final class StackTowerMatch implements GameMatch<StackTowerState> {

    // 무대 너비와 한 층의 화면용 높이입니다.
    static final double WORLD_WIDTH = 100;
    static final double LAYER_HEIGHT = 8;
    // 첫 받침과 첫 움직이는 층의 너비입니다. 받침은 무대 가운데에 놓습니다.
    static final double START_WIDTH = 50;
    // 이 오차(논리 길이) 안으로 맞추면 완벽입니다. 무대 너비의 1.2%입니다.
    static final double PERFECT_TOLERANCE = 1.2;
    // 겹친 길이가 이보다 짧으면 쌓지 못한 것으로 봅니다. 너무 얇은 층이 남아 판이 끝없이 이어지는 것을 막습니다.
    static final double MIN_OVERLAP = 0.5;
    // 한쪽 끝에서 반대쪽 끝까지 가는 시간입니다. 층마다 SWEEP_STEP_MILLIS씩 빨라져 MIN_SWEEP_MILLIS에서 멈춥니다.
    static final long START_SWEEP_MILLIS = 1600;
    static final long SWEEP_STEP_MILLIS = 40;
    static final long MIN_SWEEP_MILLIS = 600;
    // 판이 시작한 뒤 첫 층이 움직이기까지, 그리고 층을 쌓은 뒤 다음 층이 움직이기까지 기다리는 시간입니다.
    // 뒤쪽 시간 동안 화면이 잘려 떨어지는 장면과 카메라 이동을 보여 주며, 그동안 들어온 입력은 받지 않습니다.
    static final long START_DELAY_MILLIS = 1500;
    static final long SETTLE_MILLIS = 900;
    // 응답에 담는 위쪽 층 수입니다. 화면에 보이는 층보다 넉넉하게 보냅니다.
    static final int TOWER_WINDOW = 12;
    // 누른 시각을 믿어 줄 최대 지연입니다. 보통의 모바일 왕복 지연을 덮을 만큼 두되,
    // 너무 길면 조작한 브라우저가 지난 시간 중 가장 잘 맞았던 순간을 골라 보낼 여지가 커지므로 짧게 둡니다.
    static final long MAX_LATENCY_MILLIS = 250;

    private static final World WORLD = new World(
        WORLD_WIDTH,
        LAYER_HEIGHT,
        START_WIDTH,
        PERFECT_TOLERANCE
    );

    // [1P, 2P] 순서입니다. 1P가 먼저 쌓습니다.
    private final List<String> playerIds;
    // 쌓인 모든 층입니다. 0번이 받침입니다. 응답에는 위쪽 TOWER_WINDOW개만 담습니다.
    private final List<Block> tower = new ArrayList<>();
    private final int[] placed = new int[2];
    private final int[] perfects = new int[2];
    // 지금 층을 떨어뜨릴 차례인 참가자의 순번(0 = 1P, 1 = 2P)입니다.
    private int turn;
    private int combo;
    private int dropCount;
    private Drop lastDrop;
    // 움직이는 층입니다. startsAt은 첫 tick에서 정해지므로 처음에는 null입니다. 끝난 판은 null입니다.
    private Moving moving;
    // 끝난 판의 승자 순번입니다. 진행 중이면 -1입니다.
    private int winner = -1;
    private String endReason;

    public StackTowerMatch(List<String> playerIds) {
        if (playerIds.size() != 2) {
            throw new IllegalArgumentException("스택 타워는 두 사람이 함께합니다.");
        }
        this.playerIds = List.copyOf(playerIds);
        // 받침은 무대 가운데에 놓습니다.
        tower.add(new Block(0, (WORLD_WIDTH - START_WIDTH) / 2, START_WIDTH, null));
        this.moving = movingFor(1, START_WIDTH, null);
    }

    // 재대결은 직전 판의 2P가 1P가 되어 먼저 쌓습니다.
    public StackTowerMatch rematch() {
        return new StackTowerMatch(List.of(playerIds.get(1), playerIds.get(0)));
    }

    // level층 움직이는 층을 만듭니다. 홀수 층은 오른쪽에서, 짝수 층은 왼쪽에서 출발해 매번 같은 쪽에서 나오지 않게 합니다.
    private static Moving movingFor(int level, double width, Instant startsAt) {
        long sweep = Math.max(
            MIN_SWEEP_MILLIS,
            START_SWEEP_MILLIS - (long) (level - 1) * SWEEP_STEP_MILLIS
        );
        return new Moving(level, width, 0, WORLD_WIDTH - width, sweep, level % 2 == 1, startsAt);
    }

    /**
     * 움직이는 층의 왼쪽 끝 위치를 계산합니다. 서버 판정과 화면 그리기가 같은 식을 씁니다.
     *
     * <pre>
     * phase = (경과ms ÷ sweepMillis + (startFromMax ? 1 : 0)) mod 2   // 0~2
     * frac  = phase ≤ 1 ? phase : 2 − phase                           // 0→1→0 삼각파
     * left  = minLeft + frac × (maxLeft − minLeft)
     * </pre>
     *
     * 시작 시각 전에는 경과 시간을 0으로 보아 출발 가장자리에 멈춰 있습니다.
     */
    static double leftAt(Moving moving, Instant now) {
        long elapsed = Math.max(0, Duration.between(moving.startsAt(), now).toMillis());
        double phase =
            ((double) elapsed / moving.sweepMillis() + (moving.startFromMax() ? 1 : 0)) % 2;
        double fraction = phase <= 1 ? phase : 2 - phase;
        return moving.minLeft() + fraction * (moving.maxLeft() - moving.minLeft());
    }

    // 판이 처음 진행될 때 첫 층의 출발 시각을 정합니다. 연결이 끊긴 동안은 시작하지 않고 기다립니다.
    // 시작 시각이 바뀌면 true를 돌려 화면에 알립니다.
    @Override
    public boolean tick(Instant now, boolean connected) {
        if (finished() || moving.startsAt() != null || !connected) {
            return false;
        }
        moving = withStart(moving, now.plusMillis(START_DELAY_MILLIS));
        return true;
    }

    private static Moving withStart(Moving moving, Instant startsAt) {
        return new Moving(
            moving.level(),
            moving.width(),
            moving.minLeft(),
            moving.maxLeft(),
            moving.sweepMillis(),
            moving.startFromMax(),
            startsAt
        );
    }

    // 지금 층을 떨어뜨릴 차례인 참가자입니다. 끝난 판은 null입니다.
    public String currentPlayerId() {
        return finished() ? null : playerIds.get(turn);
    }

    // 지금 떨어뜨릴 수 있는지입니다. 움직이기 전(시작 대기·장면 재생 중)에는 받지 않습니다.
    public boolean ready(Instant now) {
        return !finished() && moving.startsAt() != null && !now.isBefore(moving.startsAt());
    }

    // 지금까지 떨어뜨린 횟수입니다. 화면이 본 횟수와 비교해 늦게 도착한 입력을 거절하는 데 씁니다.
    public int dropCount() {
        return dropCount;
    }

    // 누른 시각을 모를 때(예전 화면·테스트)는 요청이 도착한 시각으로 판정합니다.
    public void drop(String playerId, Instant now) {
        drop(playerId, now, now);
    }

    /**
     * 판정에 쓸 시각입니다. 누른 시각(pressedAt)을 [도착 시각 − MAX_LATENCY_MILLIS, 도착 시각(now)] 안으로 맞추고,
     * 층이 움직이기 시작한 시각보다 앞으로는 당기지 않습니다.
     */
    static Instant judgedAt(Moving moving, Instant now, Instant pressedAt) {
        Instant earliest = now.minusMillis(MAX_LATENCY_MILLIS);
        if (earliest.isBefore(moving.startsAt())) {
            earliest = moving.startsAt();
        }
        if (pressedAt.isBefore(earliest)) {
            return earliest;
        }
        return pressedAt.isAfter(now) ? now : pressedAt;
    }

    /**
     * 현재 차례인 참가자가 움직이는 층을 떨어뜨립니다.
     * now는 요청이 도착한 서버 시각, pressedAt은 화면에서 누른 시각(서버 시계 기준)입니다.
     * 위치는 judgedAt으로 고른 시각의 서버 계산값이며, 움직이는 중인지와 다음 층의 출발 시각은 도착 시각으로 정합니다.
     * 차례·시작 여부는 room/RoomGameInputs가 먼저 검사해 오류 코드로 알리며, 여기서는 규칙이 깨지지 않도록 한 번 더 막습니다.
     */
    public void drop(String playerId, Instant now, Instant pressedAt) {
        if (finished()) {
            throw new IllegalStateException("이미 끝난 판입니다.");
        }
        if (!playerIds.get(turn).equals(playerId)) {
            throw new IllegalStateException("상대방의 차례입니다.");
        }
        if (!ready(now)) {
            throw new IllegalStateException("층이 움직이기 시작한 뒤에 떨어뜨려 주세요.");
        }
        int dropper = turn;
        Block top = tower.getLast();
        double left = leftAt(moving, judgedAt(moving, now, pressedAt));
        double width = moving.width();
        double right = left + width;
        int level = moving.level();

        // 겹친 구간과 그 바깥으로 삐져나온 조각을 계산합니다.
        double overlapLeft = Math.max(left, top.left());
        double overlapRight = Math.min(right, top.right());
        double overlap = overlapRight - overlapLeft;

        String outcome;
        double placedLeft;
        double placedWidth;
        double cutLeft;
        double cutWidth;
        if (Math.abs(left - top.left()) <= PERFECT_TOLERANCE) {
            // 완벽: 아래 층 위치에 딱 맞춰 놓고 너비를 지킵니다. 이 층은 top.width()와 같은 너비입니다.
            outcome = "perfect";
            placedLeft = top.left();
            placedWidth = width;
            cutLeft = 0;
            cutWidth = 0;
        } else if (overlap < MIN_OVERLAP) {
            // 하나도 걸치지 못했습니다. 층 전체가 떨어지고 떨어뜨린 사람이 집니다.
            outcome = "miss";
            placedLeft = left;
            placedWidth = 0;
            cutLeft = left;
            cutWidth = width;
        } else {
            // 일부 잘림: 겹친 부분만 남고 왼쪽 또는 오른쪽으로 삐져나온 조각이 떨어집니다.
            outcome = "cut";
            placedLeft = overlapLeft;
            placedWidth = overlap;
            cutWidth = width - overlap;
            cutLeft = left < top.left() ? left : overlapRight;
        }

        dropCount++;
        lastDrop = new Drop(
            dropCount,
            playerIds.get(dropper),
            outcome,
            level,
            left,
            width,
            placedLeft,
            placedWidth,
            cutLeft,
            cutWidth
        );
        if (outcome.equals("miss")) {
            combo = 0;
            moving = null;
            lose(dropper, "miss");
            return;
        }
        tower.add(new Block(level, placedLeft, placedWidth, playerIds.get(dropper)));
        placed[dropper]++;
        if (outcome.equals("perfect")) {
            perfects[dropper]++;
            combo++;
        } else {
            combo = 0;
        }
        // 다음 층은 방금 쌓인 너비로 SETTLE_MILLIS 뒤에 움직이기 시작하고 차례가 넘어갑니다.
        moving = movingFor(level + 1, placedWidth, now.plusMillis(SETTLE_MILLIS));
        turn = 1 - turn;
    }

    // 지금 떨어뜨린 사람(loser)이 지고 상대가 이깁니다.
    private void lose(int loser, String reason) {
        winner = 1 - loser;
        endReason = reason;
    }

    // 기권한 사람이 지고 상대가 이깁니다. 자기 차례가 아니어도 기권할 수 있습니다.
    // 스택 타워는 참가자 ID로 기권한 사람을 찾으므로 돌 색(loserColor)은 쓰지 않습니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        int loser = playerIds.indexOf(loserPlayerId);
        if (loser < 0) {
            throw new IllegalArgumentException("이 판의 참가자가 아닙니다.");
        }
        lose(loser, "forfeit");
        moving = null;
    }

    @Override
    public boolean finished() {
        return winner >= 0;
    }

    @Override
    public StackTowerState snapshot() {
        int from = Math.max(0, tower.size() - TOWER_WINDOW);
        return new StackTowerState(
            WORLD,
            List.copyOf(tower.subList(from, tower.size())),
            tower.size() - 1,
            List.of(
                new Builder(playerIds.get(0), placed[0], perfects[0]),
                new Builder(playerIds.get(1), placed[1], perfects[1])
            ),
            currentPlayerId(),
            moving,
            combo,
            dropCount,
            lastDrop,
            finished(),
            finished() ? playerIds.get(winner) : null,
            endReason
        );
    }
}
