package io.agents.pokeclaw.agent
import org.junit.Assert.*
import org.junit.Test
class VoiceMemoryTest {
    @Test fun newestCompleteTurnsFitBudget(){
        val old=VoiceMemory.Turn("x".repeat(100),"old")
        val latest=VoiceMemory.Turn("hello","world")
        val result=VoiceMemory.recent(listOf(old,latest),40)
        assertTrue(result.contains("hello"))
        assertFalse(result.contains("old"))
    }
    @Test fun emptyBudget(){assertEquals("",VoiceMemory.recent(listOf(VoiceMemory.Turn("a","b")),0))}
}
