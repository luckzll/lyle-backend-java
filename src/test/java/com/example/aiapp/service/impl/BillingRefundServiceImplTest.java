package com.example.aiapp.service.impl;

import com.example.aiapp.billing.BillingMetrics;
import com.example.aiapp.billing.BillingProperties;
import com.example.aiapp.billing.payment.PaymentGateway;
import com.example.aiapp.billing.payment.PaymentGatewayRegistry;
import com.example.aiapp.mapper.RefundOrderMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BillingRefundServiceImplTest {
    private final RefundOrderMapper mapper = mock(RefundOrderMapper.class);
    private final PaymentGateway gateway = mock(PaymentGateway.class);
    private final PaymentGatewayRegistry registry = mock(PaymentGatewayRegistry.class);
    private final BillingRefundServiceImpl service = new BillingRefundServiceImpl(
            mapper, new ObjectMapper(), mock(BillingProperties.class), registry, mock(BillingMetrics.class));

    BillingRefundServiceImplTest() {
        when(mapper.selectPaymentByPaymentNo("P")).thenReturn(Map.of("provider", "ALIPAY", "amount_minor", 100L));
        when(registry.requireForStoredProvider("ALIPAY")).thenReturn(gateway);
        when(mapper.markRefundFailed(eq(2L), any())).thenReturn(1);
        when(mapper.restoreOrderAfterRefundFailure(eq(1L), any())).thenReturn(1);
        when(mapper.selectRefundByRefundNo("R", true)).thenReturn(refund("PROCESSING"));
    }

    private Map<String, Object> refund(String status) {
        return Map.of("id", 2L, "order_id", 1L, "payment_no", "P", "status", status,
                "currency", "CNY", "amount_minor", 100L, "reason_code", "OTHER");
    }

    @Test
    void restoresOrderOnConfirmedFailureDuringPolling() {
        when(gateway.queryRefund("P", "R")).thenReturn(new PaymentGateway.RefundResult("FAILED", null));
        service.refreshPendingRefund("R");
        verify(mapper).restoreOrderAfterRefundFailure(eq(1L), any());
    }

    @Test
    void restoresOrderOnImmediateFailureAfterApproval() {
        when(mapper.selectRefundByRefundNo("R", true)).thenReturn(refund("REVIEW_REQUIRED"))
                .thenReturn(refund("PROCESSING"));
        when(mapper.selectRefundByRefundNo("R", false)).thenReturn(refund("FAILED"));
        when(gateway.createRefund(any())).thenReturn(new PaymentGateway.RefundResult("FAILED", null));
        service.approveRefund("R");
        verify(mapper).restoreOrderAfterRefundFailure(eq(1L), any());
    }

    @Test
    void keepsUnknownResultsInProcessing() {
        when(gateway.queryRefund("P", "R")).thenReturn(new PaymentGateway.RefundResult("UNKNOWN", null));
        service.refreshPendingRefund("R");
        verify(mapper).touchRefund(eq(2L), any());
        verify(mapper, never()).restoreOrderAfterRefundFailure(anyLong(), any());
    }
}
