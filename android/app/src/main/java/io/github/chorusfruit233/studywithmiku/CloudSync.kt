package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.time.Instant

data class SyncConflict(val local: CloudStudy,val remote: CloudStudy,val switching: Boolean)
data class SyncState(val busy: Boolean = false,val ready: Boolean = false,val lastSync: Long = 0,
    val error: String? = null,val conflict: SyncConflict? = null,val message: String? = null)
class CloudSync(private val store: StudySyncStore,private val timer: StudySyncTimer,private val auth: StudySyncAccount,
    private val api: StudySyncApi,private val networkDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(SyncState())
    val state = _state.asStateFlow()
    private var task: Job? = null
    private var lastRevision = -1L
    private var activeUser = ""
    private var remoteBaseline: CloudStudy? = null
    private var loggingOut = false
    private var started = false
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            auth.state.map { it.userId.takeIf { _ -> it.loggedIn } ?: "" }.distinctUntilChanged().collect { user ->
                task?.cancel(); activeUser = user; remoteBaseline = null; loggingOut = false; lastRevision = -1L; _state.value = SyncState()
                if (user.isNotEmpty()) pull()
            }
        }
        scope.launch {
            store.revision.debounce(2000).collect { if (store.autoSync && _state.value.ready && _state.value.conflict == null && it != lastRevision && !timer.state.value.running) syncNow() }
        }
        scope.launch {
            while (isActive) { delay(60_000); if (store.autoSync && _state.value.ready && _state.value.conflict == null && store.revision.value != lastRevision) syncNow() }
        }
    }
    private fun hasData(study: CloudStudy): Boolean = (study.data.optJSONObject("stats")?.optDouble("totalStudyTime") ?: 0.0) > 0 ||
        (study.calendar.optJSONObject("dailyLog")?.length() ?: 0) > 0 || (study.data.optJSONObject("stats")?.optInt("totalPomodoros") ?: 0) > 0 ||
        (study.data.optJSONArray("todos")?.length() ?: 0) > 0 || (study.calendar.optJSONObject("plans")?.length() ?: 0) > 0 ||
        (study.data.optJSONObject("settings")?.optJSONArray("countdowns")?.length() ?: 0) > 0
    private fun current(user: String) = activeUser == user && auth.state.value.loggedIn && auth.state.value.userId == user
    private fun launchTask(block: suspend CoroutineScope.() -> Unit) {
        // Assign before starting: immediate nested follow-up uploads must remain cancellable.
        val next = scope.launch(start = CoroutineStart.LAZY,block = block)
        task = next
        next.start()
    }
    fun pull() {
        if (activeUser.isBlank() || _state.value.busy) return
        val user = activeUser
        _state.value = _state.value.copy(busy = true,error = null,message = null)
        launchTask {
            try {
                if (store.studyOwner.isNotBlank() && store.studyOwner != user) {
                    timer.pause(); store.switchStudyOwner(user); timer.restoreFromStore()
                }
                val token = auth.token(); check(token.isNotBlank()) { "请先登录" }
                val remote = withContext(networkDispatcher) { api.fetch(token) }
                ensureActive()
                if (!current(user)) return@launchTask
                timer.flush()
                val local = store.studySnapshot()
                val switching = store.studyOwner != user
                remoteBaseline = remote
                val remoteExists = listOf("stats","todos","settings").any { remote.data.has(it) } || remote.calendar.length() > 0
                val previousRemote = if (!switching) store.lastCloudStudy() else null
                val previousLocal = if (!switching) store.lastAppliedStudy() else null
                when {
                    !switching && previousRemote != null && StudyComparison.matchesCheckpoint(remote,previousRemote) -> {
                        // Includes existing 1.2.1 profiles: accepting cloud data must not prompt again.
                        val unchanged = !store.pendingStudyUpload && previousLocal != null && StudyProtocol.sameLocalStudy(local,previousLocal)
                        if (unchanged) lastRevision = store.revision.value
                        _state.value = SyncState(ready = true,lastSync = Instant.now().toEpochMilli(),
                            message = if (unchanged) "本地与云端资料已一致" else "云端资料未变化，本地改动已保留")
                    }
                    !switching && !store.pendingStudyUpload && previousLocal != null && StudyProtocol.sameLocalStudy(local,previousLocal) -> adopt(remote)
                    StudyComparison.same(local,remote) -> adopt(remote)
                    hasData(local) && (remoteExists || switching) -> _state.value = SyncState(conflict = SyncConflict(local,remote,switching))
                    else -> {
                        val selected = if (remoteExists) remote else local
                        adopt(selected,needsUpload = !remoteExists && hasData(local))
                        if (!remoteExists && hasData(local) && store.autoSync) syncNow()
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(user)) failure(e) }
        }
    }
    fun resolve(choice: Int) {
        val conflict = _state.value.conflict ?: return
        if (_state.value.busy || activeUser.isBlank()) return
        val user = activeUser
        _state.value = _state.value.copy(busy = true,error = null,message = null)
        launchTask {
            try {
                val remote = if (choice == 1) {
                    val token = auth.token(); check(token.isNotBlank()) { "请重新登录" }
                    withContext(networkDispatcher) { api.fetch(token) }
                } else conflict.remote
                ensureActive()
                if (!current(user)) return@launchTask
                timer.flush()
                val local = store.studySnapshot()
                remoteBaseline = remote
                val base = if (conflict.switching || store.lastAppliedStudy() == null) null else store.lastCloudStudy()
                val selected = when {
                    choice == 1 -> remote
                    choice == 2 -> local
                    base == null -> StudyProtocol.merged(local,remote)
                    else -> CloudStudy(StudyDataMerge.merge(base.data,local.data,remote.data),
                        StudyCalendar.merge(base.calendar,local.calendar,remote.calendar))
                }
                adopt(selected,needsUpload = choice != 1)
                if (choice != 1) syncNow()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(user)) failure(e) }
        }
    }
    private fun adopt(selected: CloudStudy,needsUpload: Boolean = false) {
        _state.value = _state.value.copy(busy = true,error = null)
        timer.pause()
        store.switchStudyOwner(activeUser)
        store.applyStudy(selected)
        timer.restoreFromStore()
        // Record the native projection as well as the original cloud JSON; both survive restarts.
        store.rememberAppliedStudy(store.studySnapshot(),pendingUpload = needsUpload)
        // Keep the chosen snapshot local; only explicit/automatic sync writes to the server.
        lastRevision = store.revision.value
        _state.value = SyncState(ready = true,lastSync = Instant.now().toEpochMilli(),message = "学习资料已保存到本机")
    }
    fun syncNow() {
        if (_state.value.busy || _state.value.conflict != null || activeUser.isBlank()) return
        if (!_state.value.ready) { pull(); return }
        val user = activeUser
        _state.value = _state.value.copy(busy = true,error = null,message = null)
        launchTask {
            try {
                timer.flush()
                val snapshot = store.studySnapshot()
                val revision = store.revision.value
                val token = auth.token(); check(token.isNotBlank()) { "请重新登录" }
                val saved = try { withContext(networkDispatcher) { api.push(token,snapshot,remoteBaseline) } }
                catch (e: StudyStatsRejectedException) {
                    ensureActive()
                    if (!current(user) || store.studyOwner != user) return@launchTask
                    // Keep rejected time and any edits made in flight local. Do not retry an
                    // unchanged invalid snapshot every minute or record it as a successful upload.
                    remoteBaseline = e.checkpoint
                    store.rememberPartialCloud(e.checkpoint)
                    store.rememberAppliedStudy(snapshot,pendingUpload = true)
                    lastRevision = revision
                    throw e
                }
                catch (e: StudyPartialUploadException) {
                    ensureActive()
                    if (current(user) && store.studyOwner == user) acceptUpload(snapshot,e.saved,revision,partial = true)
                    throw (e.cause as? Exception ?: e)
                }
                ensureActive()
                // A completed old request must never update the next account or guest profile.
                if (!current(user) || store.studyOwner != user) return@launchTask
                acceptUpload(snapshot,saved,revision,partial = false)
                _state.value = SyncState(ready = true,lastSync = Instant.now().toEpochMilli(),message = "学习资料已上传云端")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(user)) failure(e) }
        }
    }
    private fun acceptUpload(snapshot: CloudStudy,saved: CloudStudy,revision: Long,partial: Boolean) {
        timer.flush()
        val current = store.studySnapshot()
        val changedWhileUploading = store.revision.value != revision || !StudyProtocol.sameLocalStudy(current,snapshot)
        // Rebase from what was actually sent. The local sub-second remainder and time earned
        // while the request was in flight both belong on top of the server's whole seconds.
        val sent = StudyUploadTime.data(snapshot.data)
        val merged = StudyDataMerge.merge(sent,current.data,saved.data)
        val old = StudyDataMerge.merge(null,current.data,current.data)
        val sentCalendar = StudyUploadTime.calendar(snapshot.calendar)
        val updated = if (partial || StudyCalendar.diff(sentCalendar,saved.calendar).length() == 0) current.calendar
            else StudyCalendar.merge(sentCalendar,current.calendar,saved.calendar)
        if (!StudyProtocol.sameJson(old,merged) || updated !== current.calendar)
            store.applyUploadedStudy(CloudStudy(merged,updated))
        remoteBaseline = saved
        // A failed calendar write must retain its local shadow, including unknown fields on pending dates.
        store.rememberCloud(if (partial) CloudStudy(saved.data,current.calendar) else saved)
        if (partial) store.rememberPartialCloud(saved)
        val projected = store.studySnapshot()
        // Importing merged today counters may also update the native daily log; upload that calendar change next.
        val upload = StudyUploadTime.project(projected)
        val pending = partial || changedWhileUploading || !StudyComparison.same(upload,saved) ||
            StudyCalendar.diff(upload.calendar,saved.calendar).length() > 0
        store.rememberAppliedStudy(projected,pendingUpload = pending)
        lastRevision = if (pending) -1L else store.revision.value
    }
    private fun failure(e: Exception) {
        if (e is StudyApiException && e.status == 401) auth.expire()
        _state.value = _state.value.copy(busy = false,error = e.message ?: "同步失败，请检查网络",message = null)
    }
    fun logout() {
        if (loggingOut) return
        task?.cancel()
        val user = auth.state.value.userId
        val token = auth.token()
        loggingOut = true
        _state.value = _state.value.copy(busy = true,error = null,message = null)
        launchTask {
            try {
                if (token.isNotBlank()) withContext(networkDispatcher) { api.logout(token) }
                ensureActive()
                if (auth.state.value.userId != user || auth.token() != token) {
                    _state.value = _state.value.copy(busy = false); return@launchTask
                }
                timer.pause(); activeUser = ""; remoteBaseline = null; _state.value = SyncState()
                store.switchStudyOwner(""); timer.restoreFromStore(); auth.logout()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (auth.state.value.userId == user) _state.value = _state.value.copy(busy = false,error = "退出失败：${e.message ?: "请检查网络"}",message = null)
            } finally { loggingOut = false }
        }
    }
    fun cancelChoice() {
        if (!_state.value.busy) _state.value = _state.value.copy(conflict = null,error = null,
            message = "已暂缓同步，本地资料已保留。可在账号页重新设置同步。")
    }
    internal fun close() { scope.cancel() }
}
