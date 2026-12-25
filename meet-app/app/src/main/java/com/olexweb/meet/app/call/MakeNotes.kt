package com.olexweb.meet.app.call

import android.content.Context
import com.olexweb.meet.app.net.Api
import org.json.JSONObject
import java.io.File

/**
 * notes.js makeNotes(): this phone's 5-minute pieces go one at a time to /api/meet/notes to become text (a piece that's
 * done keeps its text, so a retry carries on where it stopped), then the transcript goes there too and Olex AI writes the
 * notes. The pieces are deleted from the phone once the notes are saved.
 */
object MakeNotes {
    class Err(msg: String, val busy: Boolean = false, val limit: Boolean = false) : Exception(msg)

    private fun transcribe(api: Api, f: File, j: JSONObject, code: String, who: Pair<String, String>?): String {
        for (attempt in 0 until 2) {
            val fields = linkedMapOf("code" to code); if (who != null) { fields["as"] = who.first; fields["seat"] = who.second }
            try { return api.form("/api/meet/notes", fields, "audio", f, "part-${j.optInt("part") + 1}.m4a", "audio/mp4").optString("text").trim() }
            catch (e: Api.Fail) {
                if (attempt == 0 && e.status >= 500) { Thread.sleep(3000); continue }
                throw Err(e.body?.optString("error")?.takeIf { it.isNotBlank() } ?: "Speech couldn\u2019t be turned into text.", busy = e.status >= 500, limit = e.status == 402)
            } catch (e: java.io.IOException) {
                if (attempt == 0) { Thread.sleep(3000); continue }
                throw Err("Speech couldn\u2019t be turned into text.", busy = true)
            }
        }
        throw Err("Speech couldn\u2019t be turned into text.", busy = true)
    }

    /** runs off the main thread; returns {notes, by, transcript} */
    fun make(ctx: Context, api: Api, code: String, who: Pair<String, String>?, step: (String) -> Unit): JSONObject {
        var parts = Recorder.notesParts(ctx, code)
        if (parts.isEmpty()) throw Err("There\u2019s no recording for this meeting on this device.")
        val recs = parts.map { it.second.optString("rec") }.distinct()
        for ((i, p) in parts.withIndex()) {
            val (f, j) = p
            if (j.has("text")) continue
            step(if (parts.size > 1) "Turning speech into text: part ${i + 1} of ${parts.size}\u2026" else "Turning speech into text\u2026")
            try { j.put("text", transcribe(api, f, j, code, who)) } catch (e: Err) {
                if (e.limit && parts.take(i).any { it.second.optString("text").isNotEmpty() }) { parts = parts.take(i); break }   // past the free hour: notes from the hour so far
                val which = if (parts.size > 1) "Part ${i + 1} of ${parts.size}" else "The recording"
                throw Err(if (e.busy) "$which couldn\u2019t be turned into text: the voice service is busy or unreachable. Try again in a moment; finished parts are kept." else "$which: ${e.message} Try again.")
            }
            runCatching { File(f.parentFile, f.nameWithoutExtension + ".json").writeText(j.toString()) }
        }
        val transcript = recs.mapIndexed { i, rec ->
            val text = parts.filter { it.second.optString("rec") == rec }.map { it.second.optString("text") }.filter { it.isNotEmpty() }.joinToString("\n\n")
            (if (recs.size > 1) "[Recording ${i + 1}]\n" else "") + text
        }.joinToString("\n\n").trim()
        step("Writing the notes\u2026")
        val body = JSONObject().put("action", "notes").put("code", code).put("transcript", transcript)
        if (who != null) body.put("as", who.first).put("seat", who.second)
        val r = try { api.call("/api/meet/notes", body) } catch (e: Api.Fail) { throw Err(e.body?.optString("error")?.takeIf { it.isNotBlank() } ?: "The notes couldn\u2019t be written. Try again.") }
        Recorder.dropNotes(ctx, code)
        return r.put("transcript", transcript)
    }
    /** meetings that have AI notes pieces waiting on this phone (MeetingsPage "Make AI notes") */
    fun waiting(ctx: Context): Set<String> = (File(ctx.filesDir, "notes").listFiles() ?: emptyArray()).filter { d -> d.listFiles()?.any { it.name.endsWith(".json") } == true }.map { it.name }.toSet()
}
