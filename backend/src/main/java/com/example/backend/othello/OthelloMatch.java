package com.example.backend.othello;

import com.example.backend.game.TurnBoardMatch;

/** 오셀로 한 판의 상태를 보관합니다. 순수 규칙 계산은 OthelloRules에 위임합니다. */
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

    @Override
    public boolean finished() {
        return "finished".equals(state.status());
    }

    @Override
    public OthelloState snapshot() {
        return OthelloRules.copy(state);
    }
}
