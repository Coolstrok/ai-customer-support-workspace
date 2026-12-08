package com.aisupport.workspace.user;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    /** {@code email} must already be normalized (see {@code EmailAddresses.normalize}). */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByRole(UserRole role);

    /** Admin list; a {@code null} filter means "any". */
    @Query("""
            select u from User u
            where (:role is null or u.role = :role)
              and (:active is null or u.active = :active)""")
    Page<User> search(@Param("role") UserRole role, @Param("active") Boolean active, Pageable pageable);

    List<User> findByRoleAndActiveTrueOrderByFullNameAscIdAsc(UserRole role);
}
