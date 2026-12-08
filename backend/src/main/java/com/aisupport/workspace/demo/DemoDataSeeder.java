package com.aisupport.workspace.demo;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import com.aisupport.workspace.config.DemoProperties;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.ticket.ClassificationStatus;
import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.ticket.TicketCategory;
import com.aisupport.workspace.ticket.TicketMessage;
import com.aisupport.workspace.ticket.TicketMessageRepository;
import com.aisupport.workspace.ticket.TicketPriority;
import com.aisupport.workspace.ticket.TicketRepository;
import com.aisupport.workspace.ticket.TicketStatus;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates synthetic demo data once (task 4.11): 2 agents, 10 customers and 20 tickets in a realistic mix of
 * statuses, priorities, categories and assignments. Enabled by {@code app.demo.enabled} (on in the {@code local}
 * profile). Idempotent: if the first demo agent exists, it does nothing. All people and companies are invented;
 * customer emails use the reserved {@code example.com} domain.
 *
 * <p>Tickets are moved into their status through {@link Ticket#changeStatus}, so the data obeys the same state
 * machine as the API. Their classification is stored as already COMPLETED (prompt version {@code demo-seed});
 * real classification arrives in Phase 6.
 */
@Component
@Order(2)
@Transactional
public class DemoDataSeeder implements ApplicationRunner {

    static final String MARKER_AGENT_EMAIL = "alex.agent@demo.local";

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final DemoProperties properties;
    private final UserRepository users;
    private final CustomerRepository customers;
    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public DemoDataSeeder(DemoProperties properties, UserRepository users, CustomerRepository customers,
                          TicketRepository tickets, TicketMessageRepository messages, PasswordEncoder passwordEncoder,
                          Clock clock) {
        this.properties = properties;
        this.users = users;
        this.customers = customers;
        this.tickets = tickets;
        this.messages = messages;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedIfEnabled();
    }

    /** @return {@code true} if data was created */
    public boolean seedIfEnabled() {
        if (!properties.enabled() || users.existsByEmail(MARKER_AGENT_EMAIL)) {
            return false;
        }
        String hash = passwordEncoder.encode(properties.agentPassword());
        User alex = users.save(new User(MARKER_AGENT_EMAIL, hash, "Alex Agent", UserRole.SUPPORT_AGENT));
        User sam = users.save(new User("sam.support@demo.local", hash, "Sam Support", UserRole.SUPPORT_AGENT));

        List<Customer> people = CUSTOMERS.stream().map(c -> {
            Customer customer = new Customer(c[0], c[1]);
            customer.setCompany(c[2]);
            customer.setPhone(c[3]);
            return customers.save(customer);
        }).toList();

        for (int i = 0; i < TICKETS.size(); i++) {
            Seed seed = TICKETS.get(i);
            User assignee = switch (seed.owner()) {
                case 'A' -> alex;
                case 'S' -> sam;
                default -> null;
            };
            createTicket(seed, people.get(i % people.size()), alex, assignee);
        }
        log.info("Created demo data: 2 agents, {} customers, {} tickets", people.size(), TICKETS.size());
        return true;
    }

    private void createTicket(Seed seed, Customer customer, User creator, User assignee) {
        Ticket ticket = new Ticket(customer, seed.subject(), creator);
        ticket.setCategory(seed.category());
        ticket.setPriority(seed.priority());
        ticket.setAssignedTo(assignee);
        ticket.recordAiSuggestion(seed.category(), seed.priority(), new BigDecimal(seed.confidence()),
                "Demo data: " + seed.category().name().toLowerCase() + " issue", "demo-seed");
        ticket.setClassificationStatus(ClassificationStatus.COMPLETED);
        moveTo(ticket, seed.status());
        tickets.save(ticket);
        messages.save(TicketMessage.fromCustomer(ticket, seed.message()));
        if (seed.note() != null && assignee != null) {
            messages.save(TicketMessage.internalNote(ticket, assignee, seed.note()));
        }
    }

    /** Walks a legal path through the state machine to the target status. */
    private void moveTo(Ticket ticket, TicketStatus target) {
        switch (target) {
            case OPEN -> { }
            case IN_PROGRESS -> ticket.changeStatus(TicketStatus.IN_PROGRESS, clock.instant());
            case WAITING_ON_CUSTOMER -> {
                ticket.changeStatus(TicketStatus.IN_PROGRESS, clock.instant());
                ticket.changeStatus(TicketStatus.WAITING_ON_CUSTOMER, clock.instant());
            }
            case ESCALATED -> ticket.escalate("Demo data: needs an admin's decision");
            case RESOLVED -> {
                ticket.changeStatus(TicketStatus.IN_PROGRESS, clock.instant());
                ticket.changeStatus(TicketStatus.RESOLVED, clock.instant());
            }
            case CLOSED -> {
                ticket.changeStatus(TicketStatus.IN_PROGRESS, clock.instant());
                ticket.changeStatus(TicketStatus.RESOLVED, clock.instant());
                ticket.changeStatus(TicketStatus.CLOSED, clock.instant());
            }
        }
    }

    /** owner: 'A' = Alex, 'S' = Sam, '-' = unassigned. */
    record Seed(String subject, String message, TicketCategory category, TicketPriority priority, TicketStatus status,
                char owner, String confidence, String note) {
    }

    private static final List<String[]> CUSTOMERS = List.of(
            new String[]{"Dana Lee", "dana.lee@example.com", "Northwind Bakery", "+1 555 0101"},
            new String[]{"Omar Haddad", "omar.haddad@example.com", "Blue Fern Studio", null},
            new String[]{"Priya Nair", "priya.nair@example.com", "Larkspur Analytics", "+1 555 0103"},
            new String[]{"Tomás Ruiz", "tomas.ruiz@example.com", null, "+1 555 0104"},
            new String[]{"Grace Okafor", "grace.okafor@example.com", "Okafor Logistics", null},
            new String[]{"Lena Fischer", "lena.fischer@example.com", "Fischer & Co", "+1 555 0106"},
            new String[]{"Kenji Watanabe", "kenji.watanabe@example.com", null, null},
            new String[]{"Amara Diallo", "amara.diallo@example.com", "Sahel Crafts", "+1 555 0108"},
            new String[]{"Marco Bianchi", "marco.bianchi@example.com", "Bianchi Cycles", null},
            new String[]{"Hannah Cohen", "hannah.cohen@example.com", "Maple Street Dental", "+1 555 0110"});

    private static final List<Seed> TICKETS = List.of(
            new Seed("Charged twice for October", "I see two identical charges of $49 on my card for October.",
                    TicketCategory.BILLING, TicketPriority.HIGH, TicketStatus.IN_PROGRESS, 'A', "0.930",
                    "Confirmed duplicate in the billing system; refund requested."),
            new Seed("Cannot reset my password", "The reset email never arrives, I checked spam too.",
                    TicketCategory.ACCOUNT, TicketPriority.MEDIUM, TicketStatus.OPEN, '-', "0.880", null),
            new Seed("Order arrived damaged", "The box was crushed and two mugs are broken.",
                    TicketCategory.SHIPPING, TicketPriority.MEDIUM, TicketStatus.WAITING_ON_CUSTOMER, 'S', "0.910",
                    "Asked the customer for photos of the damage."),
            new Seed("App crashes on login", "Since the last update the iOS app closes right after I log in.",
                    TicketCategory.TECHNICAL, TicketPriority.HIGH, TicketStatus.ESCALATED, 'A', "0.860",
                    "Reproduced on iOS 18; needs an engineering decision."),
            new Seed("Request for invoice copy", "Could you send me a PDF copy of my March invoice?",
                    TicketCategory.BILLING, TicketPriority.LOW, TicketStatus.RESOLVED, 'S', "0.950", null),
            new Seed("Which plan includes API access?", "We want to connect our CRM. Which plan do we need?",
                    TicketCategory.PRODUCT, TicketPriority.LOW, TicketStatus.OPEN, '-', "0.820", null),
            new Seed("Account locked after travel", "I logged in from abroad and now my account is locked.",
                    TicketCategory.ACCOUNT, TicketPriority.URGENT, TicketStatus.IN_PROGRESS, 'S', "0.900",
                    "Identity verified by phone; unlocking."),
            new Seed("Package stuck in transit", "Tracking hasn't updated for 9 days.",
                    TicketCategory.SHIPPING, TicketPriority.MEDIUM, TicketStatus.OPEN, '-', "0.890", null),
            new Seed("Refund not received", "You approved my refund two weeks ago but nothing has arrived.",
                    TicketCategory.BILLING, TicketPriority.HIGH, TicketStatus.WAITING_ON_CUSTOMER, 'A', "0.920",
                    "Refund was sent; asked customer to check with their bank."),
            new Seed("Export to CSV is empty", "The CSV export downloads, but the file has only headers.",
                    TicketCategory.TECHNICAL, TicketPriority.MEDIUM, TicketStatus.IN_PROGRESS, 'A', "0.870", null),
            new Seed("Change billing address", "We moved offices; please update the address on our invoices.",
                    TicketCategory.ACCOUNT, TicketPriority.LOW, TicketStatus.CLOSED, 'S', "0.940", null),
            new Seed("Wrong item delivered", "I ordered a blue jacket in M and received a red one in L.",
                    TicketCategory.SHIPPING, TicketPriority.MEDIUM, TicketStatus.IN_PROGRESS, 'S', "0.900", null),
            new Seed("Do you ship to Canada?", "Before I order: do you deliver to Toronto, and how long does it take?",
                    TicketCategory.SHIPPING, TicketPriority.LOW, TicketStatus.RESOLVED, 'A', "0.850", null),
            new Seed("Two-factor codes not working", "The 6-digit codes from my authenticator app are rejected.",
                    TicketCategory.ACCOUNT, TicketPriority.HIGH, TicketStatus.OPEN, '-', "0.840", null),
            new Seed("Cancel my subscription", "Please cancel at the end of this billing period.",
                    TicketCategory.BILLING, TicketPriority.MEDIUM, TicketStatus.OPEN, 'A', "0.960", null),
            new Seed("Feature request: dark mode", "Any plans for a dark theme in the dashboard?",
                    TicketCategory.PRODUCT, TicketPriority.LOW, TicketStatus.CLOSED, 'A', "0.780", null),
            new Seed("Data looks wrong in reports", "Weekly totals don't match the daily numbers.",
                    TicketCategory.TECHNICAL, TicketPriority.HIGH, TicketStatus.OPEN, '-', "0.610", null),
            new Seed("Legal question about data", "Where is our data stored, and can we get a DPA?",
                    TicketCategory.OTHER, TicketPriority.MEDIUM, TicketStatus.ESCALATED, 'S', "0.450",
                    "Needs legal review before we answer."),
            new Seed("Discount code not accepted", "The code SPRING20 says it's invalid at checkout.",
                    TicketCategory.BILLING, TicketPriority.LOW, TicketStatus.WAITING_ON_CUSTOMER, 'S', "0.890", null),
            new Seed("General feedback", "Just wanted to say your support team was great last week!",
                    TicketCategory.GENERAL, TicketPriority.LOW, TicketStatus.RESOLVED, '-', "0.700", null));
}
