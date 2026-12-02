package com.example.backend.game.board;

// 판 게임(오셀로·오목·커넥트 4)이 함께 쓰는 [행][열] 좌표입니다.
// 프런트엔드의 Position과 같은 JSON 구조({"row":0,"col":0})로 응답에 담깁니다.
public record Position(int row, int col) {}
