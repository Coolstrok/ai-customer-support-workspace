package com.aisupport.workspace.ticket;

import static com.aisupport.workspace.ticket.TicketStatus.CLOSED;
import static com.aisupport.workspace.ticket.TicketStatus.ESCALATED;
import static com.aisupport.workspace.ticket.TicketStatus.IN_PROGRESS;
import static com.aisupport.workspace.ticket.TicketStatus.OPEN;
import static com.aisupport.workspace.ticket.TicketStatus.RESOLVED;
import static com.aisupport.workspace.ticket.TicketStatus.WAITING_ON_CUSTOMER;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Every one of the 36 (from, to) pairs against the diagram in ARCHITECTURE.md §7.1, written out by hand. */
class TicketStatusTests {

    private static final Set<String> ALLOWED = Set.of(
            "OPEN->IN_PROGRESS", "OPEN->ESCALATED", "OPEN->WAITING_ON_CUSTOMER",
            "IN_PROGRESS->WAITING_ON_CUSTOMER", "IN_PROGRESS->ESCALATED", "IN_PROGRESS->RESOLVED",
            "WAITING_ON_CUSTOMER->WAITING_ON_CUSTOMER", "WAITING_ON_CUSTOMER->IN_PROGRESS",
            "WAITING_ON_CUSTOMER->RESOLVED",
            "ESCALATED->WAITING_ON_CUSTOMER", "ESCALATED->IN_PROGRESS", "ESCALATED->RESOLVED",
            "RESOLVED->CLOSED", "RESOLVED->IN_PROGRESS");

    static Stream<Arguments> everyPair() {
        return Arrays.stream(TicketStatus.values()).flatMap(from -> Arrays.stream(TicketStatus.values())
                .map(to -> Arguments.of(from, to, ALLOWED.contains(from + "->" + to))));
    }

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @MethodSource("everyPair")
    void transitionMatchesTheDiagram(TicketStatus from, TicketStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }

    @Test
    void closedIsFinalAndOpenCountsMatchWorkload() {
        assertThat(CLOSED.allowedTargets()).isEmpty();
        assertThat(Stream.of(OPEN, IN_PROGRESS, WAITING_ON_CUSTOMER, ESCALATED)).allMatch(TicketStatus::isOpen);
        assertThat(Stream.of(RESOLVED, CLOSED)).noneMatch(TicketStatus::isOpen);
    }
}
