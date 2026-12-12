package com.aisupport.workspace.ticket;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.error.ConflictException;
import com.aisupport.workspace.common.error.ForbiddenException;
import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.common.paging.SortAllowlist;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerService;
import com.aisupport.workspace.security.AuthenticatedUser;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tickets and their threads (FR-TKT-1..9). Every method that takes a ticket ID checks
 * {@link TicketAccessPolicy} first, so an inaccessible ticket is a 404.
 *
 * <p>Rules enforced here:
 * <ul>
 *   <li>Status changes follow {@link TicketStatus}. Manually only {@code IN_PROGRESS}, {@code RESOLVED} and
 *       {@code CLOSED} can be set: {@code ESCALATED} needs a reason ({@link #escalate}) and
 *       {@code WAITING_ON_CUSTOMER} is set by approving a reply (Phase 7). Only admins move a ticket out of
 *       {@code ESCALATED}.</li>
 *   <li>Changes carry the client's {@code version}; a stale one is a 409 (FR-TKT-8).</li>
 *   <li>Agents may only assign tickets to themselves or release their own (FR-TKT-6); admins assign to any
 *       active user.</li>
 *   <li>A CUSTOMER message on a {@code WAITING_ON_CUSTOMER} ticket moves it back to {@code IN_PROGRESS}.</li>
 * </ul>
 * Changes are flushed before the response is built, so the returned {@code version} is the new one.
 */
@Service
@Transactional
public class TicketService {

    static final SortAllowlist SORTS = SortAllowlist.of(Sort.by(Sort.Direction.DESC, "createdAt"),
            "createdAt", "updatedAt", "subject");

    private static final String ENTITY = "TICKET";

    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final CustomerService customerService;
    private final UserRepository users;
    private final TicketAccessPolicy accessPolicy;
    private final AuditService auditService;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public TicketService(TicketRepository tickets, TicketMessageRepository messages, CustomerService customerService,
                         UserRepository users, TicketAccessPolicy accessPolicy, AuditService auditService,
                         Clock clock, ApplicationEventPublisher events) {
        this.tickets = tickets;
        this.messages = messages;
        this.customerService = customerService;
        this.users = users;
        this.accessPolicy = accessPolicy;
        this.auditService = auditService;
        this.clock = clock;
        this.events = events;
    }

    // ---- create and read ----

    /** FR-TKT-1: the ticket starts OPEN, GENERAL/MEDIUM, classification PENDING, with the customer's message. */
    public TicketResponse create(TicketRequests.Create request, AuthenticatedUser caller) {
        Customer customer = customerService.find(request.customerId());
        Ticket ticket = tickets.save(new Ticket(customer, request.subject().strip(),
                users.getReferenceById(caller.id())));
        messages.save(TicketMessage.fromCustomer(ticket, request.message().strip()));
        auditService.record(AuditAction.TICKET_CREATED, ENTITY, ticket.getId(),
                Map.of("customerId", customer.getId(), "subject", ticket.getSubject()));
        tickets.flush();
        events.publishEvent(new ClassificationRequestedEvent(ticket.getId()));  // runs after the commit (FR-CLS-1)
        return TicketResponse.from(ticket);
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> list(TicketFilter filter, Pageable pageable, AuthenticatedUser caller) {
        Specification<Ticket> spec = Specification.allOf(List.of(
                TicketSpecifications.accessibleBy(caller),
                TicketSpecifications.hasStatus(filter.status()),
                TicketSpecifications.hasPriority(filter.priority()),
                TicketSpecifications.hasCategory(filter.category()),
                TicketSpecifications.assignee(AssigneeFilter.parse(filter.assignee(), caller)),
                TicketSpecifications.forCustomer(filter.customerId()),
                TicketSpecifications.matches(filter.q())));
        return PageResponse.from(tickets.findAll(spec, SORTS.sanitize(pageable)), TicketResponse::from);
    }

    /** FR-CUS-4: the customer's tickets that the caller may see. 404 if the customer does not exist. */
    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> listForCustomer(Long customerId, Pageable pageable, AuthenticatedUser caller) {
        customerService.find(customerId);
        return list(TicketFilter.forCustomer(customerId), pageable, caller);
    }

    @Transactional(readOnly = true)
    public TicketResponse get(Long id, AuthenticatedUser caller) {
        return TicketResponse.from(accessible(id, caller));
    }

    // ---- changes ----

    public TicketResponse changeStatus(Long id, TicketRequests.ChangeStatus request, AuthenticatedUser caller) {
        TicketStatus target = request.status();
        if (target == TicketStatus.ESCALATED) {
            throw new InvalidRequestParameterException("status", "Use the escalate action, which records a reason");
        }
        if (target == TicketStatus.WAITING_ON_CUSTOMER) {
            throw new InvalidRequestParameterException("status", "WAITING_ON_CUSTOMER is set by approving a reply");
        }
        Ticket ticket = accessible(id, caller);
        requireVersion(ticket, request.version());
        if (ticket.getStatus() == TicketStatus.ESCALATED && !caller.isAdmin()) {
            throw new ForbiddenException("Only admins can move a ticket out of ESCALATED");
        }
        TicketStatus from = ticket.getStatus();
        ticket.changeStatus(target, clock.instant());
        auditService.record(AuditAction.TICKET_STATUS_CHANGED, ENTITY, id,
                Map.of("from", from.name(), "to", target.name()));
        return saved(ticket);
    }

    public TicketResponse assign(Long id, TicketRequests.Assign request, AuthenticatedUser caller) {
        Ticket ticket = accessible(id, caller);
        requireVersion(ticket, request.version());
        User current = ticket.getAssignedTo();
        Long currentId = current == null ? null : current.getId();
        if (!caller.isAdmin()) {
            boolean takesIt = Objects.equals(request.assigneeId(), caller.id());
            boolean releasesOwn = request.assigneeId() == null && Objects.equals(currentId, caller.id());
            if (!takesIt && !releasesOwn) {
                throw new ForbiddenException("Agents can only assign tickets to themselves");
            }
        }
        if (Objects.equals(request.assigneeId(), currentId)) {
            return TicketResponse.from(ticket);
        }
        User assignee = request.assigneeId() == null ? null : users.findById(request.assigneeId())
                .filter(User::isActive)
                .orElseThrow(() -> new InvalidRequestParameterException("assigneeId", "must be an active user"));
        ticket.setAssignedTo(assignee);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", currentId);
        details.put("to", request.assigneeId());
        auditService.record(AuditAction.TICKET_ASSIGNED, ENTITY, id, details);
        return saved(ticket);
    }

    /** FR-CLS-3: the agent's category and priority win from now on; the AI suggestion stays for evaluation. */
    public TicketResponse overrideClassification(Long id, TicketRequests.OverrideClassification request,
                                                 AuthenticatedUser caller) {
        Ticket ticket = accessible(id, caller);
        requireVersion(ticket, request.version());
        Map<String, Object> details = Map.of(
                "from", Map.of("category", ticket.getCategory().name(), "priority", ticket.getPriority().name()),
                "to", Map.of("category", request.category().name(), "priority", request.priority().name()));
        ticket.overrideClassification(request.category(), request.priority());
        auditService.record(AuditAction.TICKET_CLASSIFICATION_OVERRIDDEN, ENTITY, id, details);
        return saved(ticket);
    }

    /** FR-CLS-4: queues another classification run; it is applied with the same rules as the first one. */
    public TicketResponse retryClassification(Long id, AuthenticatedUser caller) {
        Ticket ticket = accessible(id, caller);
        ticket.requestClassification();
        auditService.record(AuditAction.TICKET_CLASSIFICATION_RETRIED, ENTITY, id, Map.of());
        events.publishEvent(new ClassificationRequestedEvent(id));
        return saved(ticket);
    }

    public TicketResponse escalate(Long id, TicketRequests.Escalate request, AuthenticatedUser caller) {
        Ticket ticket = accessible(id, caller);
        TicketStatus from = ticket.getStatus();
        String reason = request.reason().strip();
        ticket.escalate(reason);
        auditService.record(AuditAction.TICKET_ESCALATED, ENTITY, id, Map.of("from", from.name(), "reason", reason));
        return saved(ticket);
    }

    // ---- messages ----

    @Transactional(readOnly = true)
    public List<MessageResponse> messages(Long ticketId, AuthenticatedUser caller) {
        accessible(ticketId, caller);
        return messages.findByTicketIdOrderByCreatedAtAscIdAsc(ticketId).stream().map(MessageResponse::from).toList();
    }

    public MessageResponse addMessage(Long ticketId, TicketRequests.AddMessage request, AuthenticatedUser caller) {
        Ticket ticket = accessible(ticketId, caller);
        String body = request.body().strip();
        TicketMessage message = switch (request.type()) {
            case INTERNAL_NOTE -> TicketMessage.internalNote(ticket, users.getReferenceById(caller.id()), body);
            case CUSTOMER -> customerMessage(ticket, body);
            case AGENT_REPLY -> throw new InvalidRequestParameterException("type",
                    "AGENT_REPLY messages are created only by approving a draft");
        };
        TicketMessage saved = messages.save(message);
        tickets.flush();
        return MessageResponse.from(saved);
    }

    private TicketMessage customerMessage(Ticket ticket, String body) {
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new ConflictException("Closed tickets cannot receive customer messages");
        }
        if (ticket.getStatus() == TicketStatus.WAITING_ON_CUSTOMER) {
            ticket.changeStatus(TicketStatus.IN_PROGRESS, clock.instant());
            auditService.record(AuditAction.TICKET_STATUS_CHANGED, ENTITY, ticket.getId(),
                    Map.of("from", TicketStatus.WAITING_ON_CUSTOMER.name(), "to", TicketStatus.IN_PROGRESS.name(),
                            "reason", "CUSTOMER_REPLIED"));
        }
        return TicketMessage.fromCustomer(ticket, body);
    }

    // ---- helpers ----

    private Ticket accessible(Long id, AuthenticatedUser caller) {
        return accessPolicy.requireAccessible(tickets.findWithDetailsById(id), id, caller);
    }

    private static void requireVersion(Ticket ticket, long expected) {
        if (ticket.getVersion() != expected) {
            throw new OptimisticLockingFailureException("Ticket " + ticket.getId() + " is at version "
                    + ticket.getVersion() + ", not " + expected);
        }
    }

    private TicketResponse saved(Ticket ticket) {
        tickets.flush();
        return TicketResponse.from(ticket);
    }
}
