package com.example.backend.omok;

import com.example.backend.game.TurnBoardMatch;

/** 오목 한 판의 상태를 보관합니다. 순수 규칙 계산은 OmokRules에 위임합니다. */
public final class OmokMatch implements TurnBoardMatch<OmokState> {

    // 새 판은 항상 쌍삼 금지로 시작합니다. 재대결도 새 객체를 만들어 기본값으로 돌아갑니다.
    private OmokState state = OmokRules.initial();

    @Override
    public String currentTurn() {
        return state.currentTurn();
    }

    // 첫 수가 놓였는지 확인합니다. 이후에는 쌍삼 규칙이 확정됩니다.
    public boolean started() {
        return state.moveCount() > 0;
    }

    // 첫 수 전에만 규칙을 바꿉니다. 값이 실제로 바뀌었을 때만 true를 반환해 불필요한 알림을 줄입니다.
    public boolean setAllowDoubleThree(boolean allowDoubleThree) {
        if (state.allowDoubleThree() == allowDoubleThree) {
            return false;
        }
        state = OmokRules.withDoubleThree(state, allowDoubleThree);
        return true;
    }

    // 유효한 착수일 때만 상태를 교체하므로 실패한 요청은 현재 판을 변경하지 않습니다.
    @Override
    public void play(int row, int col) {
        state = OmokRules.play(state, row, col);
    }

    // 기권한 쪽의 상대 색을 승자로 기록하고 판을 끝냅니다.
    @Override
    public void forfeit(String loserPlayerId, String loserColor) {
        state = OmokRules.resign(state, loserColor);
    }

    @Override
    public boolean finished() {
        return "finished".equals(state.status());
    }

    @Override
    public OmokState snapshot() {
        return OmokRules.copy(state);
    }
}
