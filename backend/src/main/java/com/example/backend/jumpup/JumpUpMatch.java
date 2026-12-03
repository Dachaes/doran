package com.example.backend.jumptower;

import com.example.backend.game.GameMatch;
import com.example.backend.jumptower.JumpTowerSimulator.Flight;
import com.example.backend.jumptower.JumpTowerState.Climber;
import com.example.backend.jumptower.JumpTowerState.Jump;
import com.example.backend.jumptower.JumpTowerState.Platform;
import com.example.backend.jumptower.JumpTowerState.Point;
import com.example.backend.jumptower.JumpTowerState.World;
import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * 점프 타워 한 판의 상태와 규칙입니다. 두 사람이 캐릭터 하나를 번갈아 조작해 위쪽 발판으로 올라갑니다.
 *
 * <ul>
 *   <li>입력은 방향과 누른 시간뿐입니다. 궤적·벽 반사·안착·가시·추락은 JumpTowerSimulator가 계산합니다.</li>
 *   <li>다음 발판에 안착하면 높이 단계가 1 오르고, 아래 발판이 사라지고, 새 다음 발판이 생기고, 차례가 넘어갑니다.</li>
 *   <li>같은 발판에 다시 내려앉으면(위치 조정용 짧은 점프) 차례가 그대로입니다.</li>
 *   <li>자기 차례에 가시에 닿거나 떨어지면 그 사람이 지고 상대가 이깁니다. 목표 높이는 없습니다.</li>
 * </ul>
 *
 * 발판 배치는 판마다 뽑는 난수 시드(seed)로 만듭니다. 같은 시드와 같은 입력이면 같은 판이 재현됩니다.
 */
public final class JumpTowerMatch implements GameMatch<JumpTowerState> {

    // 화면에 보내는 고정 크기입니다. 상수에서 만들며 판마다 바뀌지 않습니다.
    private static final World WORLD = new World(
        JumpTowerPhysics.WORLD_WIDTH,
        JumpTowerPhysics.VIEW_HEIGHT,
        JumpTowerPhysics.CAMERA_BELOW,
        JumpTowerPhysics.PLAYER_WIDTH,
        JumpTowerPhysics.PLAYER_HEIGHT,
        JumpTowerPhysics.PLATFORM_THICKNESS,
        JumpTowerPhysics.SPIKE_HEIGHT,
        JumpTowerPhysics.MAX_CHARGE_MILLIS
    );

    // [1P, 2P] 순서입니다. 1P가 먼저 뜁니다.
    private final List<String> playerIds;
    private final long seed;
    // 발판 생성에만 쓰는 난수입니다. 시드에서 만들어 같은 시드면 같은 순서의 난수가 나옵니다.
    private final RandomGenerator random;
    private Platform current;
    private Platform next;
    private Point player;
    private int height;
    private final int[] landings = new int[2];
    // 지금 뛸 차례인 참가자의 순번(0 = 1P, 1 = 2P)입니다.
    private int turn;
    private int jumpCount;
    private Jump lastJump;
    // 마지막 점프의 재생(궤적 + 안착 연출)이 끝나는 서버 시각입니다. 그 전에 온 입력은 받지 않습니다.
    private Instant busyUntil;
    // 끝난 판의 승자 순번입니다. 진행 중이면 -1입니다.
    private int winner = -1;
    private String endReason;

    // 서버의 게임 난수에서 이 판의 시드를 뽑습니다. 첫 판과 재대결 모두 이 생성자를 거칩니다.
    public JumpTowerMatch(List<String> playerIds, RandomGenerator random) {
        this(playerIds, random.nextLong());
    }

    // 시드를 직접 정해 같은 판을 재현합니다. 테스트와 문제 재현에 씁니다.
    public JumpTowerMatch(List<String> playerIds, long seed) {
        this(playerIds, seed, JumpTowerCourse.start(), null);
    }

    // 테스트가 원하는 발판 배치(예: 가시가 있는 다음 발판)에서 시작하기 위한 생성자입니다.
    // next가 null이면 시드로 다음 발판을 만듭니다. 플레이어는 current 가운데에 섭니다.
    JumpTowerMatch(List<String> playerIds, long seed, Platform current, Platform next) {
        if (playerIds.size() != 2) {
            throw new IllegalArgumentException("점프 타워는 두 사람이 함께합니다.");
        }
        this.playerIds = List.copyOf(playerIds);
        this.seed = seed;
        this.random = new SplittableRandom(seed);
        this.current = current;
        this.player = new Point(current.left() + current.width() / 2, current.top());
        this.next = next != null ? next : JumpTowerCourse.next(random, current, player, height);
    }

    // 재대결은 직전 판의 2P가 1P가 되어 먼저 뜁니다. 시드도 새로 뽑아 다른 발판으로 시작합니다.
    public JumpTowerMatch rematch(RandomGenerator random) {
        return new JumpTowerMatch(List.of(playerIds.get(1), playerIds.get(0)), random);
    }

