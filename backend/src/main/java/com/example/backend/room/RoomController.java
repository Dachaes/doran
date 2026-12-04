package com.example.backend.room;

import com.example.backend.config.ClientIpResolver;
import com.example.backend.room.RoomDtos.Admission;
import com.example.backend.room.RoomDtos.CardRequest;
import com.example.backend.room.RoomDtos.CreateRequest;
import com.example.backend.room.RoomDtos.DirectionRequest;
import com.example.backend.room.RoomDtos.DropRequest;
import com.example.backend.room.RoomDtos.ForfeitRequest;
import com.example.backend.room.RoomDtos.GameChangeConfirmRequest;
import com.example.backend.room.RoomDtos.GameChangeRequest;
import com.example.backend.room.RoomDtos.HitRequest;
import com.example.backend.room.RoomDtos.JumpRequest;
import com.example.backend.room.RoomDtos.MoveRequest;
import com.example.backend.room.RoomDtos.NicknameRequest;
import com.example.backend.room.RoomDtos.OmokOptionsRequest;
import com.example.backend.room.RoomDtos.PaddleRequest;
import com.example.backend.room.RoomDtos.Preview;
import com.example.backend.room.RoomDtos.ReadyRequest;
import com.example.backend.room.RoomDtos.RematchDeclineRequest;
import com.example.backend.room.RoomDtos.RematchRequest;
import com.example.backend.room.RoomDtos.RingRequest;
import com.example.backend.room.RoomDtos.RoomView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 컨트롤러는 브라우저 요청의 입구입니다. URL, JSON 본문, 인증 헤더를 읽어 RoomService에 전달합니다.
// @RestController는 반환한 값을 JSON 응답으로 바꾸게 합니다. 실제 게임 규칙은 서비스가 판단합니다.
// @RequestMapping은 이 클래스의 모든 API 주소 앞에 공통으로 붙는 경로입니다.
@RestController
@RequestMapping("/api/games/{gameType}/rooms")
public class RoomController {

    private final RoomService rooms;
    private final ClientIpResolver clientIp;

    // 생성자 주입: Spring이 관리하는 RoomService를 받아 모든 요청에서 같은 저장소를 사용합니다.
    public RoomController(RoomService rooms, ClientIpResolver clientIp) {
        this.rooms = rooms;
        this.clientIp = clientIp;
    }

    // 컨트롤러 요청 처리 전에 캐시 금지 헤더를 설정해 참가 정보와 보드가 캐시에 남지 않게 합니다.
    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    // 주소의 게임 이름이 지원하는 게임인지 먼저 확인합니다. 모르는 이름이면 본문·인증보다 먼저 INVALID_GAME(400)입니다.
    // @ModelAttribute가 붙은 메서드는 각 API 본문보다 먼저 실행됩니다.
    // 방의 게임 종류가 주소와 같은지는 여기서 보지 않고, 각 서비스 메서드가 실제 처리와 같은 잠금 안에서 확인합니다.
    // 따로 확인하면 확인과 처리 사이에 다른 요청이 게임을 바꿔 지난 게임 주소의 요청이 새 게임에 적용될 수 있기 때문입니다.
    // 예: 오델로 주소로 두더지 방에 접근하면 서비스가 GAME_TYPE_MISMATCH(404)로 거절합니다.
    @ModelAttribute
    public void checkGame(@PathVariable String gameType) {
        RoomService.requireKnownGame(gameType);
    }

    // JSON 본문의 nickname으로 방을 만들고, 새 리소스를 생성했다는 201 상태를 반환합니다.
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Admission create(
        @RequestBody CreateRequest request,
        @PathVariable String gameType,
        HttpServletRequest httpRequest
    ) {
        // 본문에 게임 종류를 함께 보냈다면 주소와 같아야 합니다. 클라이언트의 주소 조립 실수를 잡아냅니다.
        if (request.gameType() != null && !gameType.equals(request.gameType())) {
            throw new RoomException(
                HttpStatus.BAD_REQUEST,
                "GAME_TYPE_MISMATCH",
                "선택한 게임과 방의 게임 종류가 다릅니다."
            );
        }
        // 방을 만든 사용자의 IP를 함께 넘겨 IP별 열린 방 개수를 서비스가 제한하게 합니다.
        return rooms.create(request.nickname(), gameType, clientIp.resolve(httpRequest));
    }

    // PathVariable은 URL의 {code} 부분을 메서드 인자로 연결합니다. 입장 전 공개 조회입니다.
    @GetMapping("/{code}")
    public Preview preview(@PathVariable String code, @PathVariable String gameType) {
        return rooms.preview(code, gameType);
    }

    // 해당 방의 두 번째 참가자를 등록하고 본인만 사용할 토큰을 발급합니다.
    @PostMapping("/{code}/players")
    @ResponseStatus(HttpStatus.CREATED)
    public Admission join(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestBody NicknameRequest request
    ) {
        return rooms.join(code, gameType, request.nickname());
    }

    // 대기실에서 방장이 아닌 참가자가 준비/준비 취소를 합니다. 누구의 요청인지는 토큰으로 서버가 결정합니다.
    @PutMapping("/{code}/ready")
    public RoomView ready(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody ReadyRequest request
    ) {
        return rooms.ready(code, gameType, bearer(authorization), request);
    }

    // 방장이 대기실에서 게임을 시작합니다. 다른 참가자가 모두 준비했는지는 서비스가 검사합니다.
    @PostMapping("/{code}/start")
    public RoomView start(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        return rooms.start(code, gameType, bearer(authorization));
    }

