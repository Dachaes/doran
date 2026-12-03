package com.example.backend.othello;

import com.example.backend.game.TurnBoardMatch;

/** 오델로 한 판의 상태를 보관합니다. 순수 규칙 계산은 OthelloRules에 위임합니다. */
public final class OthelloMatch implements TurnBoardMatch<OthelloState> {

    private OthelloState state = OthelloRules.initial();

    @Override
    public String currentTurn() {
        return state.currentTurn();
    }

    // 유효한 착수일 때만 상태를 교체하므로 실패한 요청은 현재 보드를 변경하지 않습니다.
    @Override
    public void play(int row, int col) {
        state = OthelloRules.play(state, row, col);
    }

    // 오델로 상태에는 승자 필드가 없고 정상 종료 승패는 돌 개수로 정합니다.
    // 기권한 판은 판을 그대로 둔 채 종료만 표시하며, 기권한 사람은 방 응답(forfeitPlayerId)으로 알립니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        state = OthelloRules.resign(state);
    }

    @Override
    public boolean finished() {
        return "finished".equals(state.status());
    }

    @Override
    public OthelloState snapshot() {
        return OthelloRules.copy(state);
    }
}
