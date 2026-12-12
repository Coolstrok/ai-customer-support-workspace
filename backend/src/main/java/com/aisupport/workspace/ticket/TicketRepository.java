package com.aisupport.workspace.ticket;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.aisupport.workspace.user.UserRole;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<Ticket, Long>, JpaSpecificationExecutor<Ticket> {

    /** Lists load the customer and assignee in the same query (no N+1 when mapping to responses). */
    @Override
    @EntityGraph(attributePaths = {"customer", "assignedTo"})
    Page<Ticket> findAll(Specification<Ticket> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "assignedTo"})
    Optional<Ticket> findWithDetailsById(Long id);

    /** Locks the row until the transaction ends: serializes draft generation per ticket (task 6.11). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Ticket t where t.id = :id")
    Optional<Ticket> findForUpdate(@Param("id") Long id);

    /** Every active user with {@code role}, with their count of tickets in {@code statuses} (zero included). */
    @Query("""
            select new com.aisupport.workspace.ticket.AgentLoad(u.id, count(t.id))
            from User u left join Ticket t on t.assignedTo = u and t.status in :statuses
            where u.role = :role and u.active = true
            group by u.id""")
    List<AgentLoad> loadsByRole(@Param("role") UserRole role, @Param("statuses") Collection<TicketStatus> statuses);
}
