package com.aisupport.workspace.ticket;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Automatic routing (FR-ASG-1, -3): an unassigned ticket goes to the active agent with the fewest open tickets.
 * Ties are broken round-robin: the tied agent with the next-higher ID after the last pick, wrapping around, so
 * equally loaded agents take turns. Called by the classification step (Phase 6) after a ticket is classified.
 *
 * <p>The round-robin pointer is in memory, which is enough for the single instance; after a restart the
 * rotation simply starts again from the lowest ID.
 */
@Service
public class AssignmentService {

    static final Set<TicketStatus> OPEN_STATUSES = Arrays.stream(TicketStatus.values())
            .filter(TicketStatus::isOpen)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(TicketStatus.class)));

    private final TicketRepository tickets;
    private final UserRepository users;
    private final AuditService auditService;

    private long lastPickedId;

    public AssignmentService(TicketRepository tickets, UserRepository users, AuditService auditService) {
        this.tickets = tickets;
        this.users = users;
        this.auditService = auditService;
    }

    /**
     * Assigns {@code ticket} if it is still unassigned and an active agent exists; audited as a SYSTEM action.
     *
     * @return the chosen agent, or empty if the ticket was already assigned or no agent is available
     */
    @Transactional
    public Optional<User> autoAssign(Ticket ticket) {
        if (ticket.getAssignedTo() != null) {
            return Optional.empty();
        }
        List<AgentLoad> loads = tickets.loadsByRole(UserRole.SUPPORT_AGENT, OPEN_STATUSES);
        return pick(loads).map(choice -> {
            User agent = users.getReferenceById(choice.agentId());
            ticket.setAssignedTo(agent);
            auditService.recordAs(ActorType.SYSTEM, null, AuditAction.TICKET_ASSIGNED, "TICKET", ticket.getId(),
                    Map.of("to", choice.agentId(), "reason", "AUTO_ASSIGNED", "openTickets", choice.openTickets()));
            return agent;
        });
    }

    /** The pure selection rule, separated so it can be unit-tested without a database. */
    synchronized Optional<AgentLoad> pick(List<AgentLoad> loads) {
        if (loads.isEmpty()) {
            return Optional.empty();
        }
        long fewest = loads.stream().mapToLong(AgentLoad::openTickets).min().orElseThrow();
        List<AgentLoad> tied = loads.stream()
                .filter(load -> load.openTickets() == fewest)
                .sorted(Comparator.comparing(AgentLoad::agentId))
                .toList();
        AgentLoad choice = tied.stream()
                .filter(load -> load.agentId() > lastPickedId)
                .findFirst()
                .orElse(tied.getFirst());
        lastPickedId = choice.agentId();
        return Optional.of(choice);
    }
}
