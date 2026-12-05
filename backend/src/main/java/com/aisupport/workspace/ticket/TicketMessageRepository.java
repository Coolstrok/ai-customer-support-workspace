package com.aisupport.workspace.ticket;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketMessageRepository extends JpaRepository<TicketMessage, Long> {

    /** The thread, oldest first. The id breaks ties between messages written in the same instant. */
    List<TicketMessage> findByTicketIdOrderByCreatedAtAscIdAsc(Long ticketId);
}
