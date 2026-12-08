package com.aisupport.workspace.user;

/** One entry of the assignee dropdown ({@code GET /api/v1/users/agents}). */
public record AgentSummary(Long id, String fullName) {

    static AgentSummary from(User user) {
        return new AgentSummary(user.getId(), user.getFullName());
    }
}
