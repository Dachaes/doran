package com.example.backend.jumptower;

// 점프 방향입니다. 화면 왼쪽을 누르면 LEFT, 오른쪽을 누르면 RIGHT를 보냅니다.
// sign은 가로 속도의 부호(왼쪽 -1, 오른쪽 +1)입니다.
public enum JumpDirection {
    LEFT(-1),
    RIGHT(1);

    private final int sign;

    JumpDirection(int sign) {
        this.sign = sign;
    }

    public int sign() {
        return sign;
    }
}
