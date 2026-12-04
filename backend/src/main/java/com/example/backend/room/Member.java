package com.example.backend.room;

import com.example.backend.room.RoomDtos.Player;

// 인증 토큰을 포함하는 서버 내부 참가자 모델입니다. 이 레코드를 그대로 응답으로 보내지 않습니다.
// 응답에는 토큰을 뺀 공개 정보(Player)만 담습니다(RoomPublisher.view).
record Member(Player player, String token) {}
