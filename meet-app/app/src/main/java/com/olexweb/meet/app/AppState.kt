package com.olexweb.meet.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.screens.MemoryState
import com.olexweb.meet.app.screens.Sched
import org.json.JSONObject

/** Everything the screens show, in one place (MeetApp.jsx's state). */
class AppState {
    var signedIn by mutableStateOf(false)
    var home by mutableStateOf<JSONObject?>(null)
    var list by mutableStateOf<List<JSONObject>>(emptyList())
    var morePast by mutableStateOf(0)
    /** meetings with AI notes pieces waiting on this phone */
    var localNotes by mutableStateOf<Set<String>>(emptySet())
    var page by mutableStateOf("home")
    var drawer by mutableStateOf(false)
    var toast by mutableStateOf("")
    var toastAt by mutableLongStateOf(0L)
    var newMenu by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var sched by mutableStateOf<Sched?>(null)
    /** the meeting whose ⋯ menu is open */
    var more by mutableStateOf<org.json.JSONObject?>(null)
    var mark by mutableStateOf<com.olexweb.meet.app.screens.MarkState?>(null)
    val prof = com.olexweb.meet.app.screens.ProfileState()
    val bill = com.olexweb.meet.app.screens.BillState()
    val leaders = com.olexweb.meet.app.screens.LeadersState()
    val cmty = com.olexweb.meet.app.screens.CommunityState()
    val help = com.olexweb.meet.app.screens.HelpState()
    val earn = com.olexweb.meet.app.screens.EarnState()
    var user by mutableStateOf<JSONObject?>(null)
    var del by mutableStateOf<com.olexweb.meet.app.screens.DeleteState?>(null)
    /** MeetApp.jsx: "dark" or "light", kept on the phone (the website keeps it as meet-theme). */
    var theme by mutableStateOf("dark")
    var notes by mutableStateOf<com.olexweb.meet.app.screens.NotesState?>(null)
    var att by mutableStateOf<com.olexweb.meet.app.screens.AttendanceState?>(null)
    val mem = MemoryState()
    var bell by mutableStateOf(false)
    var join by mutableStateOf("")
    /** a newer version of the app is ready (Updater) */
    var update by mutableStateOf<String?>(null)
    val pops = com.olexweb.meet.app.screens.PopState()
    val tour = com.olexweb.meet.app.screens.TourState()
    val paused = com.olexweb.meet.app.screens.PausedState()
    val push = com.olexweb.meet.app.screens.PushState()
}
