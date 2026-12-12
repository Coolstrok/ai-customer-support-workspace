package com.aisupport.workspace.ticket;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketMessageRepository extends JpaRepository<TicketMessage, Long> {

    /** The thread, oldest first. The id breaks ties between messages written in the same instant. */
    List<TicketMessage> findByTicketIdOrderByCreatedAtAscIdAsc(Long ticketId);

    /** The customer's first message: what the ticket was opened with (classification input). */
    Optional<TicketMessage> findFirstByTicketIdAndTypeOrderByCreatedAtAscIdAsc(Long ticketId, MessageType type);

    /** The customer's latest message (retrieval input). */
    Optional<TicketMessage> findFirstByTicketIdAndTypeOrderByCreatedAtDescIdDesc(Long ticketId, MessageType type);
}
