package com.example.backend.snake;

import com.example.backend.game.GameMatch;
import com.example.backend.snake.SnakeState.Point;
import com.example.backend.snake.SnakeState.Snake;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * 서버 전용 뱀 대결 규칙입니다. 클라이언트는 방향만 보내며 이동·먹이·충돌·승패는 여기서 계산합니다.
 *
 * <p>한 판의 흐름: 두 사람 연결 → 3초 카운트다운 → 150ms마다 두 뱀이 동시에 한 칸 전진 → 누군가 쓰러지면 종료.
 * 한 틱 안에서는 두 뱀의 다음 머리 위치를 먼저 모두 계산한 뒤 충돌을 판정하므로, 참가 순서에 따른 선공 이점이 없습니다.
 */
public final class SnakeMatch implements GameMatch<SnakeState> {

    public static final int WIDTH = 20;
    public static final int HEIGHT = 20;
    public static final int TICK_MILLIS = 150;
    public static final int COUNTDOWN_MILLIS = 3000;
    public static final int FOOD_COUNT = 2;
    // 한 틱 사이에 "위 → 왼쪽"처럼 빠르게 두 번 꺾는 입력을 놓치지 않도록 참가자마다 최대 두 개까지 예약합니다.
    public static final int MAX_QUEUED_TURNS = 2;
    private static final long TICK_NANOS = TICK_MILLIS * 1_000_000L;
    private static final long SECOND_NANOS = 1_000_000_000L;

    // 첫 참가자(방장)는 왼쪽 위에서 오른쪽으로, 상대는 그 점대칭 위치인 오른쪽 아래에서 왼쪽으로 출발합니다.
    // 첫 칸이 머리입니다. 두 사람이 벽까지 남은 거리가 같아 출발 위치로 유리해지지 않습니다.
    private static final List<List<Point>> START_BODIES = List.of(
        List.of(new Point(4, 5), new Point(3, 5), new Point(2, 5)),
        List.of(new Point(15, 14), new Point(16, 14), new Point(17, 14))
    );
    private static final List<Direction> START_DIRECTIONS = List.of(
        Direction.RIGHT,
        Direction.LEFT
    );

    private final List<String> playerIds;
    private final RandomGenerator random;
    // 참가자별 몸통입니다. 앞(first)이 머리, 뒤(last)가 꼬리라서 전진은 앞에 넣고 뒤를 빼는 것으로 표현합니다.
    private final List<Deque<Point>> bodies = new ArrayList<>();
    private final Direction[] directions = new Direction[2];
    // 다음 틱부터 차례로 적용할 방향 예약입니다.
    private final List<Deque<Direction>> queuedTurns = List.of(
        new ArrayDeque<>(),
        new ArrayDeque<>()
    );
    private final boolean[] alive = { true, true };
    private final int[] scores = { 0, 0 };
    private final List<Point> foods = new ArrayList<>();
    private long countdownNanos = COUNTDOWN_MILLIS * 1_000_000L;
    // 마지막 전진 이후 흐른 시간입니다. TICK_NANOS가 쌓일 때마다 한 칸 전진합니다.
    private long sinceStepNanos;
    private boolean paused = true;
    private boolean finished;
    private String winnerPlayerId;
    private Instant lastTick;

    public SnakeMatch(List<String> playerIds, RandomGenerator random) {
        this(playerIds, random, START_BODIES, START_DIRECTIONS, null);
    }

    // 테스트에서 충돌 장면을 바로 만들 수 있도록 몸통·방향·먹이를 직접 지정하는 생성자입니다.
    // foods가 null이면 실제 경기처럼 대칭 위치에 먹이를 무작위로 놓습니다.
    SnakeMatch(
        List<String> playerIds,
        RandomGenerator random,
        List<List<Point>> startBodies,
        List<Direction> startDirections,
        List<Point> startFoods
    ) {
        if (playerIds.size() != 2 || playerIds.get(0).equals(playerIds.get(1))) {
            throw new IllegalArgumentException("뱀 대결은 서로 다른 두 참가자가 필요합니다.");
        }
        this.playerIds = List.copyOf(playerIds);
        this.random = random;
        for (int i = 0; i < 2; i++) {
            bodies.add(new ArrayDeque<>(startBodies.get(i)));
            directions[i] = startDirections.get(i);
        }
        if (startFoods == null) {
            placeMirroredFoods();
        } else {
            foods.addAll(startFoods);
        }
    }

