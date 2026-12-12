package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.aisupport.workspace.common.error.InvalidStateTransitionException;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import org.junit.jupiter.api.Test;

class TicketTests {

    private static final Instant T1 = Instant.parse("2026-12-08T10:00:00Z");

    private static Ticket ticket() {
        return new Ticket(new Customer("Dana", "dana@example.com"), "Charged twice",
                new User("a@test.local", "hash", "Agent", UserRole.SUPPORT_AGENT));
    }

    @Test
    void resolvingStampsResolvedAtAndReopeningClearsIt() {
        Ticket ticket = ticket();
        ticket.changeStatus(TicketStatus.IN_PROGRESS, T1);
        ticket.changeStatus(TicketStatus.RESOLVED, T1);
        assertThat(ticket.getResolvedAt()).isEqualTo(T1);

        ticket.changeStatus(TicketStatus.IN_PROGRESS, T1.plusSeconds(60));
        assertThat(ticket.getResolvedAt()).isNull();
    }

    @Test
    void closingKeepsTheResolutionTime() {
        Ticket ticket = ticket();
        ticket.changeStatus(TicketStatus.IN_PROGRESS, T1);
        ticket.changeStatus(TicketStatus.RESOLVED, T1);

        ticket.changeStatus(TicketStatus.CLOSED, T1.plusSeconds(60));

        assertThat(ticket.getResolvedAt()).isEqualTo(T1);
    }

    @Test
    void invalidTransitionIsRejectedAndLeavesTheTicketUnchanged() {
        Ticket ticket = ticket();

        assertThatThrownBy(() -> ticket.changeStatus(TicketStatus.CLOSED, T1))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessage("Cannot change status from OPEN to CLOSED");
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.OPEN);
    }

    @Test
    void escalationNeedsAnAllowedStateAndKeepsTheReason() {
        Ticket ticket = ticket();
        ticket.escalate("Customer threatens chargeback");
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ESCALATED);
        assertThat(ticket.getEscalationReason()).isEqualTo("Customer threatens chargeback");

        assertThatThrownBy(() -> ticket.escalate("again")).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void aiClassificationBecomesEffectiveUnlessAnAgentOverrodeIt() {
        Ticket ticket = ticket();
        assertThat(ticket.applyAiClassification(TicketCategory.BILLING, TicketPriority.HIGH,
                new java.math.BigDecimal("0.9"), "r", "classify-v1")).isTrue();
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.BILLING);
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.COMPLETED);

        ticket.overrideClassification(TicketCategory.SHIPPING, TicketPriority.LOW);
        assertThat(ticket.applyAiClassification(TicketCategory.ACCOUNT, TicketPriority.URGENT,
                new java.math.BigDecimal("0.8"), "r2", "classify-v1")).isFalse();
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.SHIPPING);
        assertThat(ticket.getAiCategory()).as("the newest suggestion is stored").isEqualTo(TicketCategory.ACCOUNT);
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.OVERRIDDEN);

        ticket.markClassificationFailed();
        ticket.requestClassification();
        assertThat(ticket.getClassificationStatus()).as("an override survives failures and retries")
                .isEqualTo(ClassificationStatus.OVERRIDDEN);
    }

    @Test
    void failureAndRetryChangeOnlyTheClassificationStatus() {
        Ticket ticket = ticket();
        ticket.markClassificationFailed();
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.FAILED);
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.GENERAL);
        ticket.requestClassification();
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.PENDING);
    }
}
