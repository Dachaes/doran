package com.example.backend.connectfour;

import com.example.backend.game.TurnBoardMatch;

/** 커넥트 4 한 판의 상태를 보관합니다. 순수 규칙 계산은 ConnectFourRules에 위임합니다. */
public final class ConnectFourMatch implements TurnBoardMatch<ConnectFourState> {

    // 재대결도 새 객체를 만들어 빈 판에서 다시 시작합니다.
    private ConnectFourState state = ConnectFourRules.initial();

    @Override
    public String currentTurn() {
        return state.currentTurn();
    }

    // 플레이어는 열만 고르고, 말이 놓일 행은 서버(ConnectFourRules)가 정합니다.
    @Override
    public boolean columnOnly() {
        return true;
    }

    // 턴제 판 게임 공통 착수 경로입니다. 커넥트 4는 row를 쓰지 않고 열에 말을 떨어뜨립니다.
    @Override
    public void play(int row, int col) {
        drop(col);
    }

    // 유효한 수일 때만 상태를 교체하므로 실패한 요청은 현재 판을 변경하지 않습니다.
    public void drop(int col) {
        state = ConnectFourRules.drop(state, col);
    }

    // 기권한 쪽의 상대 색을 승자로 기록하고 판을 끝냅니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        state = ConnectFourRules.resign(state, loserColor);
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