    // 방향 예약입니다. 실제 이동은 다음 tick에서 일어납니다.
    // 예약된 마지막 방향(없으면 현재 방향)과 같거나 정반대인 입력, 예약이 가득 찬 뒤의 입력은 무시하고 false를 돌려줍니다.
    public boolean turn(String playerId, Direction direction) {
        int index = playerIds.indexOf(playerId);
        if (index < 0 || direction == null) {
            throw new IllegalArgumentException("참가자와 방향을 확인해 주세요.");
        }
        if (finished || !alive[index]) {
            return false;
        }
        Deque<Direction> queue = queuedTurns.get(index);
        Direction last = queue.isEmpty() ? directions[index] : queue.peekLast();
        if (direction == last || direction.isOpposite(last) || queue.size() >= MAX_QUEUED_TURNS) {
            return false;
        }
        queue.addLast(direction);
        return true;
    }

    // 연결 변화를 먼저 처리하고, 이어서 카운트다운과 전진을 진행합니다.
    // 상태가 실제로 바뀐 경우(일시정지 전환, 카운트다운 초 변경, 한 칸 전진)에만 true를 돌려줘 불필요한 방송을 줄입니다.
    @Override
    public boolean tick(Instant now, boolean connected) {
        if (finished) {
            return false;
        }
        if (!connected || paused || lastTick == null) {
            boolean changed = paused == connected;
            paused = !connected;
            lastTick = now;
            if (paused) {
                // 복귀 직후 끊기기 전에 눌러 둔 방향으로 혼자 꺾이지 않도록 예약도 비웁니다.
                queuedTurns.forEach(Deque::clear);
            }
            return changed;
        }
        // 시계 역행은 무시합니다.
        if (!now.isAfter(lastTick)) {
            return false;
        }
        // 서버가 오래 멈췄다가 돌아와도 한 번의 tick에서 최대 한 칸만 움직이도록 경과 시간을 제한합니다.
        long elapsed = Math.min(TICK_NANOS, Duration.between(lastTick, now).toNanos());
        lastTick = now;
        boolean changed = false;
        if (countdownNanos > 0) {
            long beforeSeconds = countdownSeconds();
            long used = Math.min(countdownNanos, elapsed);
            countdownNanos -= used;
            elapsed -= used;
            // 화면은 남은 초만 표시하므로 초가 바뀔 때만 알립니다. 0이 되는 순간(출발)도 여기에 포함됩니다.
            changed = beforeSeconds != countdownSeconds();
            if (countdownNanos > 0) {
                return changed;
            }
        }
        sinceStepNanos += elapsed;
        if (sinceStepNanos >= TICK_NANOS) {
            sinceStepNanos -= TICK_NANOS;
            step();
            changed = true;
        }
        return changed;
    }

    // 두 뱀을 동시에 한 칸 움직입니다.
    // 1) 예약된 방향을 하나씩 적용해 다음 머리 위치를 계산합니다.
    // 2) 이동 후의 몸통 기준으로 벽·몸통·머리 충돌을 판정합니다.
    // 3) 아무도 쓰러지지 않았을 때만 실제로 이동하고 먹이를 처리합니다.
    private void step() {
        Point[] heads = new Point[2];
        boolean[] grows = new boolean[2];
        for (int i = 0; i < 2; i++) {
            Direction next = queuedTurns.get(i).pollFirst();
            if (next != null) {
                directions[i] = next;
            }
            Point head = bodies.get(i).peekFirst();
            heads[i] = new Point(head.x() + directions[i].dx(), head.y() + directions[i].dy());
            grows[i] = foods.contains(heads[i]);
        }
        boolean[] crashed = new boolean[2];
        for (int i = 0; i < 2; i++) {
            crashed[i] =
                !inside(heads[i]) ||
                occupiedAfterMove(0, grows[0], heads[i]) ||
                occupiedAfterMove(1, grows[1], heads[i]);
        }
        // 두 머리가 같은 칸으로 들어가면(정면 충돌 포함) 둘 다 쓰러집니다.
        // 서로 자리를 맞바꾸는 경우는 상대의 이전 머리가 이동 후 목이 되므로 위의 몸통 검사에서 함께 걸립니다.
        if (heads[0].equals(heads[1])) {
            crashed[0] = true;
            crashed[1] = true;
        }
        if (crashed[0] || crashed[1]) {
            finish(crashed);
            return;
        }
        for (int i = 0; i < 2; i++) {
            Deque<Point> body = bodies.get(i);
            body.addFirst(heads[i]);
            if (grows[i]) {
                scores[i]++;
                foods.remove(heads[i]);
            } else {
                body.removeLast();
            }
        }
        // 먹은 만큼 새 먹이를 놓습니다. 판이 가득 차 빈 칸이 없으면 더 놓지 않습니다.
        while (foods.size() < FOOD_COUNT) {
            if (!placeRandomFood()) {
                break;
            }
        }
    }

