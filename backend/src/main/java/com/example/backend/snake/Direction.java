package com.example.backend.snake;

// 뱀이 한 칸 전진할 방향입니다. 화면 좌표와 같이 x는 오른쪽, y는 아래쪽으로 커집니다.
// JSON에는 이름(UP, DOWN, LEFT, RIGHT)으로 주고받습니다.
public enum Direction {
    UP(0, -1),
    DOWN(0, 1),
    LEFT(-1, 0),
    RIGHT(1, 0);

    private final int dx;
    private final int dy;

    Direction(int dx, int dy) {
        this.dx = dx;
        this.dy = dy;
    }

    public int dx() {
        return dx;
    }

    public int dy() {
        return dy;
    }

    // 정반대 방향인지 확인합니다. 바로 뒤로 돌면 자기 목에 부딪히므로 이런 입력은 무시합니다.
    public boolean isOpposite(Direction other) {
        return dx + other.dx == 0 && dy + other.dy == 0;
    }
}
