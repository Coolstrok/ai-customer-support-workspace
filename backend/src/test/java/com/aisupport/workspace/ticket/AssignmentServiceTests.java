package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** FR-ASG-1: fewest open tickets wins; ties rotate round-robin by agent ID. */
class AssignmentServiceTests {

    private final AssignmentService service = new AssignmentService(null, null, null);

    private Long pick(AgentLoad... loads) {
        return service.pick(List.of(loads)).map(AgentLoad::agentId).orElse(null);
    }

    @Test
    void noAgentsMeansNoPick() {
        assertThat(service.pick(List.of())).isEmpty();
    }

    @Test
    void agentWithFewestOpenTicketsWins() {
        assertThat(pick(new AgentLoad(1L, 4), new AgentLoad(2L, 1), new AgentLoad(3L, 2))).isEqualTo(2L);
    }

    @Test
    void anAgentWithNoTicketsBeatsEveryoneElse() {
        assertThat(pick(new AgentLoad(1L, 3), new AgentLoad(9L, 0))).isEqualTo(9L);
    }

    @Test
    void tiesRotateRoundRobinInIdOrderAndWrapAround() {
        AgentLoad[] tied = {new AgentLoad(7L, 2), new AgentLoad(3L, 2), new AgentLoad(5L, 2)};

        assertThat(List.of(pick(tied), pick(tied), pick(tied), pick(tied))).containsExactly(3L, 5L, 7L, 3L);
    }

    @Test
    void rotationSkipsAgentsThatAreNoLongerTied() {
        pick(new AgentLoad(3L, 1), new AgentLoad(5L, 1)); // → 3

        assertThat(pick(new AgentLoad(3L, 1), new AgentLoad(5L, 2), new AgentLoad(8L, 1))).isEqualTo(8L);
    }
}
