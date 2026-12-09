package io.agents.pokeclaw.agent

import android.util.AtomicFile
import io.agents.pokeclaw.ClawApplication
import org.json.JSONObject
import java.io.File

/** Private, atomic recovery record. Never automatically replays device actions. */
object TaskJournal {
    private fun file() = AtomicFile(File(ClawApplication.instance.filesDir, "voice-task-journal.json"))
    @Synchronized fun read(): JSONObject? = try { JSONObject(String(file().readFully(), Charsets.UTF_8)) } catch (_: Exception) { null }
    @Synchronized fun write(value: JSONObject) {
        val f = file()
        val out = f.startWrite()
        try { out.write(value.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(out) }
        catch(e: Exception) { f.failWrite(out); throw e }
    }
    @Synchronized fun update(id: String, change: (JSONObject) -> Unit) {
        val record = read() ?: return
        if(record.optString("id") != id) return
        change(record)
        record.put("updatedAt",System.currentTimeMillis())
        write(record)
    }
}
