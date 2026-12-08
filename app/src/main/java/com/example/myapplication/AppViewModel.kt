package com.example.myapplication

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Main tabs (SCAN, HISTORY, CALENDAR, SETTINGS) + full-screen flows (LOGIN, CAMERA, PROCESSING, WRAP_UP, SUCCESS, ERROR). */
enum class Screen { LOGIN, SCAN, CAMERA, PROCESSING, WRAP_UP, SUCCESS, ERROR, HISTORY, CALENDAR, SETTINGS }

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application

    init {
        DebugLog.init(application)
    }

    val settings = AppSettings(application)
    private val authStore = GoogleAuthStore(application)

    /** Room DAO – every database operation goes through it (see EventDao.kt). */
    private val eventDao = EventDatabase.get(application).eventDao()
    private val extractor: EventExtractor = ExtractorFactory.create(
        context = application,
        settings = settings,
        onXmlReceived = ::persistGeminiResponseXml,
    )
    private val pipeline = ScanPipeline(extractor = extractor, isOnline = { checkOnline() })

    val extractorName: String get() = extractor.name

    // --- Google authentication & Calendar OAuth / Sync state
    var currentUser by mutableStateOf(authStore.loadUser())
        private set
    var calendarAuthorized by mutableStateOf(
        authStore.isCalendarAuthorized() || GoogleCalendarSyncManager.hasCalendarPermissions(application),
    )
        private set

    /** In-memory Google ID token (sent to backend / Gemini in final version; never saved to prefs). */
    var googleIdToken by mutableStateOf<String?>(null)
        private set

    /** In-memory OAuth access token for Google Calendar REST API (`calendar.events`). */
    var calendarAccessToken by mutableStateOf<String?>(null)
        private set

    var isSigningIn by mutableStateOf(false)
        private set
    var isAuthorizingCalendar by mutableStateOf(false)
        private set
    var authError by mutableStateOf<String?>(null)
        private set
    var pendingCalendarAuthRequest by mutableStateOf(false)
        private set
    var pendingCalendarPermissionRequest by mutableStateOf(false)
        private set

    // --- Google Calendar Sync & Gemini XML state
    var isSyncingCalendar by mutableStateOf(false)
        private set
    var syncStatusMessage by mutableStateOf<String?>(null)
        private set
    var syncStatusIsError by mutableStateOf(false)
        private set
    /** Absolute path to the latest `.xml` file returned by Gemini during photo analysis. */
    var lastGeminiXmlPath by mutableStateOf<String?>(null)
        private set
    /** Additional events when Gemini recognizes more than 1 event on the same poster `.xml`. */
    var extraEventsFromScan by mutableStateOf<List<ExtractedEvent>>(emptyList())
        private set

    var screen by mutableStateOf(if (currentUser != null) Screen.SCAN else Screen.LOGIN)
        private set
    var capturedBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var form by mutableStateOf(WrapUpForm.EMPTY)
        private set
    var isSaving by mutableStateOf(false)
        private set

    /** 0.0–1.0, drives the loading bar on the Processing screen. */
    var scanProgress by mutableFloatStateOf(0f)
        private set
    var errorMessage by mutableStateOf("")
        private set
    var errorCode by mutableStateOf("")
        private set
    /** Status feedback shown after exporting or clearing the diagnostic debug log file. */
    var logStatusMessage by mutableStateOf<String?>(null)
        private set
    /** Live snapshot of phone storage used by the app and count of real events. */
    var storageUsage by mutableStateOf(StorageUsageInfo())
        private set
    /** Status feedback shown after changing or enforcing history / storage limits. */
    var retentionStatusMessage by mutableStateOf<String?>(null)
        private set
    var lastSavedEvent by mutableStateOf<EventEntity?>(null)
        private set
    var history by mutableStateOf<List<EventEntity>>(emptyList())
        private set
    var flashEnabled by mutableStateOf(false)
        private set

    /** Set when the calendar app should be opened; consumed by the UI (AppRoot). */
    var pendingCalendarIntent by mutableStateOf<Intent?>(null)
        private set

    private var scanJob: Job? = null
    private var screenBeforeSettings = Screen.SCAN
    private var calendarOpenedFromHistory = false
    private var resumeSyncAfterAuth = false
    private var forceResyncAfterAuth = false

    init {
        DebugLog.info(
            "APP",
            "Prototype started | user=${currentUser?.email ?: "signed-out"} | extractor=${extractor.name}",
        )
        viewModelScope.launch { runSelfTest() }
        observeHistory()
    }

    /**
     * Room Flow: the History list updates itself whenever the table changes
     * (new scan, "saved" status, Google Calendar sync, XML import, reseed).
     */
    private fun observeHistory() {
        viewModelScope.launch {
            try {
                eventDao.observeAll().collect { events ->
                    history = events
                    refreshStorageUsage()
                    DebugLog.ok("HISTORY", "Room emitted ${events.size} events")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.fail("HISTORY", "Could not read history: ${e.message}", e)
            }
        }
    }

    // ---------------------------------------------------------------- History & Storage Retention

    fun refreshStorageUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            val realCount = runCatching { eventDao.countRealEvents().toInt() }.getOrDefault(0)
            val usage = HistoryRetentionManager.measureStorage(appContext, realEventsCount = realCount)
            withContext(Dispatchers.Main.immediate) {
                storageUsage = usage
            }
        }
    }

    fun switchHistoryLimitMode(mode: HistoryLimitMode) {
        settings.updateHistoryLimitMode(mode)
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { enforceRetentionOnIo() }
            retentionStatusMessage = if (result.removedEventsCount > 0) {
                "Zastosowano limit: usunięto ${result.removedEventsCount} najstarszych wydarzeń z historii."
            } else {
                null
            }
        }
    }

    fun applyHistoryEventLimit(maxEvents: Int) {
        settings.updateHistoryLimitMode(HistoryLimitMode.EVENT_COUNT)
        settings.updateMaxHistoryEvents(maxEvents)
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { enforceRetentionOnIo() }
            retentionStatusMessage = when {
                result.removedEventsCount > 0 ->
                    "Zastosowano limit ($maxEvents): usunięto ${result.removedEventsCount} najstarszych wydarzeń."
                maxEvents == AppSettings.UNLIMITED_HISTORY ->
                    "Ustawiono historię wydarzeń bez limitu."
                else ->
                    "Ustawiono limit historii: maks. $maxEvents wydarzeń."
            }
        }
    }

    fun applyStorageMbLimit(maxMb: Int) {
        settings.updateHistoryLimitMode(HistoryLimitMode.STORAGE_MB)
        settings.updateMaxStorageMb(maxMb)
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { enforceRetentionOnIo() }
            retentionStatusMessage = if (result.removedEventsCount > 0) {
                "Limit $maxMb MB: usunięto ${result.removedEventsCount} najstarszych wydarzeń (zajęte: ${result.storageAfter.formattedTotal})."
            } else {
                "Ustawiono limit pamięci: maks. $maxMb MB (obecnie: ${result.storageAfter.formattedTotal})."
            }
        }
    }

    private suspend fun enforceRetentionOnIo(protectedIds: Set<Long> = emptySet()): RetentionResult {
        val result = HistoryRetentionManager.enforceLimits(
            context = appContext,
            dao = eventDao,
            settings = settings,
            protectedIds = protectedIds,
        )
        for (path in result.removedThumbnailPaths) {
            evictCachedThumbnail(path)
        }
        withContext(Dispatchers.Main.immediate) {
            storageUsage = result.storageAfter
        }
        return result
    }

    // ---------------------------------------------------------------- Google auth & Calendar OAuth

    fun onGoogleSignInStarted() {
        isSigningIn = true
        authError = null
        DebugLog.info("AUTH", "Starting Sign in with Google (Credential Manager)...")
    }

    fun onGoogleSignInResult(result: GoogleSignInResult) {
        isSigningIn = false
        when (result) {
            is GoogleSignInResult.Success -> {
                currentUser = result.user
                googleIdToken = result.idToken
                authError = null
                authStore.saveUser(result.user)
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                DebugLog.ok("AUTH", "Signed in as ${result.user.email} (${result.user.authMode})")
                screen = Screen.SCAN
                if (result.user.authMode == GoogleAuthMode.OAUTH) {
                    requestCalendarAccess()
                }
            }
            GoogleSignInResult.Cancelled -> {
                DebugLog.info("AUTH", "Google sign-in cancelled by user")
            }
            GoogleSignInResult.UseDeviceAccountPicker -> {
                // Handled directly by AppRoot launching Android's native Google Account Picker.
                isSigningIn = true
            }
            is GoogleSignInResult.Error -> {
                authError = result.message
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
                DebugLog.fail("AUTH", result.message, result.cause)
            }
        }
    }

    fun signInWithDemoGoogleAccount() {
        val demoUser = GoogleUser(
            email = "demo.user@gmail.com",
            displayName = "Demo Google User",
            authMode = GoogleAuthMode.DEMO,
        )
        currentUser = demoUser
        googleIdToken = null
        calendarAccessToken = null
        calendarAuthorized = true
        authError = null
        authStore.saveUser(demoUser)
        authStore.saveCalendarAuthorized(true)
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
        DebugLog.ok("AUTH", "Signed in with Demo Google Account (${demoUser.email})")
        screen = Screen.SCAN
    }

    fun requestCalendarAccess() {
        val user = currentUser ?: return
        if (user.isDemo) {
            calendarAuthorized = true
            authStore.saveCalendarAuthorized(true)
            DebugLog.ok("CALENDAR_AUTH", "Demo mode: Google Calendar scope simulated as granted")
            if (resumeSyncAfterAuth) {
                resumeSyncAfterAuth = false
                syncWithGoogleCalendar(forceResyncAll = forceResyncAfterAuth)
            }
            return
        }
        if (user.authMode == GoogleAuthMode.DEVICE_ACCOUNT && !GoogleAuthClient.isConfigured()) {
            // Device account without Web Client ID: request Android CalendarContract permissions
            isAuthorizingCalendar = true
            authError = null
            pendingCalendarPermissionRequest = true
            DebugLog.info("CALENDAR_AUTH", "Requesting Android Calendar permissions for device Google account")
            return
        }
        isAuthorizingCalendar = true
        authError = null
        pendingCalendarAuthRequest = true
        DebugLog.info("CALENDAR_AUTH", "Requesting OAuth scope ${AppConfig.GOOGLE_CALENDAR_SCOPE}")
    }

    fun onCalendarAuthRequestConsumed() {
        pendingCalendarAuthRequest = false
    }

    fun onCalendarPermissionRequestConsumed() {
        pendingCalendarPermissionRequest = false
    }

    fun onCalendarAuthorized(accessToken: String?) {
        isAuthorizingCalendar = false
        calendarAccessToken = accessToken
        calendarAuthorized = true
        authError = null
        authStore.saveCalendarAuthorized(true)
        DebugLog.ok("CALENDAR_AUTH", "Google Calendar OAuth granted (token=${if (accessToken != null) "ready" else "pending"})")
        if (resumeSyncAfterAuth) {
            val force = forceResyncAfterAuth
            resumeSyncAfterAuth = false
            forceResyncAfterAuth = false
            syncWithGoogleCalendar(forceResyncAll = force)
        }
    }

    fun onCalendarAuthFailed(message: String) {
        isAuthorizingCalendar = false
        resumeSyncAfterAuth = false
        forceResyncAfterAuth = false
        authError = message
        syncStatusMessage = message
        syncStatusIsError = true
        DebugLog.warn("CALENDAR_AUTH", message)
    }

    fun onCalendarPermissionsResult(granted: Boolean) {
        isAuthorizingCalendar = false
        if (granted) {
            calendarAuthorized = true
            authStore.saveCalendarAuthorized(true)
            authError = null
            DebugLog.ok("CALENDAR_AUTH", "Android Calendar permissions granted")
            if (resumeSyncAfterAuth) {
                val force = forceResyncAfterAuth
                resumeSyncAfterAuth = false
                forceResyncAfterAuth = false
                syncWithGoogleCalendar(forceResyncAll = force)
            }
        } else {
            resumeSyncAfterAuth = false
            forceResyncAfterAuth = false
            val msg = "Brak uprawnień do kalendarza – włącz uprawnienie Kalendarz, aby synchronizować bezpośrednio."
            syncStatusMessage = msg
            syncStatusIsError = true
            DebugLog.warn("CALENDAR_AUTH", msg)
        }
    }

    fun signOut() {
        val email = currentUser?.email ?: "unknown"
        scanJob?.cancel()
        scanJob = null
        authStore.clear()
        currentUser = null
        googleIdToken = null
        calendarAccessToken = null
        calendarAuthorized = false
        isSigningIn = false
        isAuthorizingCalendar = false
        isSyncingCalendar = false
        authError = null
        syncStatusMessage = null
        syncStatusIsError = false
        capturedBitmap = null
        form = WrapUpForm.EMPTY
        screen = Screen.LOGIN
        DebugLog.info("AUTH", "Signed out ($email)")
    }

    // ---------------------------------------------------------------- Google Calendar Sync & Gemini XML

    fun dismissSyncStatus() {
        syncStatusMessage = null
        syncStatusIsError = false
    }

    /**
     * Synchronizes app events in Room with the user's Google Calendar
     * (via Google Calendar REST API v3, Android CalendarContract Google account, or Demo mode).
     */
    fun syncWithGoogleCalendar(forceResyncAll: Boolean = false) {
        if (isSyncingCalendar) return

        if (!GoogleCalendarSyncManager.canSyncImmediately(appContext, currentUser, calendarAccessToken)) {
            resumeSyncAfterAuth = true
            forceResyncAfterAuth = forceResyncAll
            when (GoogleCalendarSyncManager.requiredAuthorization(currentUser)) {
                SyncAuthRequirement.OAUTH_CONSENT -> requestCalendarAccess()
                SyncAuthRequirement.CALENDAR_PERMISSION -> {
                    isAuthorizingCalendar = true
                    pendingCalendarPermissionRequest = true
                }
            }
            return
        }

        isSyncingCalendar = true
        syncStatusMessage = null
        syncStatusIsError = false

        viewModelScope.launch {
            try {
                val summary = GoogleCalendarSyncManager.syncAllEvents(
                    context = appContext,
                    dao = eventDao,
                    user = currentUser,
                    accessToken = calendarAccessToken,
                    forceResyncAll = forceResyncAll,
                )

                if (summary.authRequirement != null) {
                    calendarAccessToken = null
                    resumeSyncAfterAuth = true
                    forceResyncAfterAuth = forceResyncAll
                    if (summary.authRequirement == SyncAuthRequirement.OAUTH_CONSENT) {
                        requestCalendarAccess()
                    } else {
                        pendingCalendarPermissionRequest = true
                    }
                    return@launch
                }

                calendarAuthorized = true
                authStore.saveCalendarAuthorized(true)
                settings.recordCalendarSync(summary.timestampMillis)
                syncStatusMessage = summary.toUserMessage()
                syncStatusIsError = summary.failedCount > 0 && summary.totalProcessed == 0

                Haptics.vibrate(
                    appContext,
                    settings.vibrationEnabled,
                    if (syncStatusIsError) Haptics.Kind.ERROR else Haptics.Kind.SUCCESS,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncStatusMessage = "Błąd synchronizacji: ${e.message}"
                syncStatusIsError = true
                DebugLog.fail("GCAL_SYNC", "Unexpected sync failure: ${e.message}", e)
            } finally {
                isSyncingCalendar = false
            }
        }
    }

    /** Imports recognised events from a `.xml` file URI (e.g. returned by Gemini) and optionally syncs them. */
    fun importEventsFromXmlUri(uri: Uri) {
        if (isSyncingCalendar) return
        isSyncingCalendar = true
        syncStatusMessage = null
        syncStatusIsError = false

        viewModelScope.launch {
            try {
                val parsedEvents = withContext(Dispatchers.IO) {
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: throw ScanException.Parse("Nie można otworzyć wybranego pliku .xml.")
                    stream.use { EventXmlParser.parseStream(it, validateAll = true) }
                }
                handleImportedXmlEvents(parsedEvents, sourceLabel = "pliku .xml")
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScanException) {
                syncStatusMessage = "Błąd odczytu .xml: ${e.userMessage}"
                syncStatusIsError = true
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
                DebugLog.fail("XML_IMPORT", e.userMessage, e)
            } catch (e: Exception) {
                syncStatusMessage = "Nie udało się wczytać pliku .xml: ${e.message}"
                syncStatusIsError = true
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
                DebugLog.fail("XML_IMPORT", "XML import failed: ${e.message}", e)
            } finally {
                isSyncingCalendar = false
            }
        }
    }

    /** Loads the built-in sample Gemini `.xml` payload as debug example events (never auto-synced to real Google Calendar). */
    fun importSampleGeminiXml() {
        if (isSyncingCalendar) return
        isSyncingCalendar = true
        syncStatusMessage = null
        syncStatusIsError = false

        viewModelScope.launch {
            try {
                val parsedEvents = withContext(Dispatchers.Default) {
                    EventXmlParser.parseMultiple(MockData.SAMPLE_GEMINI_EVENTS_XML, validateAll = true)
                        .map { it.copy(sourceFormat = EventEntity.SOURCE_EXAMPLE) }
                }
                settings.updateShowExampleEvents(true)
                handleImportedXmlEvents(
                    parsedEvents = parsedEvents,
                    sourceLabel = "przykładowego pliku Gemini .xml (debug)",
                    allowAutoSync = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncStatusMessage = "Błąd importu przykładowego .xml: ${e.message}"
                syncStatusIsError = true
                DebugLog.fail("XML_IMPORT", "Sample XML import failed: ${e.message}", e)
            } finally {
                isSyncingCalendar = false
            }
        }
    }

    /**
     * Enables or disables built-in debug example events ([SeedData.ENTRIES]).
     * Turning this OFF removes all example/test events while keeping every real AI-scanned event intact.
     */
    fun setExampleEventsEnabled(enabled: Boolean) {
        settings.updateShowExampleEvents(enabled)
        viewModelScope.launch {
            try {
                if (enabled) {
                    val insertedCount = withContext(Dispatchers.IO) {
                        val existingExamples = eventDao.getAll().filter { it.isExampleEvent }
                        if (existingExamples.any { !it.date.startsWith("2027-01-") }) {
                            eventDao.deleteBySourceFormat(EventEntity.SOURCE_EXAMPLE)
                        }
                        eventDao.insertSkippingDuplicates(SeedData.ENTRIES).size
                    }
                    logStatusMessage = "Włączono przykładowe wydarzenia (+$insertedCount, styczeń 2027)."
                    DebugLog.ok("DEBUG", "Example events enabled ($insertedCount inserted)")
                } else {
                    val removedCount = withContext(Dispatchers.IO) {
                        removeAllExampleAndLegacySeedEvents()
                    }
                    logStatusMessage = "Wyłączono przykładowe wydarzenia (ukryto: $removedCount)."
                    DebugLog.info("DEBUG", "Example events disabled ($removedCount removed)")
                }
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.warn("DEBUG", "Could not toggle example events: ${e.message}", e)
            }
        }
    }

    fun toggleExampleEvents() {
        setExampleEventsEnabled(!settings.showExampleEvents)
    }

    private suspend fun handleImportedXmlEvents(
        parsedEvents: List<ExtractedEvent>,
        sourceLabel: String,
        allowAutoSync: Boolean = true,
    ) {
        val importResult = GoogleCalendarSyncManager.importExtractedEvents(eventDao, parsedEvents)
        val addedCount = importResult.insertedEvents.size
        val dupCount = importResult.skippedDuplicates

        if (allowAutoSync && addedCount > 0) {
            withContext(Dispatchers.IO) {
                enforceRetentionOnIo()
            }
        } else {
            refreshStorageUsage()
        }

        if (allowAutoSync &&
            addedCount > 0 &&
            settings.autoSyncCalendar &&
            GoogleCalendarSyncManager.canSyncImmediately(appContext, currentUser, calendarAccessToken)
        ) {
            var syncedCount = 0
            for (entity in importResult.insertedEvents) {
                val outcome = GoogleCalendarSyncManager.syncSingleEvent(
                    context = appContext,
                    dao = eventDao,
                    event = entity,
                    user = currentUser,
                    accessToken = calendarAccessToken,
                )
                if (outcome is SingleEventSyncOutcome.Synced) syncedCount++
            }
            if (syncedCount > 0) {
                settings.recordCalendarSync()
            }
            syncStatusMessage = buildString {
                append("Wczytano $addedCount wydarzeń z $sourceLabel")
                if (syncedCount > 0) append(" i zsynchronizowano ($syncedCount) z Google Calendar")
                if (dupCount > 0) append(" · pominięto duplikaty: $dupCount")
                append(".")
            }
        } else {
            syncStatusMessage = when {
                addedCount > 0 && dupCount > 0 ->
                    "Wczytano $addedCount nowych wydarzeń z $sourceLabel (pominięto duplikaty: $dupCount)."
                addedCount > 0 ->
                    "Wczytano $addedCount nowych wydarzeń z $sourceLabel."
                else ->
                    "Wszystkie wydarzenia z $sourceLabel ($dupCount) znajdują się już w aplikacji."
            }
        }
        syncStatusIsError = false
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
    }

    /** Exports all events stored in Room to a Gemini-compatible UTF-8 `.xml` file URI. */
    fun exportEventsToXmlUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val events = eventDao.getAllRealEvents().ifEmpty { eventDao.getAll() }
                    val xml = EventXmlParser.toXml(events)
                    val out = appContext.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalStateException("Nie można zapisać pliku .xml w wybranej lokalizacji.")
                    out.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(xml)
                    }
                    events.size
                }
                syncStatusMessage = "Wyeksportowano $count wydarzeń do pliku .xml."
                syncStatusIsError = false
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                DebugLog.ok("XML_EXPORT", "Exported $count events to XML")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncStatusMessage = "Błąd eksportu .xml: ${e.message}"
                syncStatusIsError = true
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
                DebugLog.fail("XML_EXPORT", "Could not export XML: ${e.message}", e)
            }
        }
    }

    /** Writes the complete persistent diagnostic log (`social_cal_debug.log`) to the user-chosen URI. */
    fun exportDebugLogToUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val charCount = withContext(Dispatchers.IO) {
                    val content = DebugLog.readFullLogText()
                    val out = appContext.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalStateException("Nie można zapisać pliku logów w wybranej lokalizacji.")
                    out.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(content)
                    }
                    content.length
                }
                logStatusMessage = "Zapisano pełne logi diagnostyczne (${charCount / 1024} KB)."
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                DebugLog.ok("LOG_EXPORT", "Exported debug log ($charCount chars) to $uri")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logStatusMessage = "Błąd zapisu logów: ${e.message}"
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
                DebugLog.fail("LOG_EXPORT", "Could not export debug log: ${e.message}", e)
            }
        }
    }

    fun clearDebugLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            DebugLog.clearAllLogs()
            val realCount = runCatching { eventDao.countRealEvents().toInt() }.getOrDefault(0)
            val usage = HistoryRetentionManager.measureStorage(appContext, realEventsCount = realCount)
            withContext(Dispatchers.Main) {
                storageUsage = usage
                logStatusMessage = "Wyczyszczono plik logów diagnostycznych."
            }
        }
    }

    // ---------------------------------------------------------------- self-test

    /** Runs once at start; results visible in Logcat (tag:EventScanner) and the debug overlay. */
    private suspend fun runSelfTest() {
        try {
            withContext(Dispatchers.IO) {
                if (AppConfig.RESEED_DATABASE_ON_START) {
                    eventDao.reseed(SeedData.ENTRIES)
                    settings.updateShowExampleEvents(true)
                    DebugLog.info("SELFTEST", "Database refilled from SeedData (RESEED_DATABASE_ON_START = true)")
                } else {
                    reconcileExampleEventsOnStartup()
                }
                enforceRetentionOnIo()
            }
            val count = eventDao.count()
            DebugLog.ok(
                "SELFTEST",
                "Room database ${EventDatabase.DB_NAME} OK ($count entries, examples=${settings.showExampleEvents})",
            )
        } catch (e: Exception) {
            DebugLog.fail("SELFTEST", "Database error: ${e.message}", e)
        }
        // PackageManager + ConnectivityManager are binder IPC calls -> keep them off the main thread
        val (calendarAvailable, online) = withContext(Dispatchers.IO) {
            CalendarHelper.isCalendarAvailable(appContext) to NetworkChecker.isOnline(appContext)
        }
        if (calendarAvailable) {
            DebugLog.ok("SELFTEST", "Calendar app available (ACTION_INSERT)")
        } else {
            DebugLog.warn("SELFTEST", "No calendar app found for ACTION_INSERT")
        }
        if (online) {
            DebugLog.ok("SELFTEST", "Network available")
        } else {
            DebugLog.warn("SELFTEST", "Offline (Gemini AI requires internet)")
        }
        if (GeminiConfig.isConfigured(settings.geminiApiKey)) {
            DebugLog.ok("SELFTEST", "Gemini API key configured (${settings.geminiModel})")
        } else {
            DebugLog.warn("SELFTEST", "No GEMINI_API_KEY set yet -> configure in Ustawienia or local.properties")
        }
    }

    private fun checkOnline(): Boolean =
        if (extractor.requiresNetwork) {
            NetworkChecker.isOnline(appContext)
        } else {
            AppConfig.SIMULATED_ERROR != SimulatedError.NO_NETWORK
        }

    // ---------------------------------------------------------------- scanning

    fun onPhotoCaptured(bitmap: Bitmap) {
        if (screen == Screen.PROCESSING) return
        capturedBitmap = bitmap
        extraEventsFromScan = emptyList()
        scanProgress = ScanPipeline.Progress.START
        screen = Screen.PROCESSING
        DebugLog.ok("CAPTURE", "Photo captured (${bitmap.width}x${bitmap.height})")

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            try {
                val jpeg = withContext(Dispatchers.Default) { ImageCompressor.compress(bitmap) }
                DebugLog.ok(
                    "COMPRESS",
                    "JPEG ${jpeg.size / 1024} KB (max ${AppConfig.IMAGE_MAX_DIMENSION_PX}px, quality ${AppConfig.IMAGE_JPEG_QUALITY})",
                )
                scanProgress = ScanPipeline.Progress.COMPRESS
                val event = pipeline.process(jpeg) { progress -> scanProgress = progress }
                delay(300) // let the user see 100 %
                form = WrapUpForm.from(event)
                screen = Screen.WRAP_UP
                DebugLog.ok("PIPELINE", "Scan finished without errors -> Wrap up")
            } catch (e: CancellationException) {
                DebugLog.warn("PIPELINE", "Scan cancelled")
                throw e
            } catch (e: ScanException) {
                showError(e)
            } catch (e: Exception) {
                showError(ScanException.Unknown(e))
            }
        }
    }

    fun onCaptureFailed(error: Throwable) {
        showError(ScanException.CameraFailure("Could not take a photo: ${error.message}", error))
    }

    private fun cancelProcessing() {
        scanJob?.cancel()
        scanJob = null
        screen = Screen.SCAN
    }

    // ---------------------------------------------------------------- wrap up

    fun updateForm(transform: (WrapUpForm) -> WrapUpForm) {
        form = transform(form)
    }

    /**
     * "Add to calendar": validate -> save in Room -> sync directly with Google Calendar when
     * auto-sync is authorized, otherwise hand off to the system calendar app (`ACTION_INSERT`).
     */
    fun addToCalendar() {
        if (isSaving) return
        val event = try {
            EventValidator.validate(form.toExtractedEvent())
        } catch (e: ScanException) {
            showError(e)
            return
        }
        DebugLog.ok("FORM", "Wrap up form is valid")

        isSaving = true
        val bitmap = capturedBitmap
        val extraEvents = extraEventsFromScan
        viewModelScope.launch {
            try {
                val thumbnailPath = withContext(Dispatchers.IO) { saveThumbnail(bitmap) }
                val draft = EventEntity.fromExtracted(event, thumbnailPath = thumbnailPath)
                val entity = draft.copy(id = eventDao.insert(draft))
                DebugLog.ok("DATABASE", "Event #${entity.id} stored")

                // If Gemini returned multiple <event> items in the same .xml file, import the remaining ones too
                val extraEntities = if (extraEvents.isNotEmpty()) {
                    GoogleCalendarSyncManager.importExtractedEvents(eventDao, extraEvents).insertedEvents
                } else {
                    emptyList()
                }
                extraEventsFromScan = emptyList()

                // Enforce user-configured event count / storage MB limit, removing the oldest event(s) if overflowed
                val newlyAddedIds = buildSet {
                    add(entity.id)
                    extraEntities.forEach { add(it.id) }
                }
                withContext(Dispatchers.IO) {
                    enforceRetentionOnIo(protectedIds = newlyAddedIds)
                }

                lastSavedEvent = entity
                calendarOpenedFromHistory = false

                if (settings.autoSyncCalendar &&
                    AppConfig.SIMULATED_ERROR != SimulatedError.NO_CALENDAR_APP &&
                    GoogleCalendarSyncManager.canSyncImmediately(appContext, currentUser, calendarAccessToken)
                ) {
                    when (val outcome = GoogleCalendarSyncManager.syncSingleEvent(
                        context = appContext,
                        dao = eventDao,
                        event = entity,
                        user = currentUser,
                        accessToken = calendarAccessToken,
                    )) {
                        is SingleEventSyncOutcome.Synced -> {
                            for (extra in extraEntities) {
                                GoogleCalendarSyncManager.syncSingleEvent(
                                    context = appContext,
                                    dao = eventDao,
                                    event = extra,
                                    user = currentUser,
                                    accessToken = calendarAccessToken,
                                )
                            }
                            lastSavedEvent = outcome.event
                            calendarAuthorized = true
                            authStore.saveCalendarAuthorized(true)
                            settings.recordCalendarSync()
                            val extraSuffix = if (extraEntities.isNotEmpty()) " (+${extraEntities.size} z .xml)" else ""
                            syncStatusMessage = "Zsynchronizowano '${outcome.event.title}'$extraSuffix z ${outcome.backend}."
                            syncStatusIsError = false
                            Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                            screen = Screen.SUCCESS
                            DebugLog.ok("FLOW", "Full flow finished with direct Google Calendar sync")
                            return@launch
                        }
                        else -> {
                            DebugLog.warn("GCAL_SYNC", "Direct sync unavailable, falling back to ACTION_INSERT")
                        }
                    }
                }

                requestCalendarInsert(entity)
            } catch (e: ScanException) {
                showError(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError(ScanException.Database("Could not store the event: ${e.message}", e))
            } finally {
                isSaving = false
            }
        }
    }

    // ---------------------------------------------------------------- calendar

    private fun requestCalendarInsert(event: EventEntity) {
        if (AppConfig.SIMULATED_ERROR == SimulatedError.NO_CALENDAR_APP) {
            throw ScanException.CalendarUnavailable("Simulated: no calendar app installed.")
        }
        pendingCalendarIntent = CalendarHelper.buildInsertIntent(event)
        DebugLog.info("CALENDAR", "Opening system calendar (ACTION_INSERT) for event #${event.id}")
    }

    fun onCalendarIntentConsumed() {
        pendingCalendarIntent = null
    }

    fun onCalendarLaunchFailed(error: Throwable) {
        showError(ScanException.CalendarUnavailable("No calendar app found on this device.", error))
    }

    /**
     * Called when the user comes back from the calendar app.
     * Note: ACTION_INSERT does not tell us whether the user pressed "Save",
     * so the prototype treats returning as "saved" (logged as INFO).
     */
    fun onCalendarResult(resultCode: Int) {
        val event = lastSavedEvent ?: return
        DebugLog.info("CALENDAR", "Back from calendar app (resultCode=$resultCode) – ACTION_INSERT gives no confirmation, assuming saved")
        viewModelScope.launch {
            try {
                val updated = eventDao.markSaved(event.id, true) > 0
                if (updated) {
                    DebugLog.ok("DATABASE", "Event #${event.id} marked as saved")
                } else {
                    DebugLog.warn("DATABASE", "Event #${event.id} not found when marking as saved")
                }
                lastSavedEvent = event.copy(saved = true)
            } catch (e: Exception) {
                DebugLog.fail("DATABASE", "Could not mark event as saved: ${e.message}", e)
            }
            if (!calendarOpenedFromHistory) {
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                screen = Screen.SUCCESS
                DebugLog.ok("FLOW", "Full flow finished without errors (capture -> extract -> calendar -> DB)")
            }
        }
    }

    fun addToCalendarFromHistory(event: EventEntity) {
        lastSavedEvent = event
        calendarOpenedFromHistory = true

        if (settings.autoSyncCalendar &&
            AppConfig.SIMULATED_ERROR != SimulatedError.NO_CALENDAR_APP &&
            GoogleCalendarSyncManager.canSyncImmediately(appContext, currentUser, calendarAccessToken)
        ) {
            viewModelScope.launch {
                when (val outcome = GoogleCalendarSyncManager.syncSingleEvent(
                    context = appContext,
                    dao = eventDao,
                    event = event,
                    user = currentUser,
                    accessToken = calendarAccessToken,
                )) {
                    is SingleEventSyncOutcome.Synced -> {
                        lastSavedEvent = outcome.event
                        settings.recordCalendarSync()
                        syncStatusMessage = "Zsynchronizowano '${outcome.event.title}' z ${outcome.backend}."
                        syncStatusIsError = false
                        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                    }
                    else -> {
                        try {
                            requestCalendarInsert(event)
                        } catch (e: ScanException) {
                            showError(e)
                        }
                    }
                }
            }
            return
        }

        try {
            requestCalendarInsert(event)
        } catch (e: ScanException) {
            showError(e)
        }
    }

    /**
     * Deletes a recognised user/AI event from Room, cleans up its saved thumbnail file,
     * and (best-effort) removes it from Google Calendar if it was already synced.
     */
    fun deleteEvent(event: EventEntity) {
        if (event.isExampleEvent) return
        viewModelScope.launch {
            try {
                val removedRemote = withContext(Dispatchers.IO) {
                    eventDao.deleteById(event.id)
                    event.thumbnailPath?.takeIf { it.isNotBlank() }?.let { path ->
                        runCatching { File(path).delete() }
                    }
                    if (event.isSyncedWithGoogle) {
                        GoogleCalendarSyncManager.deleteRemoteEventIfSynced(
                            context = appContext,
                            event = event,
                            accessToken = calendarAccessToken,
                        )
                    } else {
                        false
                    }
                }
                evictCachedThumbnail(event.thumbnailPath)
                if (lastSavedEvent?.id == event.id) {
                    lastSavedEvent = null
                }
                syncStatusMessage = if (removedRemote) {
                    "Usunięto „${event.title}” z aplikacji i Kalendarza Google."
                } else {
                    "Usunięto wydarzenie „${event.title}”."
                }
                syncStatusIsError = false
                Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
                DebugLog.ok("DELETE", "Deleted recognised event #${event.id} '${event.title}' (remoteDeleted=$removedRemote)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.fail("DELETE", "Could not delete event #${event.id}: ${e.message}", e)
            }
        }
    }

    /** Discards the currently scanned event on the Wrap-Up screen without saving it. */
    fun discardScannedEvent() {
        capturedBitmap = null
        extraEventsFromScan = emptyList()
        form = WrapUpForm.EMPTY
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.TAP)
        DebugLog.info("WRAP_UP", "Discarded recognised event before saving")
        screen = Screen.SCAN
    }

    // ---------------------------------------------------------------- navigation

    fun openCamera() {
        screen = Screen.CAMERA
    }

    fun openHistory() {
        screen = Screen.HISTORY
    }

    fun openCalendarTab() {
        screen = Screen.CALENDAR
    }

    fun openSettings() {
        if (screen != Screen.SETTINGS) screenBeforeSettings = screen
        retentionStatusMessage = null
        refreshStorageUsage()
        screen = Screen.SETTINGS
    }

    fun goHome() {
        screen = Screen.SCAN
    }

    fun scanNext() {
        capturedBitmap = null
        form = WrapUpForm.EMPTY
        screen = Screen.SCAN
    }

    fun dismissError() {
        logStatusMessage = null
        screen = Screen.SCAN
    }

    fun toggleFlash() {
        flashEnabled = !flashEnabled
        DebugLog.info("CAMERA", "Flash ${if (flashEnabled) "ON" else "OFF"}")
    }

    fun goBack() {
        when (screen) {
            Screen.PROCESSING -> cancelProcessing()
            Screen.SETTINGS -> screen = Screen.SCAN
            Screen.LOGIN, Screen.SCAN -> Unit
            else -> screen = Screen.SCAN
        }
    }

    // ---------------------------------------------------------------- debug (TEMPORARY)

    private var debugErrorIndex = 0

    /** Called by the temporary debug button. Each call shows the next error type. */
    fun triggerDebugError() {
        val errors = listOf(
            ScanException.NoNetwork(),
            ScanException.Llm("DEBUG: simulated model API error (HTTP 500)."),
            ScanException.Timeout(AppConfig.EXTRACTOR_TIMEOUT_MS),
            ScanException.Parse("DEBUG: the model response is not valid JSON."),
            ScanException.Validation("DEBUG: event name is missing."),
            ScanException.CalendarUnavailable("DEBUG: no calendar app found on this device."),
            ScanException.CameraFailure("DEBUG: could not take a photo."),
        )
        val error = errors[debugErrorIndex % errors.size]
        debugErrorIndex++
        DebugLog.warn("DEBUG", "Test error button pressed -> ${error.code}")
        showError(error)
    }

    // ---------------------------------------------------------------- helpers

    private fun showError(error: ScanException) {
        errorCode = error.code
        errorMessage = error.userMessage
        DebugLog.fail(error.code, error.userMessage, error)
        Haptics.vibrate(appContext, settings.vibrationEnabled, Haptics.Kind.ERROR)
        screen = Screen.ERROR
    }

    /**
     * Persists Gemini's `.xml` response and checks for multi-event posters completely off the UI
     * thread on [Dispatchers.IO] (also caps archived `.xml` snapshots so storage stays bounded).
     */
    private fun persistGeminiResponseXml(xmlContent: String) {
        val dir = File(appContext.filesDir, "gemini_xml")
        val latestFile = File(dir, "latest_gemini_event.xml")
        val archiveFile = File(dir, "gemini_${System.currentTimeMillis()}.xml")
        lastGeminiXmlPath = latestFile.absolutePath

        viewModelScope.launch(Dispatchers.IO) {
            val parsedList = runCatching { EventXmlParser.parseMultiple(xmlContent, validateAll = true) }.getOrNull()
            val extras = if (parsedList != null && parsedList.size > 1) parsedList.drop(1) else emptyList()
            withContext(Dispatchers.Main.immediate) {
                extraEventsFromScan = extras
            }

            try {
                dir.mkdirs()
                latestFile.writeText(xmlContent, Charsets.UTF_8)
                archiveFile.writeText(xmlContent, Charsets.UTF_8)
                pruneOldXmlArchives(dir)
                val eventCount = parsedList?.size ?: 0
                if (eventCount > 1) {
                    DebugLog.ok("GEMINI_XML", "Saved ${latestFile.name} ($eventCount events recognized on photo)")
                } else {
                    DebugLog.ok("GEMINI_XML", "Saved ${latestFile.name} (${xmlContent.length} chars)")
                }
            } catch (e: Exception) {
                DebugLog.warn("GEMINI_XML", "Could not persist Gemini .xml file: ${e.message}")
            }
        }
    }

    private fun pruneOldXmlArchives(dir: File) {
        val maxArchives = 30
        val archives = dir.listFiles { file ->
            file.isFile && file.name.startsWith("gemini_") && file.name.endsWith(".xml")
        } ?: return
        if (archives.size <= maxArchives) return
        archives.sortByDescending { it.lastModified() }
        for (i in maxArchives until archives.size) {
            runCatching { archives[i].delete() }
        }
    }

    private suspend fun reconcileExampleEventsOnStartup() {
        if (settings.showExampleEvents) {
            val hasOutdatedExampleDates = eventDao.getAll()
                .any { it.isExampleEvent && !it.date.startsWith("2027-01-") }
            if (hasOutdatedExampleDates) {
                eventDao.deleteBySourceFormat(EventEntity.SOURCE_EXAMPLE)
            }
            eventDao.insertSkippingDuplicates(SeedData.ENTRIES)
            settings.markLegacySeedCleaned()
        } else {
            val removed = removeAllExampleAndLegacySeedEvents()
            if (removed > 0) {
                DebugLog.info("DATABASE", "Cleaned $removed example/seed events on startup (showExampleEvents = false)")
            }
        }
    }

    /**
     * Deletes all rows tagged [EventEntity.SOURCE_EXAMPLE] plus (on first upgrade from older builds)
     * any untagged rows matching [SeedData.LEGACY_EXAMPLE_SIGNATURES] without a photo thumbnail.
     */
    private suspend fun removeAllExampleAndLegacySeedEvents(): Int {
        var removed = eventDao.deleteBySourceFormat(EventEntity.SOURCE_EXAMPLE)
        if (!settings.legacySeedCleaned) {
            for (row in eventDao.getAll()) {
                if (row.thumbnailPath == null &&
                    Triple(row.title, row.date, row.location) in SeedData.LEGACY_EXAMPLE_SIGNATURES
                ) {
                    removed += eventDao.deleteById(row.id)
                }
            }
            settings.markLegacySeedCleaned()
        }
        return removed
    }

    private fun saveThumbnail(bitmap: Bitmap?): String? {
        if (bitmap == null) return null
        return try {
            val dir = File(appContext.filesDir, "thumbnails").apply { mkdirs() }
            val file = File(dir, "thumb_${System.currentTimeMillis()}.jpg")
            val scaled = ImageCompressor.scaleDown(bitmap, AppConfig.THUMBNAIL_MAX_DIMENSION_PX)
            try {
                FileOutputStream(file).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
            DebugLog.ok("THUMBNAIL", "Saved ${file.name}")
            file.absolutePath
        } catch (e: Exception) {
            DebugLog.warn("THUMBNAIL", "Could not save thumbnail: ${e.message}")
            null
        }
    }
}