    // 이동 후 owner의 몸통이 point를 차지하는지 확인합니다.
    // 이번 틱에 먹이를 먹지 않는 뱀은 꼬리가 한 칸 당겨지므로, 지금 꼬리가 있는 칸으로는 들어갈 수 있습니다.
    // 먹이를 먹는 뱀은 꼬리가 그대로 남으므로 그 칸에 들어가면 충돌입니다.
    private boolean occupiedAfterMove(int owner, boolean ownerGrows, Point point) {
        Deque<Point> body = bodies.get(owner);
        Iterator<Point> cells = body.iterator();
        int remaining = ownerGrows ? body.size() : body.size() - 1;
        while (remaining-- > 0) {
            if (cells.next().equals(point)) {
                return true;
            }
        }
        return false;
    }

    // 쓰러진 뱀을 표시하고 경기를 끝냅니다. 쓰러진 틱에는 아무도 이동하지 않아 충돌 직전 모습을 그대로 보여 줍니다.
    // 한 명만 쓰러지면 남은 사람이 승리하고, 둘이 함께 쓰러지면 점수와 상관없이 무승부입니다.
    private void finish(boolean[] crashed) {
        for (int i = 0; i < 2; i++) {
            alive[i] = !crashed[i];
        }
        finished = true;
        if (crashed[0] != crashed[1]) {
            winnerPlayerId = playerIds.get(crashed[0] ? 1 : 0);
        }
        queuedTurns.forEach(Deque::clear);
    }

    private static boolean inside(Point point) {
        return point.x() >= 0 && point.x() < WIDTH && point.y() >= 0 && point.y() < HEIGHT;
    }

    // 판의 중심을 기준으로 서로 마주 보는(점대칭) 두 칸에 첫 먹이를 놓습니다.
    // 출발 위치도 점대칭이라 두 사람 모두 같은 거리에서 시작합니다.
    private void placeMirroredFoods() {
        List<Point> candidates = new ArrayList<>();
        for (int y = 0; y < HEIGHT / 2; y++) {
            for (int x = 0; x < WIDTH; x++) {
                Point point = new Point(x, y);
                Point mirror = mirror(point);
                if (isEmpty(point) && isEmpty(mirror)) {
                    candidates.add(point);
                }
            }
        }
        while (foods.size() + 2 <= FOOD_COUNT && !candidates.isEmpty()) {
            Point point = candidates.remove(random.nextInt(candidates.size()));
            foods.add(point);
            foods.add(mirror(point));
        }
    }

    private static Point mirror(Point point) {
        return new Point(WIDTH - 1 - point.x(), HEIGHT - 1 - point.y());
    }

    // 뱀 몸통과 다른 먹이가 없는 칸 중 하나를 골라 먹이를 놓습니다. 빈 칸이 없으면 false입니다.
    private boolean placeRandomFood() {
        List<Point> empty = new ArrayList<>();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                Point point = new Point(x, y);
                if (isEmpty(point)) {
                    empty.add(point);
                }
            }
        }
        if (empty.isEmpty()) {
            return false;
        }
        foods.add(empty.get(random.nextInt(empty.size())));
        return true;
    }

    private boolean isEmpty(Point point) {
        return !foods.contains(point) && bodies.stream().noneMatch(body -> body.contains(point));
    }

    // 남은 카운트다운을 초 단위로 올림합니다. 2.1초 남았으면 3으로 표시합니다.
    private long countdownSeconds() {
        return (countdownNanos + SECOND_NANOS - 1) / SECOND_NANOS;
    }

    // 기권하면 기권한 사람의 뱀만 쓰러진 것으로 처리해 상대가 이깁니다.
    // 충돌 종료와 같은 finish를 써서 생존 표시·승자·예약된 방향이 한 경로로 정리되게 합니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        int loser = playerIds.indexOf(loserPlayerId);
        if (loser < 0) {
            throw new IllegalArgumentException("이 판의 참가자가 아닙니다.");
        }
        boolean[] crashed = new boolean[2];
        crashed[loser] = true;
        finish(crashed);
    }

    @Override
    public boolean finished() {
        return finished;
    }

    // 내부 목록 대신 복사한 값 객체를 반환해 조회자가 몸통이나 먹이를 수정하지 못하게 합니다.
    @Override
    public SnakeState snapshot() {
        List<Snake> snakes = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            snakes.add(
                new Snake(
                    playerIds.get(i),
                    List.copyOf(bodies.get(i)),
                    directions[i],
                    alive[i],
                    scores[i]
                )
            );
        }
        return new SnakeState(
            WIDTH,
            HEIGHT,
            TICK_MILLIS,
            List.copyOf(snakes),
            List.copyOf(foods),
            (int) ((countdownNanos + 999_999) / 1_000_000),
            paused,
            finished,
            winnerPlayerId,
            finished && winnerPlayerId == null
        );
    }
}
