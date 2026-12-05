package com.aisupport.workspace.ticket;

import org.springframework.data.jpa.repository.JpaRepository;

/** Filtered, access-scoped list queries are added with the ticket list (task 4.5). */
public interface TicketRepository extends JpaRepository<Ticket, Long> {
}
