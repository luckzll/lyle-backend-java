package com.example.aiapp.usage;

import com.example.aiapp.billing.BillingService;

/** Own both reservations for a single upstream request, including preparation and cancellation. */
public final class AiTurnReservation implements AutoCloseable {
    private final UsageService usage;
    private final BillingService billing;
    private final UsageService.Reservation reservation;
    private final String commercialId;
    private boolean completed;

    public AiTurnReservation(UsageService usage, BillingService billing,
                             long userId, String conversationId, String turnId) {
        this.usage = usage;
        this.billing = billing;
        reservation = usage == null ? null : usage.reserve(userId, conversationId, turnId);
        try {
            commercialId = billing == null ? null : billing.reserveCommercial(userId, turnId);
        } catch (RuntimeException failure) {
            try {
                releaseUsage();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    public UsageService.Reservation usageReservation() {
        return reservation;
    }

    public void markCompleted() {
        completed = true;
    }

    private void releaseUsage() {
        if (reservation != null) usage.releaseReservation(reservation.reservationId());
    }

    @Override
    public void close() {
        try {
            releaseUsage();
        } finally {
            if (commercialId != null) {
                // Successful calls may still be in the Python outbox; failures release immediately.
                if (completed) billing.completeCommercialReservation(commercialId);
                else billing.releaseCommercialReservation(commercialId);
            }
        }
    }
}
