package dev.cambraia.openherdr.data

import dev.cambraia.openherdr.protocol.Agent
import dev.cambraia.openherdr.protocol.AgentStatus

data class AgentAlert(val agent: Agent, val kind: Kind) {
    enum class Kind { NeedsInput, Finished }
}

object AgentAlerts {
    /**
     * Alerts for agents that just became blocked or done. [previous] is null on the first
     * load after connecting, which never alerts: those states are not news. Neither is an idle
     * agent that turns done without a new state change: someone marked it as unread.
     */
    fun transitions(previous: List<Agent>?, current: List<Agent>): List<AgentAlert> {
        if (previous == null) return emptyList()
        val before = previous.associateBy { it.paneId }
        return current.mapNotNull { agent ->
            val last = before[agent.paneId]
            val was = last?.status
            when {
                agent.status == was -> null
                was == AgentStatus.Idle && agent.status == AgentStatus.Done && agent.stateChangeSeq == last.stateChangeSeq -> null
                agent.status == AgentStatus.Blocked -> AgentAlert(agent, AgentAlert.Kind.NeedsInput)
                agent.status == AgentStatus.Done && was != null -> AgentAlert(agent, AgentAlert.Kind.Finished)
                else -> null
            }
        }
    }

}
