package com.example.backend.room.realtime;

import com.example.backend.room.RoomDtos.DirectionRequest;
import com.example.backend.room.RoomDtos.PaddleRequest;
import com.example.backend.room.RoomException;
import com.example.backend.room.RoomService;
import com.example.backend.room.recovery.RecoveryPolicy;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket 연결, 참가자 인증, 메시지 수신을 담당합니다.
 * TextWebSocketHandler를 상속해 연결됨·메시지 도착·연결 종료 시 호출되는 메서드를 구현합니다.
 * 착수 규칙은 RoomService가, 같은 방 참가자에게 상태를 알리는 일은 RoomUpdates가 담당합니다.
 */
@Component
public class RoomSocketHandler extends TextWebSocketHandler {

    private final RoomService rooms;
    private final JsonMapper json;
    private final RecoveryPolicy recovery;
    // 여러 기기의 요청이 동시에 와도 안전하게 조회/제거할 수 있는 연결 ID → 연결 객체 저장소입니다.
    private final ConcurrentHashMap<String, RoomSocketConnection> connections =
        new ConcurrentHashMap<>();
    // 전송 작업마다 가벼운 가상 스레드를 사용해 느린 기기가 다른 기기의 전송을 막지 않게 합니다.
    private final ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();
    // 인증 제한 시간은 별도 예약 작업으로 관리합니다.
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();

