package io.blocktics.notifications.domain;

public enum EmailDeliveryStatus {
    NOT_REQUESTED,
    SENT,
    SKIPPED_BY_PREFERENCE,
    FAILED
}
