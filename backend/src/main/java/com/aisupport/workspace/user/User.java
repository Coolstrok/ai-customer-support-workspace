package com.aisupport.workspace.user;

import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.UpdatableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Objects;

/** A staff account (ADMIN or SUPPORT_AGENT). Never serialized directly: API responses use DTOs without passwordHash. */
@Entity
@Table(name = "users")
public class User extends UpdatableEntity {

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Column(nullable = false)
    private boolean active = true;

    /** Copied into each JWT ("tv" claim); bumping it revokes the user's existing tokens. */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    protected User() {
        // for JPA
    }

    public User(String email, String passwordHash, String fullName, UserRole role) {
        this.email = EmailAddresses.normalize(email);
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.fullName = Objects.requireNonNull(fullName, "fullName");
        this.role = Objects.requireNonNull(role, "role");
    }

    /** Changes the role and revokes existing tokens, which still carry the old role. */
    public void changeRole(UserRole newRole) {
        if (Objects.requireNonNull(newRole, "role") != role) {
            role = newRole;
            tokenVersion++;
        }
    }

    /** Deactivates the account and revokes its existing tokens (FR-AUTH-5). */
    public void deactivate() {
        if (active) {
            active = false;
            tokenVersion++;
        }
    }

    public void activate() {
        active = true;
    }

    public void setFullName(String fullName) {
        this.fullName = Objects.requireNonNull(fullName, "fullName");
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public UserRole getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }
}