    public long seed() {
        return seed;
    }

    // 지금 뛸 차례인 참가자입니다. 끝난 판은 null입니다.
    public String currentPlayerId() {
        return finished() ? null : playerIds.get(turn);
    }

    // 마지막 점프를 아직 재생하는 중인지입니다. 이때 들어온 입력은 받지 않습니다.
    public boolean jumping(Instant now) {
        return busyUntil != null && now.isBefore(busyUntil);
    }

    /**
     * 현재 차례인 참가자의 점프 한 번을 처리합니다. chargeMillis는 0~MAX_CHARGE_MILLIS로 보정합니다.
     * 차례·재생 중 여부는 RoomService가 먼저 검사해 오류 코드로 알리며, 여기서는 규칙이 깨지지 않도록 한 번 더 막습니다.
     */
    public void jump(String playerId, JumpDirection direction, double chargeMillis, Instant now) {
        if (finished()) {
            throw new IllegalStateException("이미 끝난 판입니다.");
        }
        if (!playerIds.get(turn).equals(playerId)) {
            throw new IllegalStateException("상대방의 차례입니다.");
        }
        if (jumping(now)) {
            throw new IllegalStateException("점프가 끝난 뒤 다시 뛰어 주세요.");
        }
        double charge = JumpTowerPhysics.clampCharge(chargeMillis);
        double power = charge / JumpTowerPhysics.MAX_CHARGE_MILLIS;
        int jumper = turn;
        List<Platform> before = List.of(current, next);
        Flight flight = JumpTowerSimulator.fly(
            player,
            direction,
            power,
            before,
            JumpTowerCourse.cameraBottom(current)
        );
        player = flight.end();

        String outcome;
        long settleMillis = 0;
        boolean spikesBegan = false;
        boolean narrowed = false;
        switch (flight.outcome()) {
            case LANDED -> {
                if (flight.landedOn().level() == next.level()) {
                    // 안착 성공: 높이 단계 +1 → (화면에서 카메라 이동) → 아래 발판 제거·새 발판 생성 → 차례 넘김
                    height++;
                    landings[jumper]++;
                    current = next;
                    next = JumpTowerCourse.next(random, current, player, height);
                    turn = 1 - turn;
                    outcome = "next";
                    settleMillis = JumpTowerPhysics.SETTLE_MILLIS;
                    spikesBegan = height == JumpTowerPhysics.SPIKE_START_STAGE;
                    narrowed =
                        JumpTowerCourse.widthAt(height) < JumpTowerCourse.widthAt(height - 1);
                } else {
                    // 같은 발판에 다시 내려앉았습니다. 위치만 바뀌고 차례는 그대로입니다.
                    outcome = "same";
                }
            }
            case SPIKE -> {
                outcome = "spike";
                lose(jumper, "spike");
            }
            case FELL -> {
                outcome = "fall";
                lose(jumper, "fall");
            }
            default -> throw new IllegalStateException("알 수 없는 점프 결과입니다.");
        }
        jumpCount++;
        lastJump = new Jump(
            jumpCount,
            playerIds.get(jumper),
            direction,
            charge,
            power,
            outcome,
            flight.frames(),
            JumpTowerPhysics.FRAME_MILLIS,
            flight.durationMillis(),
            settleMillis,
            before,
            spikesBegan,
            narrowed
        );
        busyUntil = now.plusMillis(flight.durationMillis() + settleMillis);
    }

    // 지금 뛴 사람(loser)이 지고 상대가 이깁니다.
    private void lose(int loser, String reason) {
        winner = 1 - loser;
        endReason = reason;
    }

    // 기권한 사람이 지고 상대가 이깁니다. 자기 차례가 아니어도 기권할 수 있습니다.
    // 점프 타워는 참가자 ID로 기권한 사람을 찾으므로 돌 색(loserColor)은 쓰지 않습니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        int loser = playerIds.indexOf(loserPlayerId);
        if (loser < 0) {
            throw new IllegalArgumentException("이 판의 참가자가 아닙니다.");
        }
        lose(loser, "forfeit");
        busyUntil = null;
    }

    @Override
    public boolean finished() {
        return winner >= 0;
    }

    @Override
    public JumpTowerState snapshot() {
        return new JumpTowerState(
            WORLD,
            player,
            List.of(current, next),
            height,
            List.of(
                new Climber(playerIds.get(0), landings[0]),
                new Climber(playerIds.get(1), landings[1])
            ),
            currentPlayerId(),
            jumpCount,
            lastJump,
            JumpTowerCourse.spikesAt(height),
            finished(),
            finished() ? playerIds.get(winner) : null,
            endReason
        );
    }
}
