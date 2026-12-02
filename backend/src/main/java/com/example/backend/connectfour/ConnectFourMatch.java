package com.example.backend.connectfour;

import com.example.backend.game.GameMatch;

/** 커넥트 4 한 판의 상태를 보관합니다. 순수 규칙 계산은 ConnectFourRules에 위임합니다. */
public final class ConnectFourMatch implements GameMatch<ConnectFourState> {

    // 재대결도 새 객체를 만들어 빈 판에서 다시 시작합니다.
    private ConnectFourState state = ConnectFourRules.initial();

    public String currentTurn() {
        return state.currentTurn();
    }

    // 유효한 수일 때만 상태를 교체하므로 실패한 요청은 현재 판을 변경하지 않습니다.
    public void drop(int col) {
        state = ConnectFourRules.drop(state, col);
    }

    @Override
    public boolean finished() {
        return "finished".equals(state.status());
    }

    @Override
    public ConnectFourState snapshot() {
        return ConnectFourRules.copy(state);
    }
}
