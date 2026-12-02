package com.tipping.participation.dto;

// WaitingQueueRepository.enqueue의 결과 (G1)
public record EnqueueResult(long queueNo, boolean seated, boolean alreadyJoined) {
}
