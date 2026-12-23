package com.css.agent.action.payload;

public record BillMarkPaidPayload(Long billId, String paidDate, boolean paidDateDefaulted) {
}
