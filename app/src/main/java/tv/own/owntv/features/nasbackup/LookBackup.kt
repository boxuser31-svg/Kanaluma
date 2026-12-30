package tv.own.owntv.features.nasbackup

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.own.owntv.core.backup.BackupContainer
import tv.own.owntv.core.backup.BackupManager
import tv.own.owntv.ui.theme.LookOptions
import tv.own.owntv.ui.theme.Looks
import tv.own.owntv.ui.theme.PageColour

/** The page colour, the top bar, the trailers switch and the ready-made look in a backup file. Core writes the file and knows none of them, so they are added to it after. */
object LookBackup {
    private const val LOOK = "look"
    private const val COLOUR = "colour"
    private const val TOP_MENU = "topMenu"
    private const val TRAILERS = "trailers"
    private const val ID = "id"
    private const val OWN = "own"

    /** Best effort: a backup without them is still a good backup, so nothing here may lose the file. */
    suspend fun addTo(file: File, sections: Set<BackupManager.Section>, password: String?) = withContext(Dispatchers.IO) {
        if (BackupManager.Section.SETTINGS !in sections) return@withContext
        val whole = File(file.parentFile, "${file.name}.look")
        runCatching {
            val payload = BackupContainer.open(file, password)
            val json = JSONObject(payload.json)
                .put(LOOK, JSONObject().put(COLOUR, LookOptions.colour.name).put(TOP_MENU, LookOptions.topMenu)
                    .put(TRAILERS, LookOptions.trailers).put(ID, LookOptions.look?.id).put(OWN, LookOptions.own))
            whole.writeBytes(BackupContainer.pack(payload.copy(json = json.toString()), password))
            check(whole.renameTo(file))
        }
        whole.delete()
        Unit
    }

    suspend fun applyFrom(file: File, sections: Set<BackupManager.Section>, password: String?) = withContext(Dispatchers.IO) {
        if (BackupManager.Section.SETTINGS !in sections) return@withContext
        runCatching {
            val look = JSONObject(BackupContainer.open(file, password).json).optJSONObject(LOOK) ?: return@runCatching
            PageColour.entries.firstOrNull { it.name == look.optString(COLOUR) }?.let(LookOptions::chooseColour)
            if (look.has(TOP_MENU)) LookOptions.useTopMenu(look.optBoolean(TOP_MENU))
            if (look.has(TRAILERS)) LookOptions.playTrailers(look.optBoolean(TRAILERS))
            // The settings beside it are the ones of that look, so the look and the user's own copy come with them.
            val worn = Looks.byId(look.optString(ID))
            if (worn != null && look.has(OWN)) LookOptions.keepOwn(look.optString(OWN))
            LookOptions.wear(worn)
        }
        Unit
    }
}