    public RoomSocketHandler(RoomService rooms, JsonMapper json, RecoveryPolicy recovery) {
        this.rooms = rooms;
        this.json = json;
        this.recovery = recovery;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) {
        // 브라우저 WebSocket API는 Authorization 헤더를 지정할 수 없어 첫 메시지로 인증합니다.
        // 토큰을 URL에 넣지 않으며, 인증 없이 연결만 유지하는 경우 5초 뒤 종료합니다.
        socket.setTextMessageSizeLimit(2048);
        RoomSocketConnection connection = new RoomSocketConnection(socket, json);
        connections.put(socket.getId(), connection);
        connection.start(writers);
        deadlines.schedule(
            () -> {
                // 시간 초과는 잘못된 토큰(401)과 다릅니다. 408로 보내 클라이언트가 참가 정보를 버리지 않고 재시도하게 합니다.
                if (connection.token() == null) {
                    connection.fail(
                        "AUTH_TIMEOUT",
                        "참가 인증 시간이 초과되었습니다. 다시 연결합니다.",
                        408
                    );
                }
            },
            5,
            TimeUnit.SECONDS
        );
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        // 먼저 연결 객체를 찾고 URL(/ws/games/{게임 종류}/rooms/{방 코드})에서 게임 종류와 방 코드를 읽습니다.
        // split 결과는 ["", "ws", "games", 게임 종류, "rooms", 방 코드]입니다.
        RoomSocketConnection connection = connections.get(socket.getId());
        if (connection == null) {
            return;
        }
        String[] path = socket.getUri().getPath().split("/");
        String code = path[path.length - 1];
        // 모든 메시지가 이 게임 종류를 서비스에 넘깁니다. 서비스는 방의 게임 종류를 처리와 같은 잠금 안에서 확인합니다.
        String gameType = path[3];
        try {
            var body = json.readTree(message.getPayload());
            String type = body.path("type").asString("");
            if (connection.token() == null) {
                if (!"authenticate".equals(type)) {
                    connection.fail("INVALID_SESSION", "먼저 참가 인증이 필요합니다.", 401);
                    return;
                }
                String token = body.path("token").asString("");
                // subscribe는 게임 종류·인증을 확인하고, 방이 바뀔 때 connection.state를 호출하도록 등록합니다.
                // 반환된 Runnable은 나중에 run()을 호출하면 등록을 취소하는 정리 함수입니다.
                // 게임 변경으로 방의 게임 종류가 바뀌면 이 연결에도 바뀐 상태가 먼저 전송되고, 브라우저는 그것을 보고
                // 새 게임 주소로 옮기며 다시 연결합니다. 그 전에 이 연결로 온 메시지는 GAME_TYPE_MISMATCH로 거절되며,
                // 브라우저는 이 오류도 게임 변경으로 처리합니다. 옛 주소의 연결로 다른 게임을 조작할 수는 없습니다.
                Runnable unsubscribe = rooms.subscribe(code, gameType, token, connection::state);
                connection.authenticated(token, unsubscribe);
            } else if ("ping".equals(type)) {
                // 연결 확인 때도 만료/퇴장 여부를 검사합니다. 인증 토큰을 계속 재전송할 필요는 없습니다.
                rooms.state(code, gameType, connection.token());
                connection.heardFromClient();
                connection.pong();
            } else if ("paddle".equals(type)) {
                // 퐁 패들 목표입니다. 입력도 연결이 살아 있다는 신호로 봅니다.
                connection.heardFromClient();
                // 연결마다 초당 처리량을 제한해 한 클라이언트가 서비스 잠금을 독점하지 못하게 합니다.
                if (connection.allowInput(System.nanoTime())) {
                    var targetX = body.path("targetX");
                    var gameNumber = body.path("gameNumber");
                    // 숫자가 아닌 값은 null로 넘깁니다. 서비스가 형식이 잘못된 입력으로 보고 오류 없이 버립니다.
                    rooms.steerPaddle(
                        code,
                        gameType,
                        connection.token(),
                        new PaddleRequest(
                            targetX.isNumber() ? targetX.asDouble() : null,
                            gameNumber.isInt() ? gameNumber.asInt() : null
                        )
                    );
                }
            } else if ("direction".equals(type)) {
                // 뱀 방향 예약입니다. 퐁 패들과 같은 처리량 제한을 적용합니다.
                connection.heardFromClient();
                if (connection.allowInput(System.nanoTime())) {
                    var direction = body.path("direction");
                    var gameNumber = body.path("gameNumber");
                    // 문자열이 아닌 값은 null로 넘깁니다. 서비스가 형식이 잘못된 입력으로 보고 오류 없이 버립니다.
                    rooms.steerSnake(
                        code,
                        gameType,
                        connection.token(),
                        new DirectionRequest(
                            direction.isString() ? direction.asString() : null,
                            gameNumber.isInt() ? gameNumber.asInt() : null
                        )
                    );
                }
            } else {
                connection.fail("INVALID_MESSAGE", "지원하지 않는 실시간 요청입니다.", 400);
            }
        } catch (RoomException exception) {
            connection.fail(exception.code(), exception.getMessage(), exception.status().value());
        } catch (RuntimeException exception) {
            connection.fail("INVALID_MESSAGE", "실시간 요청 형식을 확인해 주세요.", 400);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        RoomSocketConnection connection = connections.remove(socket.getId());
        if (connection != null) {
            connection.dispose();
        }
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable exception)
        throws Exception {
        afterConnectionClosed(socket, CloseStatus.SERVER_ERROR);
        socket.close(CloseStatus.SERVER_ERROR);
    }

    // 케이블 분리/절전처럼 close 이벤트가 오지 않는 단절도 클라이언트의 heartbeat가 멈추면 감지합니다.
    @Scheduled(fixedDelayString = "${room.recovery.check-interval-ms:1000}")
    public void expireSilentConnections() {
        long now = System.nanoTime();
        connections.forEach((id, connection) -> {
            if (
                connection.heartbeatExpired(now, recovery.heartbeatTimeout().toNanos()) &&
                connections.remove(id, connection)
            ) {
                connection.dispose();
                // 느린 소켓의 close 전송이 다른 방의 기한 점검을 지연시키지 않게 별도 작업으로 닫습니다.
                writers.execute(connection::closeSocket);
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        // 서버 종료 직전에 실행됩니다. 연결 구독과 백그라운드 작업을 함께 종료합니다.
        connections.values().forEach(RoomSocketConnection::dispose);
        connections.clear();
        writers.shutdownNow();
        deadlines.shutdownNow();
    }
}
