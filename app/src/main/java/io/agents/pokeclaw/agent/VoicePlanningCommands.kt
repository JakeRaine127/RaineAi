package io.agents.pokeclaw.agent

/** Explicit transitions only; task instructions are collected without executing them. */
object VoicePlanningCommands {
    enum class Action { CHAT, START_PLAN, APPEND, BEGIN, LEAVE, RETURN, CANCEL, STATUS, EDIT, UNDO }
    data class Decision(val action:Action,val text:String="", val edit:TaskPlanEditor.Edit?=null)
    fun decide(input:String, planning:Boolean):Decision {
        val normalized=input.trim().trimEnd('.','!','?').lowercase(java.util.Locale.ROOT)
        when(normalized){
            "begin task","execute task","start task" -> return Decision(Action.BEGIN)
            "just chat","conversation mode" -> return Decision(Action.LEAVE)
            "return to task","resume planning","continue planning" -> return Decision(Action.RETURN)
            "cancel task","cancel task mode","cancel automation","discard task" -> return Decision(Action.CANCEL)
            "task status","show task plan","what is the task plan" -> return Decision(Action.STATUS)
        }
        if(normalized in setOf("undo last change","undo plan change"))return Decision(Action.UNDO)
        TaskPlanEditor.parse(input)?.let { return Decision(Action.EDIT,edit=it) }
        val explicit=VoiceIntentRouter.decide(input)
        if(explicit.mode==VoiceIntentRouter.Mode.AUTOMATION)return Decision(Action.START_PLAN,explicit.text)
        return Decision(if(planning) Action.APPEND else Action.CHAT,input.trim())
    }
}
