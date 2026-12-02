package com.tipping.push.dto;

// SSE로 보내는 상태 변화 한 건. type은 SSE 이벤트 이름이다: notification / participation / groupbuy.
// accountId가 있으면 그 계정에게만, 없으면 연결된 모두에게 보낸다. 이벤트는 "다시 조회하라"는 신호이기도 하다.
public record StatusEvent(String type, Long groupBuyId, Long accountId, Object payload) {
}
