package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class VoicePlanningCommandsTest {
    @Test fun explicitTransitions(){
        assertEquals(VoicePlanningCommands.Action.START_PLAN,VoicePlanningCommands.decide("Perform this task",false).action)
        assertEquals(VoicePlanningCommands.Action.APPEND,VoicePlanningCommands.decide("Check workers",true).action)
        assertEquals(VoicePlanningCommands.Action.CHAT,VoicePlanningCommands.decide("Check workers",false).action)
        assertEquals(VoicePlanningCommands.Action.LEAVE,VoicePlanningCommands.decide("Just chat",true).action)
        assertEquals(VoicePlanningCommands.Action.BEGIN,VoicePlanningCommands.decide("Begin task",true).action)
        assertEquals(VoicePlanningCommands.Action.RETURN,VoicePlanningCommands.decide("Return to task",false).action)
    }
}