    // 참가 후 상태 조회입니다. 헤더가 빠져도 서비스가 일관된 인증 오류 응답을 만들도록 허용합니다.
    @GetMapping("/{code}/state")
    public RoomView state(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        return rooms.state(code, gameType, bearer(authorization));
    }

    // 오델로·오목·커넥트 4의 착수입니다. 커넥트 4는 열(col)만 보냅니다. 인증 토큰과 착수 좌표/버전을 전달합니다. 토큰으로 누구의 요청인지 서버가 결정합니다.
    @PostMapping("/{code}/moves")
    public RoomView move(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody MoveRequest request
    ) {
        return rooms.move(code, gameType, bearer(authorization), request);
    }

    // 두더지 ID를 검증해 먼저 잡은 참가자에게만 점수를 줍니다.
    @PostMapping("/{code}/hits")
    public RoomView hit(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody HitRequest request
    ) {
        return rooms.hit(code, gameType, bearer(authorization), request);
    }

    // 서버 시계로 첫 입력을 기록하므로 요청에는 현재 판 번호만 필요합니다.
    @PostMapping("/{code}/rings")
    public RoomView ring(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody RingRequest request
    ) {
        return rooms.ring(code, gameType, bearer(authorization), request);
    }

    // 목표 좌표만 받고 실제 이동 거리와 충돌은 서버 경기 모델이 계산합니다.
    @PutMapping("/{code}/paddle")
    public RoomView paddle(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody PaddleRequest request
    ) {
        return rooms.paddle(code, gameType, bearer(authorization), request);
    }

    // 뱀이 꺾을 방향만 받고 실제 전진과 충돌은 서버 경기 모델이 계산합니다.
    @PutMapping("/{code}/direction")
    public RoomView direction(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DirectionRequest request
    ) {
        return rooms.direction(code, gameType, bearer(authorization), request);
    }

    @PostMapping("/{code}/cards")
    public RoomView selectCard(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody CardRequest request
    ) {
        return rooms.selectCard(code, gameType, bearer(authorization), request);
    }

    // 점프 업의 점프입니다. 방향과 누른 시간만 받고, 궤적·안착·승패는 서버 시뮬레이션이 정합니다.
    @PostMapping("/{code}/jumps")
    public RoomView jump(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody JumpRequest request
    ) {
        return rooms.jump(code, gameType, bearer(authorization), request);
    }

    // 스택 타워의 떨어뜨리기입니다. 위치는 서버가 시각으로 계산하므로 요청에는 판 번호와 본 횟수만 있습니다.
    @PostMapping("/{code}/drops")
    public RoomView drop(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DropRequest request
    ) {
        return rooms.drop(code, gameType, bearer(authorization), request);
    }

    // 오목의 첫 수 전 쌍삼 허용 여부를 정합니다. 권한·시점 검사는 서비스가 담당합니다.
    @PutMapping("/{code}/omok-options")
    public RoomView omokOptions(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody OmokOptionsRequest request
    ) {
        return rooms.omokOptions(code, gameType, bearer(authorization), request);
    }

    // 진행 중인 판을 기권합니다. 기권하는 사람은 토큰으로 정하며, 결과는 다른 종료와 같이 방 상태로 알립니다.
    @PostMapping("/{code}/forfeit")
    public RoomView forfeit(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody ForfeitRequest request
    ) {
        return rooms.forfeit(code, gameType, bearer(authorization), request);
    }

    // 본인의 재대결 동의를 설정/취소합니다. 클라이언트가 다른 참가자의 ID를 지정할 수 없습니다.
    @PutMapping("/{code}/rematch")
    public RoomView rematch(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody RematchRequest request
    ) {
        return rooms.rematch(code, gameType, bearer(authorization), request);
    }

    // 상대의 재대결 요청을 거절합니다. 누구의 요청을 지울지는 토큰으로 서버가 정합니다.
    @PostMapping("/{code}/rematch/decline")
    public RoomView declineRematch(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody RematchDeclineRequest request
    ) {
        return rooms.declineRematch(code, gameType, bearer(authorization), request);
    }

    // 끝난 판에서 다음 게임을 고르는 주도권을 잡거나 놓습니다. 먼저 처리된 한 사람만 잡을 수 있습니다.
    @PutMapping("/{code}/game-change")
    public RoomView gameChange(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody GameChangeRequest request
    ) {
        return rooms.gameChange(code, gameType, bearer(authorization), request);
    }

    // 고른 게임으로 방을 바꿉니다. 주소의 {gameType}은 바꾸기 전 게임이고, 응답의 gameType은 바뀐 게임입니다.
    @PostMapping("/{code}/game-change/confirm")
    public RoomView confirmGameChange(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody GameChangeConfirmRequest request
    ) {
        return rooms.confirmGameChange(code, gameType, bearer(authorization), request);
    }

    // 명시적 퇴장 요청입니다. 성공 시 반환할 데이터가 없으므로 204를 사용합니다.
    @DeleteMapping("/{code}/players/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(
        @PathVariable String code,
        @PathVariable String gameType,
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        rooms.leave(code, gameType, bearer(authorization));
    }

    // 'Bearer 실제토큰' 헤더에서 토큰 부분만 꺼냅니다. 없거나 형식이 다르면 인증 실패로 이어집니다.
    private String bearer(String authorization) {
        // substring(7)은 'Bearer ' 일곱 글자를 제외합니다. null은 서비스에서 인증 오류로 처리합니다.
        return authorization != null && authorization.startsWith("Bearer ")
            ? authorization.substring(7)
            : null;
    }
}
