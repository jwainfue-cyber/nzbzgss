package com.example.xapp

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ThreadLocalRandom
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

class XAppHybridAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scanJob: Job? = null
    private var stateCollectorJob: Job? = null
    @Volatile
    private var isProcessingStep = false
    private var lastScanScheduledAt = 0L

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var pillDotView: View? = null
    private var pillTextView: TextView? = null
    private var pillPauseBtn: TextView? = null
    private var currentForegroundPkg: String = ""

    // Per-run progress guards
    private var activeRunId: Long = -1L
    private var nameFilledInRun = false
    private var dobFilledInRun = false
    private var useEmailTappedInRun = false
    private var languageSelectedInRun = false
    private var followTappedCountInRun = 0
    private var interestTapAttemptsInRun = 0
    private var completedReportedForRun = false
    private val lastActionTimestamps = HashMap<String, Long>()
    private val tappedLabelsThisScreen = LinkedHashSet<String>()
    private var lastInterestSignature = ""

    private val qwertyAdj = mapOf(
        'q' to "wa", 'w' to "qase", 'e' to "wsrd", 'r' to "edft", 't' to "rfgy",
        'y' to "tghu", 'u' to "yhji", 'i' to "ujko", 'o' to "iklp", 'p' to "ol",
        'a' to "qwsz", 's' to "qwedxz", 'd' to "wersfc", 'f' to "ertdgv", 'g' to "rtyfhb",
        'h' to "tyugjn", 'j' to "yuihkm", 'k' to "uiojlm", 'l' to "iopk",
        'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb", 'b' to "vghn",
        'n' to "bhjm", 'm' to "njk"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        XAppHybridController.ensureLoaded(this)
        XAppHybridController.updateServiceConnected(true)
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager

        stateCollectorJob?.cancel()
        stateCollectorJob = serviceScope.launch {
            XAppHybridController.state.collectLatest { st ->
                syncRunId(st.runId)
                refreshOverlayAppearance(st)
                if (currentForegroundPkg == XAppHybridController.X_PACKAGE_NAME &&
                    st.isEnabled &&
                    !st.isPaused &&
                    !isProcessingStep
                ) {
                    scheduleScan(160L)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) {
            currentForegroundPkg = pkg
        }
        val state = XAppHybridController.state.value
        if (pkg != XAppHybridController.X_PACKAGE_NAME) {
            if (pkg.isNotBlank() && pkg != packageName && overlayView != null) {
                hideOverlayPill()
            }
            return
        }
        if (state.isEnabled && state.showFloatingPill) {
            ensureOverlayPill()
            refreshOverlayAppearance(state)
        } else {
            hideOverlayPill()
        }

        if (!state.isEnabled || state.isPaused || isProcessingStep) return
        val now = System.currentTimeMillis()
        val minInterval = if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 180L else 360L
        if (now - lastScanScheduledAt >= minInterval) {
            scheduleScan(if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 220L else 340L)
        }
    }

    override fun onInterrupt() {
        scanJob?.cancel()
        isProcessingStep = false
    }

    override fun onDestroy() {
        hideOverlayPill()
        stateCollectorJob?.cancel()
        scanJob?.cancel()
        serviceScope.cancel()
        XAppHybridController.updateServiceConnected(false)
        super.onDestroy()
    }

    private fun syncRunId(runId: Long) {
        if (activeRunId != runId) {
            activeRunId = runId
            nameFilledInRun = false
            dobFilledInRun = false
            useEmailTappedInRun = false
            languageSelectedInRun = false
            followTappedCountInRun = 0
            interestTapAttemptsInRun = 0
            completedReportedForRun = false
            lastActionTimestamps.clear()
            tappedLabelsThisScreen.clear()
            lastInterestSignature = ""
        }
    }

    private fun scheduleScan(delayMs: Long) {
        lastScanScheduledAt = System.currentTimeMillis()
        scanJob?.cancel()
        scanJob = serviceScope.launch {
            delay(delayMs)
            runSingleAutomationPass()
        }
    }

    private suspend fun runSingleAutomationPass() {
        if (isProcessingStep) return
        val state = XAppHybridController.state.value
        syncRunId(state.runId)
        if (!state.isEnabled || state.isPaused) return

        val roots = collectTwitterRoots()
        if (roots.isEmpty()) return

        isProcessingStep = true
        var followUpDelayMs: Long? = null
        try {
            val allNodes = ArrayList<AccessibilityNodeInfo>(128)
            for (r in roots) {
                collectNodesDfs(r, allNodes)
            }
            if (allNodes.isEmpty()) return

            val pageTexts = allNodes.mapNotNull { n ->
                val t = nodeDisplayText(n)
                if (t.isBlank()) null else t
            }
            val joinedLower = pageTexts.joinToString(" | ").lowercase()

            // 1) Captcha / Arkose human verification — never tamper
            if (isCaptchaOrChallengeScreen(joinedLower)) {
                XAppHybridController.updateStatus("Manual: Captcha সমাধান করুন", waitingForManual = true)
                return
            }

            // 2) Check strictly manual user screens first (OTP, Password, Username)
            if (isOtpScreen(allNodes, joinedLower)) {
                if (state.manualOtp) {
                    XAppHybridController.updateStatus("Manual: OTP কোড বসিয়ে Continue চাপুন", waitingForManual = true)
                }
                return
            }

            if (isPasswordScreen(allNodes, joinedLower)) {
                if (state.manualPassword) {
                    XAppHybridController.updateStatus("Manual: Password বসিয়ে Continue চাপুন", waitingForManual = true)
                }
                return
            }

            if (isUsernameScreen(allNodes, joinedLower)) {
                if (state.manualUsername) {
                    XAppHybridController.updateStatus("Manual: Username বসিয়ে Continue চাপুন", waitingForManual = true)
                }
                return
            }

            // 3) Birthday / Date picker screen ("When's your birthday?" or modal DatePicker)
            if (state.autoNameAndDob && !dobFilledInRun && handleDatePickerIfPresent(allNodes, joinedLower, state)) {
                followUpDelayMs = randRange(300, 520)
                return
            }

            // 4) New X wizard standalone "What's your name?" screen
            if (isStandaloneNameScreen(allNodes, joinedLower)) {
                if (handleStandaloneNameScreen(allNodes, state)) {
                    followUpDelayMs = randRange(320, 560)
                }
                return
            }

            // 5) New X wizard standalone Email entry screen ("What's your email?")
            if (isStandaloneMailScreen(allNodes, joinedLower)) {
                if (state.manualMail) {
                    XAppHybridController.updateStatus("Manual: Mail বসিয়ে Continue চাপুন", waitingForManual = true)
                }
                return
            }

            // 6) Classic "Create your account" — Summary confirmation ("Sign up") vs Form ("Name", "Mail", "DOB")
            if (joinedLower.contains("create your account")) {
                val editFields = allNodes.filter { isVisibleEditableText(it) }
                val signUpBtn = findClickableByExactText(allNodes, listOf("sign up", "create account"))
                if (editFields.isEmpty() && signUpBtn != null) {
                    if (state.autoCustomizeAndSignUp && canThrottle("signup_confirm", 1800L)) {
                        XAppHybridController.updateStatus("Auto: Sign up কনফার্ম করছে...", waitingForManual = false)
                        delay(randRange(420, 820))
                        humanGestureTap(signUpBtn)
                        followUpDelayMs = randRange(420, 720)
                    }
                    return
                }
                if (editFields.isNotEmpty()) {
                    if (handleCreateAccountForm(allNodes, editFields, state)) {
                        followUpDelayMs = randRange(260, 480)
                    }
                    return
                }
            }

            // 7) "Customize your experience"
            if (joinedLower.contains("customize your experience") ||
                joinedLower.contains("track where you see x content")
            ) {
                if (state.autoCustomizeAndSignUp && canThrottle("customize_next", 1600L)) {
                    val nextBtn = findClickableByExactText(allNodes, listOf("next", "continue"))
                    if (nextBtn != null && nextBtn.isEnabled) {
                        XAppHybridController.updateStatus("Auto: Customize Next...", waitingForManual = false)
                        delay(randRange(450, 880))
                        humanGestureTap(nextBtn)
                        followUpDelayMs = randRange(400, 700)
                    }
                }
                return
            }

            // 8) Onboarding flows (Profile photo, Notifications/Contacts skip, Languages, Interests, Follow, Privacy)
            if (state.autoOnboardingAndPrivacy) {
                if (handleOnboardingScreens(allNodes, joinedLower)) {
                    followUpDelayMs = randRange(320, 620)
                    return
                }
            }

            // 9) Welcome / Landing ("See what's happening" -> Email icon or "Create account")
            if (state.autoWelcomeAndButtons && isWelcomeScreen(allNodes, joinedLower)) {
                val createBtn = findClickableByExactText(allNodes, listOf("create account"))
                if (createBtn != null && createBtn.isEnabled && canThrottle("welcome_create", 2000L)) {
                    XAppHybridController.updateStatus("Auto: Create account ট্যাপ করছে...", waitingForManual = false)
                    delay(randRange(450, 900))
                    humanGestureTap(createBtn)
                    followUpDelayMs = randRange(420, 750)
                    return
                }
                val emailIconBtn = findWelcomeEmailIconButton(allNodes)
                if (emailIconBtn != null && emailIconBtn.isEnabled && canThrottle("welcome_email_icon", 2400L)) {
                    XAppHybridController.updateStatus("Auto: Email দিয়ে শুরু করছে...", waitingForManual = false)
                    delay(randRange(450, 880))
                    humanGestureTap(emailIconBtn)
                    followUpDelayMs = randRange(450, 780)
                    return
                }
            }

            // 10) Home timeline reached
            if (!completedReportedForRun && isHomeFeedReached(allNodes, joinedLower)) {
                completedReportedForRun = true
                XAppHybridController.markRunCompleted(this)
                return
            }

            // Fallback: handle Mail field waiting if user is on phone/email edit screen
            val edits = allNodes.filter { isVisibleEditableText(it) }
            if (state.manualMail && edits.any { isMailOrPhoneNode(it) }) {
                XAppHybridController.updateStatus("Manual: Mail বসিয়ে Continue চাপুন", waitingForManual = true)
            }
        } finally {
            isProcessingStep = false
            val nextDelay = followUpDelayMs
            if (nextDelay != null && currentForegroundPkg == XAppHybridController.X_PACKAGE_NAME) {
                scheduleScan(nextDelay)
            }
        }
    }

    private suspend fun handleStandaloneNameScreen(
        allNodes: List<AccessibilityNodeInfo>,
        state: XAppHybridUiState
    ): Boolean {
        val edits = allNodes.filter { isVisibleEditableText(it) }
        val nameNode = edits.firstOrNull() ?: return false
        val curName = actualTextExcludingHint(nameNode)

        if (state.autoNameAndDob && curName.isBlank() && !nameFilledInRun && canThrottle("type_name", 3500L)) {
            XAppHybridController.updateStatus("Auto: Name (${state.generatedName}) লিখছে...", waitingForManual = false)
            val ok = humanTypeIntoNode(
                node = nameNode,
                targetText = state.generatedName,
                allowTypo = state.humanTypoAndSpeed
            )
            if (ok) {
                nameFilledInRun = true
                delay(randRange(320, 580))
            }
            return ok
        }

        if (curName.isNotBlank()) {
            nameFilledInRun = true
        }

        if (state.autoWelcomeAndButtons || state.autoNameAndDob) {
            val contBtn = findClickableByExactText(allNodes, listOf("continue", "next"))
            if (contBtn != null && contBtn.isEnabled && curName.isNotBlank() && canThrottle("name_continue", 1800L)) {
                XAppHybridController.updateStatus("Auto: Name Continue...", waitingForManual = false)
                delay(randRange(380, 720))
                humanGestureTap(contBtn)
                return true
            }
        }
        return false
    }

    private suspend fun handleCreateAccountForm(
        allNodes: List<AccessibilityNodeInfo>,
        editFields: List<AccessibilityNodeInfo>,
        state: XAppHybridUiState
    ): Boolean {
        if (state.autoNameAndDob) {
            val nameNode = findNameField(editFields)
            if (nameNode != null) {
                val curName = actualTextExcludingHint(nameNode)
                if (curName.isBlank() && !nameFilledInRun && canThrottle("type_name", 3500L)) {
                    XAppHybridController.updateStatus("Auto: Name লিখছে...", waitingForManual = false)
                    val ok = humanTypeIntoNode(
                        node = nameNode,
                        targetText = state.generatedName,
                        allowTypo = state.humanTypoAndSpeed
                    )
                    if (ok) {
                        nameFilledInRun = true
                        delay(randRange(260, 520))
                    }
                    return ok
                } else if (curName.isNotBlank()) {
                    nameFilledInRun = true
                }
            }
        }

        // Optionally switch Phone -> Email once so the Mail field is ready for manual typing
        if (state.autoSwitchToEmailTab && !useEmailTappedInRun) {
            val switchEmailBtn = findClickableByExactText(allNodes, listOf("use email instead"))
            if (switchEmailBtn != null && canThrottle("use_email_instead", 2500L)) {
                XAppHybridController.updateStatus("Auto: Email মোড অন করছে...", waitingForManual = false)
                delay(randRange(240, 480))
                if (humanGestureTap(switchEmailBtn)) {
                    useEmailTappedInRun = true
                    delay(randRange(280, 500))
                    return true
                }
                return false
            }
        }

        // Fill DOB if empty
        if (state.autoNameAndDob && !dobFilledInRun) {
            val dobNode = findDobField(allNodes, editFields)
            if (dobNode != null) {
                val dobText = actualTextExcludingHint(dobNode)
                if (dobText.isBlank() && canThrottle("open_dob", 2500L)) {
                    XAppHybridController.updateStatus("Auto: Date of birth খুলছে...", waitingForManual = false)
                    delay(randRange(260, 520))
                    humanGestureTap(dobNode)
                    return true
                } else if (looksLikeFilledDob(dobText)) {
                    dobFilledInRun = true
                }
            }
        }

        // Name & DOB ready — wait strictly for user to enter Mail manually!
        if (state.manualMail) {
            XAppHybridController.updateStatus(
                "Manual: Mail বসিয়ে Next চাপুন (Name & DOB Ready)",
                waitingForManual = true
            )
        }
        return false
    }

    private data class ParsedDateReadout(val year: Int, val month: Int, val day: Int)

    private suspend fun handleDatePickerIfPresent(
        allNodes: List<AccessibilityNodeInfo>,
        joinedLower: String,
        state: XAppHybridUiState
    ): Boolean {
        val numberPickers = allNodes.filter {
            val cls = it.className?.toString().orEmpty()
            cls.contains("NumberPicker", ignoreCase = true) && it.isVisibleToUser
        }
        val confirmBtn = findClickableByExactText(
            allNodes,
            listOf("continue", "next", "done", "ok", "confirm", "set")
        )
        val isBirthdayWizard = joinedLower.contains("when's your birthday") ||
            joinedLower.contains("your birthday won't be shown")
        val isDateDialog = numberPickers.size >= 3 ||
            isBirthdayWizard ||
            (joinedLower.contains("date of birth") && confirmBtn != null &&
                XAppHybridController.MONTHS_SHORT.any { joinedLower.contains(it.lowercase()) })

        if (!isDateDialog) return false

        XAppHybridController.updateStatus(
            "Auto: DOB (${XAppHybridController.formatDobDisplay(state.dobYear, state.dobMonth, state.dobDay)}) বসাচ্ছে...",
            waitingForManual = false
        )

        val sortedPickers = numberPickers.sortedBy {
            Rect().apply { it.getBoundsInScreen(this) }.left
        }

        if (sortedPickers.size >= 3) {
            for (picker in sortedPickers.take(3)) {
                val currentVal = readNumberPickerText(picker)
                when {
                    parseMonthIndex(currentVal) > 0 -> {
                        adjustWheelToTarget(
                            picker = picker,
                            targetIndex = state.dobMonth,
                            parseValue = ::parseMonthIndex,
                            maxSteps = 14
                        )
                    }
                    currentVal.toIntOrNull()?.let { it in 1900..2035 } == true -> {
                        adjustWheelToTarget(
                            picker = picker,
                            targetIndex = state.dobYear,
                            parseValue = { s -> s.trim().toIntOrNull() ?: -1 },
                            maxSteps = 45
                        )
                    }
                    currentVal.toIntOrNull()?.let { it in 1..31 } == true -> {
                        adjustWheelToTarget(
                            picker = picker,
                            targetIndex = state.dobDay,
                            parseValue = { s -> s.trim().toIntOrNull() ?: -1 },
                            maxSteps = 32
                        )
                    }
                }
            }
        } else {
            // Custom / Compose 3-column birthday wheel (as on "When's your birthday?")
            adjustBirthdayColumnsWithReadout(allNodes, state)
        }

        delay(randRange(260, 480))
        val freshNodes = collectCurrentTwitterNodes()
        val liveReadout = parseDateReadout(freshNodes.ifEmpty { allNodes })
        val currentYearNow = Calendar.getInstance().get(Calendar.YEAR)
        val isAdultReady = liveReadout == null || liveReadout.year <= currentYearNow - 19

        if (!isAdultReady) {
            // Keep adjusting until adult DOB is confirmed on live readout
            return true
        }

        val doneBtn = findClickableByExactText(
            freshNodes.ifEmpty { allNodes },
            listOf("continue", "next", "done", "ok", "confirm", "set")
        )
        if (doneBtn != null && doneBtn.isEnabled && canThrottle("dob_done", 1500L)) {
            humanGestureTap(doneBtn)
            dobFilledInRun = true
            delay(randRange(380, 650))
            return true
        }
        // Inline picker inside "Create your account" form without a standalone confirm button
        if (joinedLower.contains("create your account")) {
            dobFilledInRun = true
            return false
        }
        return true
    }

    private suspend fun adjustBirthdayColumnsWithReadout(
        initialNodes: List<AccessibilityNodeInfo>,
        state: XAppHybridUiState
    ) {
        val (dayCol, monthCol, yearCol) = detectBirthdayColumnBounds(initialNodes) ?: return

        // 1) Adjust Year first (most critical for adult age check)
        adjustColumnViaSwipe(
            colRect = yearCol,
            targetValue = state.dobYear,
            maxSteps = 20,
            readCurrent = { nodes -> parseDateReadout(nodes)?.year ?: -1 },
            defaultSwipeDownToDecrease = true
        )

        // 2) Adjust Month
        adjustColumnViaSwipe(
            colRect = monthCol,
            targetValue = state.dobMonth,
            maxSteps = 14,
            readCurrent = { nodes -> parseDateReadout(nodes)?.month ?: -1 },
            defaultSwipeDownToDecrease = true
        )

        // 3) Adjust Day
        adjustColumnViaSwipe(
            colRect = dayCol,
            targetValue = state.dobDay,
            maxSteps = 18,
            readCurrent = { nodes -> parseDateReadout(nodes)?.day ?: -1 },
            defaultSwipeDownToDecrease = true
        )
    }

    private suspend fun adjustColumnViaSwipe(
        colRect: Rect,
        targetValue: Int,
        maxSteps: Int,
        readCurrent: (List<AccessibilityNodeInfo>) -> Int,
        defaultSwipeDownToDecrease: Boolean
    ) {
        if (colRect.isEmpty) return
        var swipeDownIncreases = !defaultSwipeDownToDecrease
        for (step in 0 until maxSteps) {
            val nodes = collectCurrentTwitterNodes()
            val cur = readCurrent(nodes)
            if (cur <= 0 || cur == targetValue) break

            val diff = targetValue - cur
            val absDiff = abs(diff)
            // If need larger value: swipe opposite of decrease direction
            val swipeDown = if (diff > 0) swipeDownIncreases else !swipeDownIncreases

            val colHeight = colRect.height().coerceAtLeast(180).toFloat()
            val dist = when {
                absDiff >= 10 -> (colHeight * 0.56f).coerceIn(170f, 360f)
                absDiff >= 5 -> (colHeight * 0.40f).coerceIn(120f, 260f)
                absDiff >= 2 -> (colHeight * 0.25f).coerceIn(78f, 160f)
                else -> (colHeight * 0.16f).coerceIn(52f, 110f)
            }
            val duration = when {
                absDiff >= 8 -> randRange(145, 200)
                absDiff >= 3 -> randRange(155, 215)
                else -> randRange(165, 225)
            }

            val rng = ThreadLocalRandom.current()
            val cx = (colRect.exactCenterX() + (rng.nextFloat() - 0.5f) * 14f).coerceAtLeast(8f)
            val cy = colRect.exactCenterY()
            val startY = if (swipeDown) cy - dist * 0.45f else cy + dist * 0.45f
            val endY = if (swipeDown) cy + dist * 0.45f else cy - dist * 0.45f

            humanSwipe(cx, startY, cx + (rng.nextFloat() - 0.5f) * 5f, endY, duration)
            delay(if (absDiff >= 5) randRange(460, 640) else randRange(250, 390))

            val after = readCurrent(collectCurrentTwitterNodes())
            if (after > 0 && after != cur) {
                val movedTowardTarget = abs(targetValue - after) < absDiff ||
                    (cur < targetValue && after > targetValue && after - targetValue < absDiff) ||
                    (cur > targetValue && after < targetValue && targetValue - after < absDiff)
                if (step == 0 && !movedTowardTarget) {
                    swipeDownIncreases = !swipeDownIncreases
                }
            }
        }
    }

    private fun detectBirthdayColumnBounds(nodes: List<AccessibilityNodeInfo>): Triple<Rect, Rect, Rect>? {
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(720)
        val sh = dm.heightPixels.coerceAtLeast(1280)

        // Check scrollable column nodes in the lower half first
        val scrollCols = nodes.filter { n ->
            if (!n.isVisibleToUser || !n.isScrollable) return@filter false
            val r = Rect().apply { n.getBoundsInScreen(this) }
            r.top >= (sh * 0.40f) && r.height() >= 120 && r.width() in 60..(sw * 0.55f).toInt()
        }.sortedBy { Rect().apply { it.getBoundsInScreen(this) }.left }

        if (scrollCols.size >= 3) {
            return Triple(
                Rect().apply { scrollCols[0].getBoundsInScreen(this) },
                Rect().apply { scrollCols[1].getBoundsInScreen(this) },
                Rect().apply { scrollCols[2].getBoundsInScreen(this) }
            )
        }

        // Cluster visible day / month / year text items inside the wheel region
        val continueBtn = findClickableByExactText(nodes, listOf("continue", "next", "done"))
        val pickerBottom = if (continueBtn != null) {
            Rect().apply { continueBtn.getBoundsInScreen(this) }.top - 16
        } else {
            (sh * 0.86f).toInt()
        }
        val pickerTop = (sh * 0.50f).toInt()

        val dayRects = ArrayList<Rect>()
        val monthRects = ArrayList<Rect>()
        val yearRects = ArrayList<Rect>()

        for (n in nodes) {
            if (!n.isVisibleToUser) continue
            val txt = nodeDisplayText(n).trim()
            if (txt.isEmpty()) continue
            val r = Rect().apply { n.getBoundsInScreen(this) }
            if (r.top < pickerTop || r.bottom > pickerBottom) continue

            val asInt = txt.toIntOrNull()
            when {
                asInt != null && asInt in 1..31 -> dayRects.add(r)
                asInt != null && asInt in 1900..2035 -> yearRects.add(r)
                parseMonthIndex(txt) > 0 && !txt.contains(",") -> monthRects.add(r)
            }
        }

        val unionYTop = (dayRects + monthRects + yearRects).minOfOrNull { it.top } ?: (sh * 0.62f).toInt()
        val unionYBottom = (dayRects + monthRects + yearRects).maxOfOrNull { it.bottom } ?: (pickerBottom - 20)
        val fallbackHeight = (unionYBottom - unionYTop).coerceAtLeast(220)

        fun unionRect(list: List<Rect>, defaultLeftFrac: Float, defaultRightFrac: Float): Rect {
            if (list.isEmpty()) {
                return Rect(
                    (sw * defaultLeftFrac).toInt(),
                    unionYTop,
                    (sw * defaultRightFrac).toInt(),
                    unionYTop + fallbackHeight
                )
            }
            val u = Rect(list.first())
            for (item in list.drop(1)) u.union(item)
            u.top = unionYTop
            u.bottom = (unionYTop + fallbackHeight).coerceAtLeast(u.bottom)
            return u
        }

        val dayR = unionRect(dayRects, 0.05f, 0.31f)
        val monthR = unionRect(monthRects, 0.33f, 0.67f)
        val yearR = unionRect(yearRects, 0.69f, 0.95f)
        return Triple(dayR, monthR, yearR)
    }

    private fun parseDateReadout(nodes: List<AccessibilityNodeInfo>): ParsedDateReadout? {
        val monthRegex = Regex("\\b(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\.?\\s+(\\d{1,2}),?\\s+(19\\d{2}|20\\d{2})\\b", RegexOption.IGNORE_CASE)
        val dmyRegex = Regex("\\b(\\d{1,2})\\s+(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\.?\\s+(19\\d{2}|20\\d{2})\\b", RegexOption.IGNORE_CASE)

        for (n in nodes) {
            if (!n.isVisibleToUser) continue
            val txt = nodeDisplayText(n)
            if (txt.length !in 8..30) continue
            monthRegex.find(txt)?.let { m ->
                val month = parseMonthIndex(m.groupValues[1])
                val day = m.groupValues[2].toIntOrNull() ?: -1
                val year = m.groupValues[3].toIntOrNull() ?: -1
                if (month in 1..12 && day in 1..31 && year in 1900..2035) {
                    return ParsedDateReadout(year = year, month = month, day = day)
                }
            }
            dmyRegex.find(txt)?.let { m ->
                val day = m.groupValues[1].toIntOrNull() ?: -1
                val month = parseMonthIndex(m.groupValues[2])
                val year = m.groupValues[3].toIntOrNull() ?: -1
                if (month in 1..12 && day in 1..31 && year in 1900..2035) {
                    return ParsedDateReadout(year = year, month = month, day = day)
                }
            }
        }
        return null
    }

    private fun collectCurrentTwitterNodes(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(128)
        for (r in collectTwitterRoots()) {
            collectNodesDfs(r, out)
        }
        return out
    }

    private suspend fun adjustWheelToTarget(
        picker: AccessibilityNodeInfo,
        targetIndex: Int,
        parseValue: (String) -> Int,
        maxSteps: Int
    ) {
        val current = parseValue(readNumberPickerText(picker))
        if (current <= 0 || current == targetIndex) return

        // Try direct edit inside NumberPicker if supported
        val editChild = findFirstEditTextChild(picker)
        if (editChild != null && editChild.isEditable) {
            val formatted = if (targetIndex in 1..12 && parseValue("Jan") == 1 && !readNumberPickerText(picker).all { it.isDigit() }) {
                XAppHybridController.MONTHS_SHORT.getOrElse(targetIndex - 1) { targetIndex.toString() }
            } else {
                targetIndex.toString()
            }
            val bundle = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, formatted)
            }
            editChild.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
            delay(140L)
            if (parseValue(readNumberPickerText(picker)) == targetIndex) return
        }

        // Scroll dynamically: test direction on first step, reverse if moving away
        var preferForward = current < targetIndex
        for (step in 0 until maxSteps) {
            val refreshed = refreshNode(picker) ?: break
            val cur = parseValue(readNumberPickerText(refreshed))
            if (cur <= 0 || cur == targetIndex) break

            val prevDiff = abs(targetIndex - cur)
            val action = if (preferForward) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            val scrolled = refreshed.performAction(action)
            if (!scrolled) {
                // Gesture swipe fallback on the picker wheel
                val box = Rect().apply { refreshed.getBoundsInScreen(this) }
                if (!box.isEmpty) {
                    val cx = box.centerX().toFloat()
                    val dist = (box.height() * 0.24f).coerceAtLeast(36f)
                    val fromY = box.centerY().toFloat()
                    val toY = if (preferForward) fromY - dist else fromY + dist
                    humanSwipe(cx, fromY, cx, toY, randRange(95, 165).toLong())
                }
            }
            delay(randRange(95, 165).toLong())

            val afterNode = refreshNode(refreshed) ?: break
            val afterVal = parseValue(readNumberPickerText(afterNode))
            if (afterVal == targetIndex) break
            val newDiff = abs(targetIndex - afterVal)
            if (step == 0 && afterVal > 0 && newDiff > prevDiff) {
                preferForward = !preferForward
            } else if (afterVal > 0 && afterVal != cur) {
                if ((cur < targetIndex && afterVal > targetIndex) ||
                    (cur > targetIndex && afterVal < targetIndex)
                ) {
                    preferForward = !preferForward
                }
            }
        }
    }

    private suspend fun handleOnboardingScreens(
        allNodes: List<AccessibilityNodeInfo>,
        joinedLower: String
    ): Boolean {
        // 1) Privacy preferences -> Continue
        if (joinedLower.contains("privacy preferences") ||
            joinedLower.contains("let people find") ||
            joinedLower.contains("choose your settings before finishing")
        ) {
            val contBtn = findClickableByExactText(allNodes, listOf("continue", "accept", "agree"))
            if (contBtn != null && contBtn.isEnabled && canThrottle("privacy_cont", 1800L)) {
                XAppHybridController.updateStatus("Auto: Privacy Continue...", waitingForManual = false)
                delay(randRange(420, 820))
                humanGestureTap(contBtn)
                return true
            }
        }

        // 2) Languages screen
        if (joinedLower.contains("which languages do you speak") ||
            joinedLower.contains("select the languages")
        ) {
            if (!languageSelectedInRun) {
                val engNode = findClickableContaining(allNodes, listOf("english"))
                if (engNode != null && !isNodeSelectedOrChecked(engNode) && canThrottle("lang_eng", 1200L)) {
                    XAppHybridController.updateStatus("Auto: English নির্বাচন করছে...", waitingForManual = false)
                    delay(randRange(350, 680))
                    humanGestureTap(engNode)
                    languageSelectedInRun = true
                    return true
                }
                languageSelectedInRun = true
            }
            val nextBtn = findClickableByExactText(allNodes, listOf("next", "continue"))
            if (nextBtn != null && nextBtn.isEnabled && canThrottle("lang_next", 1600L)) {
                XAppHybridController.updateStatus("Auto: Language Next...", waitingForManual = false)
                delay(randRange(380, 720))
                humanGestureTap(nextBtn)
                return true
            }
        }

        // 3) Follow 1 or more accounts
        if (joinedLower.contains("follow 1 or more") ||
            joinedLower.contains("don't miss out") ||
            (joinedLower.contains("suggestions") && joinedLower.contains("follow"))
        ) {
            val nextBtn = findClickableByExactText(allNodes, listOf("next", "continue", "finish"))
            val followButtons = allNodes.filter {
                it.isVisibleToUser &&
                    it.isEnabled &&
                    nodeDisplayText(it).equals("follow", ignoreCase = true)
            }
            if (followTappedCountInRun == 0 && followButtons.isNotEmpty() && canThrottle("follow_acc", 1100L)) {
                XAppHybridController.updateStatus("Auto: ১টি একাউন্ট Follow করছে...", waitingForManual = false)
                delay(randRange(420, 820))
                if (humanGestureTap(followButtons.first())) {
                    followTappedCountInRun++
                }
                return true
            }
            if (nextBtn != null && nextBtn.isEnabled && canThrottle("follow_next", 1600L)) {
                XAppHybridController.updateStatus("Auto: Follow Next...", waitingForManual = false)
                delay(randRange(380, 750))
                humanGestureTap(nextBtn)
                return true
            }
            val skipBtn = findClickableByExactText(allNodes, listOf("skip for now", "skip"))
            if (skipBtn != null && canThrottle("follow_skip", 1600L)) {
                humanGestureTap(skipBtn)
                return true
            }
        }

        // 4) Interests / Topics ("What do you want to see on X?", "Pick 3")
        if (joinedLower.contains("what do you want to see") ||
            joinedLower.contains("follow 3 topics") ||
            joinedLower.contains("pick 3") ||
            joinedLower.contains("choose 3") ||
            joinedLower.contains("select 3")
        ) {
            val sampleChips = findInterestTopicChips(allNodes).take(3).joinToString(",") { it.first.lowercase() }
            val sig = joinedLower.take(64) + "|" + sampleChips
            if (lastInterestSignature != sig) {
                lastInterestSignature = sig
                tappedLabelsThisScreen.clear()
                interestTapAttemptsInRun = 0
            }
            val nextBtn = findClickableByExactText(allNodes, listOf("next", "continue"))
            val needMorePicks = interestTapAttemptsInRun < 3 || (nextBtn != null && !nextBtn.isEnabled)
            if (needMorePicks && interestTapAttemptsInRun < 6) {
                val candidates = findInterestTopicChips(allNodes)
                    .filter { lbl -> !tappedLabelsThisScreen.contains(lbl.first.lowercase()) }
                if (candidates.isNotEmpty() && canThrottle("pick_topic", 950L)) {
                    val pick = candidates[ThreadLocalRandom.current().nextInt(candidates.size.coerceAtMost(6))]
                    XAppHybridController.updateStatus(
                        "Auto: Topic বাছাই (${interestTapAttemptsInRun + 1}/3)...",
                        waitingForManual = false
                    )
                    delay(randRange(340, 720))
                    if (humanGestureTap(pick.second)) {
                        tappedLabelsThisScreen.add(pick.first.lowercase())
                        interestTapAttemptsInRun++
                    }
                    return true
                }
            }
            if (nextBtn != null && nextBtn.isEnabled && canThrottle("topic_next", 1600L)) {
                XAppHybridController.updateStatus("Auto: Interests Next...", waitingForManual = false)
                delay(randRange(420, 780))
                humanGestureTap(nextBtn)
                return true
            }
        }

        // 5) Skippable onboarding steps: Profile picture, Notifications, Contacts, Permissions, Bio
        val isSkippableScreen =
            joinedLower.contains("pick a profile picture") ||
                joinedLower.contains("have a favorite selfie") ||
                joinedLower.contains("turn on notifications") ||
                joinedLower.contains("connect your address book") ||
                joinedLower.contains("sync your contacts") ||
                joinedLower.contains("find people you know") ||
                joinedLower.contains("describe yourself") ||
                joinedLower.contains("upload your contacts")

        if (isSkippableScreen) {
            val skipBtn = findClickableByExactText(
                allNodes,
                listOf("skip for now", "not now", "maybe later", "no thanks", "skip", "don't allow")
            )
            if (skipBtn != null && skipBtn.isEnabled && canThrottle("skip_onboard", 1600L)) {
                XAppHybridController.updateStatus("Auto: ${nodeDisplayText(skipBtn)}...", waitingForManual = false)
                delay(randRange(420, 840))
                humanGestureTap(skipBtn)
                return true
            }
        }

        return false
    }

    private suspend fun humanTypeIntoNode(
        node: AccessibilityNodeInfo,
        targetText: String,
        allowTypo: Boolean
    ): Boolean {
        if (targetText.isBlank()) return false
        humanGestureTap(node)
        delay(randRange(210, 380))

        val freshFocus = refreshNode(node) ?: node
        val existing = actualTextExcludingHint(freshFocus)
        if (existing == targetText) return true

        // Clear any leftover text first
        if (existing.isNotEmpty()) {
            setNodeTextDirect(freshFocus, "")
            delay(randRange(120, 220))
        }

        // Pick one occasional realistic adjacent typo spot if string >= 6 chars
        var typoIdx = -1
        var wrongChar = '\u0000'
        if (allowTypo && targetText.length >= 6 && ThreadLocalRandom.current().nextDouble() < 0.48) {
            val candidates = (1 until targetText.length - 1).filter { idx ->
                qwertyAdj.containsKey(targetText[idx].lowercaseChar())
            }
            if (candidates.isNotEmpty()) {
                typoIdx = candidates[ThreadLocalRandom.current().nextInt(candidates.size)]
                val orig = targetText[typoIdx]
                val adj = qwertyAdj[orig.lowercaseChar()].orEmpty()
                if (adj.isNotEmpty()) {
                    val picked = adj[ThreadLocalRandom.current().nextInt(adj.length)]
                    wrongChar = if (orig.isUpperCase()) picked.uppercaseChar() else picked
                } else {
                    typoIdx = -1
                }
            }
        }

        val sb = StringBuilder()
        var directSetSupported = true
        for (i in targetText.indices) {
            val ch = targetText[i]
            val curNode = refreshNode(node) ?: node

            if (i == typoIdx && wrongChar != '\u0000') {
                sb.append(wrongChar)
                if (!setNodeTextDirect(curNode, sb.toString())) {
                    directSetSupported = false
                }
                delay(randRange(210, 410)) // human notices typo

                sb.setLength(sb.length - 1)
                setNodeTextDirect(refreshNode(node) ?: curNode, sb.toString())
                delay(randRange(130, 240)) // recovery pause after backspace
            }

            sb.append(ch)
            if (!setNodeTextDirect(refreshNode(node) ?: curNode, sb.toString())) {
                directSetSupported = false
                if (i == 0) break
            }

            val baseDelay = when {
                ch == ' ' -> randRange(135, 250)
                ch.isUpperCase() -> randRange(105, 200)
                else -> randRange(65, 155)
            }
            delay(baseDelay)
            if (i > 0 && i % 5 == 0 && ThreadLocalRandom.current().nextDouble() < 0.25) {
                delay(randRange(140, 260))
            }
        }

        // Strict post-typing accuracy check & Clipboard paste fallback if ACTION_SET_TEXT is rejected
        delay(130L)
        val finalNode = refreshNode(node) ?: node
        val finalActual = actualTextExcludingHint(finalNode)
        if (finalActual != targetText) {
            if (directSetSupported) {
                setNodeTextDirect(finalNode, targetText)
                delay(120L)
            }
            val verifyAfterDirect = actualTextExcludingHint(refreshNode(node) ?: finalNode)
            if (verifyAfterDirect != targetText) {
                pasteTextIntoNode(refreshNode(node) ?: finalNode, targetText)
                delay(150L)
            }
        }
        return actualTextExcludingHint(refreshNode(node) ?: node).isNotBlank()
    }

    private fun setNodeTextDirect(node: AccessibilityNodeInfo, text: String): Boolean {
        return runCatching {
            val bundle = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)) return true
            val nested = findFirstEditTextChild(node)
            if (nested != null && nested.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)) return true
            false
        }.getOrDefault(false)
    }

    private fun pasteTextIntoNode(node: AccessibilityNodeInfo, text: String): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            cm.setPrimaryClip(ClipData.newPlainText("x_hybrid_text", text))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true
            val nested = findFirstEditTextChild(node)
            nested?.performAction(AccessibilityNodeInfo.ACTION_PASTE) ?: false
        }.getOrDefault(false)
    }

    private suspend fun humanGestureTap(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty && rect.width() > 2 && rect.height() > 2) {
            val rng = ThreadLocalRandom.current()
            val padX = (rect.width() * 0.14f).coerceAtMost(14f)
            val padY = (rect.height() * 0.14f).coerceAtMost(10f)
            val offX = (rng.nextFloat() - 0.5f) * 2f * (rect.width() * 0.18f)
            val offY = (rng.nextFloat() - 0.5f) * 2f * (rect.height() * 0.18f)
            val tapX = (rect.exactCenterX() + offX)
                .coerceIn(rect.left + padX, (rect.right - padX).coerceAtLeast(rect.left + padX))
                .coerceAtLeast(2f)
            val tapY = (rect.exactCenterY() + offY)
                .coerceIn(rect.top + padY, (rect.bottom - padY).coerceAtLeast(rect.top + padY))
                .coerceAtLeast(2f)

            val driftX = (tapX + (rng.nextFloat() - 0.5f) * 2.4f).coerceAtLeast(1f)
            val driftY = (tapY + (rng.nextFloat() - 0.5f) * 2.2f).coerceAtLeast(1f)
            val durationMs = rng.nextLong(62L, 108L)

            val path = Path().apply {
                moveTo(tapX, tapY)
                lineTo(driftX, driftY)
            }
            val dispatched = dispatchGestureAwait(path, durationMs)
            if (dispatched) return true
        }
        return performActionClickFallback(node)
    }

    private suspend fun humanSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX.coerceAtLeast(1f), startY.coerceAtLeast(1f))
            lineTo(endX.coerceAtLeast(1f), endY.coerceAtLeast(1f))
        }
        return dispatchGestureAwait(path, durationMs)
    }

    private suspend fun dispatchGestureAwait(path: Path, durationMs: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(45L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return withTimeoutOrNull(1100L) {
            suspendCancellableCoroutine { cont ->
                val ok = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!ok && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun performActionClickFallback(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 5) {
            if (cur.isClickable && cur.isEnabled) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            cur = cur.parent
            hops++
        }
        return false
    }

    // --- Node Classification Helpers ---

    private fun collectTwitterRoots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(4)
        val seen = HashSet<AccessibilityNodeInfo>()
        runCatching {
            windows?.forEach { win ->
                val r = win?.root ?: return@forEach
                if (r.packageName?.toString() == XAppHybridController.X_PACKAGE_NAME && seen.add(r)) {
                    out.add(r)
                }
            }
        }
        runCatching {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() == XAppHybridController.X_PACKAGE_NAME && seen.add(active)) {
                out.add(active)
            }
        }
        return out
    }

    private fun collectNodesDfs(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null || out.size >= 450) return
        out.add(node)
        val count = node.childCount
        for (i in 0 until count) {
            collectNodesDfs(node.getChild(i), out)
        }
    }

    private fun isVisibleEditableText(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser || !node.isEnabled) return false
        val cls = node.className?.toString().orEmpty()
        return node.isEditable || cls.contains("EditText", ignoreCase = true)
    }

    private fun nodeDisplayText(node: AccessibilityNodeInfo?): String {
        if (node == null) return ""
        val txt = node.text?.toString()?.trim().orEmpty()
        if (txt.isNotEmpty()) return txt
        return node.contentDescription?.toString()?.trim().orEmpty()
    }

    private fun nodeMetaLower(node: AccessibilityNodeInfo): String {
        val parts = listOfNotNull(
            node.text?.toString(),
            node.hintText?.toString(),
            node.contentDescription?.toString(),
            node.viewIdResourceName,
            node.parent?.contentDescription?.toString(),
            node.parent?.viewIdResourceName
        )
        return parts.joinToString(" ").lowercase()
    }

    private fun actualTextExcludingHint(node: AccessibilityNodeInfo): String {
        val raw = node.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val hint = node.hintText?.toString()?.trim().orEmpty()
        if (node.isShowingHintText) return ""
        if (hint.isNotEmpty() && raw.equals(hint, ignoreCase = true)) return ""
        val rawLow = raw.lowercase()
        if (rawLow == "name" || rawLow == "john smith" || rawLow == "what's your name?" ||
            rawLow == "date of birth" || rawLow == "phone or email" ||
            rawLow == "phone number or email address" || rawLow == "email" ||
            rawLow == "email address"
        ) {
            return ""
        }
        return raw
    }

    private fun findNameField(edits: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val tagged = edits.firstOrNull { ed ->
            val m = nodeMetaLower(ed)
            (m.contains("name") || m.contains("full_name")) &&
                !m.contains("username") && !m.contains("email") && !m.contains("phone") && !m.contains("birth")
        }
        if (tagged != null) return tagged
        // Fallback: top-most EditText if there are 2+ inputs on Create Account (Name, Mail, DOB)
        val sorted = edits.sortedBy { Rect().apply { it.getBoundsInScreen(this) }.top }
        val top = sorted.firstOrNull() ?: return null
        return if (!isMailOrPhoneNode(top) && !top.isPassword) top else null
    }

    private fun findDobField(
        allNodes: List<AccessibilityNodeInfo>,
        edits: List<AccessibilityNodeInfo>
    ): AccessibilityNodeInfo? {
        val fromEdit = edits.firstOrNull { ed ->
            val m = nodeMetaLower(ed)
            m.contains("birth") || m.contains("dob") || m.contains("birthday")
        }
        if (fromEdit != null) return fromEdit
        return allNodes.firstOrNull { n ->
            n.isVisibleToUser && n.isClickable &&
                (nodeMetaLower(n).contains("date of birth") || nodeMetaLower(n).contains("birthday"))
        }
    }

    private fun isMailOrPhoneNode(node: AccessibilityNodeInfo): Boolean {
        val m = nodeMetaLower(node)
        return (m.contains("email") || m.contains("e-mail") || m.contains("phone") || m.contains("mobile")) &&
            !m.contains("username") && !m.contains("birth")
    }

    private fun isCaptchaOrChallengeScreen(joinedLower: String): Boolean {
        return joinedLower.contains("confirm you're a human") ||
            joinedLower.contains("confirm you are human") ||
            joinedLower.contains("authenticate") && joinedLower.contains("account") ||
            joinedLower.contains("verify you are a human") ||
            joinedLower.contains("match this") ||
            joinedLower.contains("arkose") ||
            joinedLower.contains("use the arrows")
    }

    private fun isOtpScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("we sent you a code") ||
            joinedLower.contains("enter your verification code") ||
            joinedLower.contains("enter the code") ||
            joinedLower.contains("didn't receive email")
        ) {
            return true
        }
        return allNodes.any { ed ->
            isVisibleEditableText(ed) && nodeMetaLower(ed).let { m ->
                m.contains("verification code") || m.contains("otp") || m.contains("confirmation_code")
            }
        }
    }

    private fun isPasswordScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("you'll need a password") ||
            joinedLower.contains("enter a password") ||
            joinedLower.contains("make sure it's 8 characters")
        ) {
            return true
        }
        return allNodes.any { ed ->
            isVisibleEditableText(ed) && (ed.isPassword || nodeMetaLower(ed).contains("password"))
        }
    }

    private fun isUsernameScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("what should we call you") ||
            joinedLower.contains("your @username is unique") ||
            joinedLower.contains("you can always change it later")
        ) {
            return true
        }
        return allNodes.any { ed ->
            isVisibleEditableText(ed) && nodeMetaLower(ed).contains("username")
        }
    }

    private fun isStandaloneNameScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("username") || joinedLower.contains("birthday")) return false
        if (joinedLower.contains("what's your name") || joinedLower.contains("enter your name")) {
            return allNodes.any { isVisibleEditableText(it) }
        }
        return false
    }

    private fun isStandaloneMailScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("what's your name") || joinedLower.contains("birthday") ||
            joinedLower.contains("create your account") || joinedLower.contains("see what's happening")
        ) {
            return false
        }
        return joinedLower.contains("what's your email") ||
            joinedLower.contains("enter your email") ||
            joinedLower.contains("enter your email address")
    }

    private fun isWelcomeScreen(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        if (joinedLower.contains("create your account")) return false
        val hasCreateBtn = findClickableByExactText(allNodes, listOf("create account")) != null
        val hasNewWelcome = joinedLower.contains("see what's happening") ||
            joinedLower.contains("continue with phone") ||
            joinedLower.contains("login with username")
        return hasNewWelcome || (hasCreateBtn && (joinedLower.contains("have an account already") || joinedLower.contains("log in")))
    }

    private fun findWelcomeEmailIconButton(allNodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        // 1) Semantic match by email/mail label or contentDescription
        val labeled = allNodes.firstOrNull { n ->
            if (!n.isVisibleToUser || !hasClickableTarget(n)) return@firstOrNull false
            val m = nodeMetaLower(n)
            (m.contains("email") || m.contains("mail")) &&
                !m.contains("google") && !m.contains("phone") && !m.contains("username") &&
                !m.contains("login") && !m.contains("terms") && !m.contains("privacy")
        }
        if (labeled != null) return findClickableAncestor(labeled)

        // 2) Geometry fallback for unlabeled icon circles [Google | Email] above "or" / "Continue with Phone"
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(720)
        val sh = dm.heightPixels.coerceAtLeast(1280)
        val phoneOrDivider = allNodes.firstOrNull { n ->
            val txt = nodeDisplayText(n).lowercase()
            n.isVisibleToUser && (txt == "or" || txt.contains("continue with phone"))
        }
        val maxBottom = if (phoneOrDivider != null) {
            Rect().apply { phoneOrDivider.getBoundsInScreen(this) }.top + 16
        } else {
            (sh * 0.72f).toInt()
        }
        val minTop = (sh * 0.30f).toInt()

        val iconButtons = allNodes.filter { it.isVisibleToUser && it.isClickable && it.isEnabled }
            .map { it to Rect().apply { it.getBoundsInScreen(this) } }
            .filter { (n, r) ->
                val meta = nodeMetaLower(n)
                r.top >= minTop && r.bottom <= maxBottom &&
                    r.width() in 70..(sw * 0.35f).toInt() &&
                    r.height() in 70..(sh * 0.18f).toInt() &&
                    !meta.contains("google")
            }
            .sortedBy { it.second.left }

        return iconButtons.lastOrNull()?.first
    }

    private fun isHomeFeedReached(allNodes: List<AccessibilityNodeInfo>, joinedLower: String): Boolean {
        val hasForYouAndFollowing = joinedLower.contains("for you") && joinedLower.contains("following")
        val hasNavTabs = allNodes.any {
            val d = nodeDisplayText(it).lowercase()
            d == "home tab" || d == "search and explore" || d == "new post" || d == "compose"
        }
        return hasForYouAndFollowing && hasNavTabs
    }

    private fun looksLikeFilledDob(text: String): Boolean {
        if (text.isBlank()) return false
        val low = text.lowercase()
        val hasYear = Regex("(19\\d{2}|20[01]\\d)").containsMatchIn(low)
        val hasMonth = XAppHybridController.MONTHS_SHORT.any { low.contains(it.lowercase()) } ||
            Regex("\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}").containsMatchIn(low)
        return hasYear && hasMonth
    }

    private fun readNumberPickerText(picker: AccessibilityNodeInfo): String {
        val direct = nodeDisplayText(picker)
        if (direct.isNotBlank()) return direct
        val count = picker.childCount
        // In Android spinner NumberPicker, children often are [prev, current, next] or [btnUp, EditText, btnDown]
        val texts = ArrayList<String>(count)
        for (i in 0 until count) {
            val child = picker.getChild(i) ?: continue
            val t = nodeDisplayText(child)
            if (t.isNotBlank()) texts.add(t)
        }
        if (texts.size >= 3) return texts[texts.size / 2]
        return texts.firstOrNull().orEmpty()
    }

    private fun findFirstEditTextChild(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            if (child.className?.toString()?.contains("EditText", ignoreCase = true) == true) {
                return child
            }
            val nested = findFirstEditTextChild(child)
            if (nested != null) return nested
        }
        return null
    }

    private fun parseMonthIndex(raw: String): Int {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) return -1
        XAppHybridController.MONTHS_FULL.forEachIndexed { idx, name ->
            if (clean.equals(name, ignoreCase = true) || clean.startsWith(name.take(3), ignoreCase = true)) {
                return idx + 1
            }
        }
        return -1
    }

    private fun findClickableByExactText(
        allNodes: List<AccessibilityNodeInfo>,
        targets: List<String>
    ): AccessibilityNodeInfo? {
        for (target in targets) {
            val match = allNodes.firstOrNull { n ->
                if (!n.isVisibleToUser) return@firstOrNull false
                val txt = nodeDisplayText(n).lowercase()
                txt == target && hasClickableTarget(n)
            }
            if (match != null) return findClickableAncestor(match)
        }
        return null
    }

    private fun findClickableContaining(
        allNodes: List<AccessibilityNodeInfo>,
        substrings: List<String>
    ): AccessibilityNodeInfo? {
        val match = allNodes.firstOrNull { n ->
            if (!n.isVisibleToUser) return@firstOrNull false
            val txt = nodeDisplayText(n).lowercase()
            txt.isNotBlank() && substrings.any { txt.contains(it) } && hasClickableTarget(n)
        } ?: return null
        return findClickableAncestor(match)
    }

    private fun findInterestTopicChips(
        allNodes: List<AccessibilityNodeInfo>
    ): List<Pair<String, AccessibilityNodeInfo>> {
        val banned = setOf(
            "next", "skip", "skip for now", "back", "continue", "cancel",
            "what do you want to see on x?", "follow 3 topics", "show more"
        )
        val out = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        val seen = HashSet<String>()
        for (n in allNodes) {
            if (!n.isVisibleToUser) continue
            val txt = nodeDisplayText(n).trim()
            if (txt.length !in 2..28) continue
            val low = txt.lowercase()
            if (banned.contains(low) || low.contains("what do you want") || low.contains("pick ")) continue
            val target = findClickableAncestor(n)
            if (!target.isClickable || !target.isEnabled) continue
            val box = Rect().apply { target.getBoundsInScreen(this) }
            if (box.top < 220 || box.width() < 70 || box.height() < 48 || box.height() > 210) continue
            if (isNodeSelectedOrChecked(target) || isNodeSelectedOrChecked(n)) continue
            if (seen.add(low)) {
                out.add(txt to target)
            }
        }
        return out
    }

    private fun isNodeSelectedOrChecked(node: AccessibilityNodeInfo): Boolean {
        if (node.isChecked || node.isSelected) return true
        val parent = node.parent
        return parent != null && (parent.isChecked || parent.isSelected)
    }

    private fun hasClickableTarget(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 4) {
            if (cur.isClickable) return true
            cur = cur.parent
            hops++
        }
        return false
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 4) {
            if (cur.isClickable) return cur
            cur = cur.parent
            hops++
        }
        return node
    }

    private fun refreshNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return runCatching {
            if (node.refresh()) node else null
        }.getOrNull()
    }

    private fun canThrottle(key: String, minMs: Long): Boolean {
        val now = System.currentTimeMillis()
        val prev = lastActionTimestamps[key] ?: 0L
        if (now - prev < minMs) return false
        lastActionTimestamps[key] = now
        return true
    }

    private fun randRange(min: Int, max: Int): Long {
        val u = (ThreadLocalRandom.current().nextDouble() + ThreadLocalRandom.current().nextDouble()) * 0.5
        return (min + u * (max - min)).roundToInt().toLong().coerceAtLeast(10L)
    }

    // --- Floating TYPE_ACCESSIBILITY_OVERLAY Pill (Zero extra permissions required) ---

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlayPill() {
        if (overlayView != null) return
        val wm = windowManager ?: return
        runCatching {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(8), dp(7))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(Color.parseColor("#E8111827"))
                    setStroke(dp(1), Color.parseColor("#38BDF8"))
                }
                elevation = dp(8).toFloat()
            }

            val dot = View(this).apply {
                val lp = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    marginEnd = dp(7)
                }
                layoutParams = lp
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#10B981"))
                }
            }

            val statusTv = TextView(this).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(185)
                text = "X Hybrid Ready"
            }

            val pauseBtn = TextView(this).apply {
                setTextColor(Color.parseColor("#E5E7EB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
                layoutParams = lp
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#33FFFFFF"))
                }
                text = "Pause"
                setOnClickListener {
                    XAppHybridController.togglePaused()
                }
            }

            val newBtn = TextView(this).apply {
                setTextColor(Color.parseColor("#111827"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(5)
                }
                layoutParams = lp
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#34D399"))
                }
                text = "New"
                setOnClickListener {
                    XAppHybridController.startFreshRun()
                }
            }

            container.addView(dot)
            container.addView(statusTv)
            container.addView(pauseBtn)
            container.addView(newBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(10)
                y = dp(8)
            }

            // Allow smooth finger drag to reposition the floating pill out of the way
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            container.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (downRawX - event.rawX).roundToInt()
                        val dy = (event.rawY - downRawY).roundToInt()
                        if (abs(dx) > 6 || abs(dy) > 6) {
                            params.x = (startX + dx).coerceAtLeast(0)
                            params.y = (startY + dy).coerceAtLeast(dp(20))
                            runCatching { wm.updateViewLayout(container, params) }
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }

            wm.addView(container, params)
            overlayView = container
            overlayParams = params
            pillDotView = dot
            pillTextView = statusTv
            pillPauseBtn = pauseBtn
        }
    }

    private fun refreshOverlayAppearance(state: XAppHybridUiState) {
        if (!state.isEnabled || !state.showFloatingPill || currentForegroundPkg != XAppHybridController.X_PACKAGE_NAME) {
            if (overlayView != null) hideOverlayPill()
            return
        }
        val tv = pillTextView ?: return
        val dot = pillDotView ?: return
        val pauseBtn = pillPauseBtn ?: return

        tv.text = state.statusMessage
        pauseBtn.text = if (state.isPaused) "Resume" else "Pause"

        val dotColor = when {
            state.isPaused -> Color.parseColor("#9CA3AF")
            state.waitingForManual -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#10B981")
        }
        (dot.background as? GradientDrawable)?.setColor(dotColor)
    }

    private fun hideOverlayPill() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
        overlayParams = null
        pillDotView = null
        pillTextView = null
        pillPauseBtn = null
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).roundToInt()
    }
}
