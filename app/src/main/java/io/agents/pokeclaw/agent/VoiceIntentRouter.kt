package io.agents.pokeclaw.agent

/** Conversation by default. Only an explicit activation phrase authorizes automation. */
object VoiceIntentRouter {
    enum class Mode { CHAT, AUTOMATION }
    data class Decision(val mode: Mode, val text: String, val armNext: Boolean = false)
    private val trigger = Regex("""\bperform\s+this\s+task\b""", RegexOption.IGNORE_CASE)
    private val cancel = Regex("""^(?:cancel task mode|cancel automation|never mind|nevermind|just chat|conversation mode)[.!?]*$""", RegexOption.IGNORE_CASE)
    fun decide(input: String, armed: Boolean = false): Decision {
        val text = input.trim()
        if (armed && cancel.matches(text)) return Decision(Mode.CHAT, "", false)
        // Ignore quoted mentions and explanatory questions about the activation phrase.
        val match = trigger.find(text)
        if (match != null) {
            val before = text.substring(0, match.range.first).trim()
            val activation = before.isEmpty() || Regex("""^(?:please|raine|raine ai|okay|ok|now|can you|could you|i want you to|i need you to)(?:[\s,]+(?:please|raine|raine ai|okay|ok|now|can you|could you|i want you to|i need you to))*[\s,]*$""", RegexOption.IGNORE_CASE).matches(before)
            if (activation) {
                val task = text.substring(match.range.last + 1).trimStart { it.isWhitespace() || it in ":,.!?;—-" }.trim()
                return Decision(Mode.AUTOMATION, task, task.isEmpty())
            }
        }
        return Decision(if (armed) Mode.AUTOMATION else Mode.CHAT, text)
    }
    fun route(input: String): Mode = decide(input).mode
}
