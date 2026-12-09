package com.example.xapp

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.Calendar

data class XAppHybridUiState(
    val isServiceConnected: Boolean = false,
    val isAccessibilityEnabledInOs: Boolean = false,
    val isXAppInstalled: Boolean = false,
    val isEnabled: Boolean = true,
    val isPaused: Boolean = false,
    val showFloatingPill: Boolean = true,
    val autoWelcomeAndButtons: Boolean = true,
    val autoNameAndDob: Boolean = true,
    val autoSwitchToEmailTab: Boolean = true,
    val autoCustomizeAndSignUp: Boolean = true,
    val autoOnboardingAndPrivacy: Boolean = true,
    val humanTypoAndSpeed: Boolean = true,
    val manualMail: Boolean = true,
    val manualOtp: Boolean = true,
    val manualPassword: Boolean = true,
    val manualUsername: Boolean = true,
    val runId: Long = 1L,
    val generatedName: String = "Tahmid Hasan",
    val dobYear: Int = 1999,
    val dobMonth: Int = 5,
    val dobDay: Int = 14,
    val statusMessage: String = "Ready — Open X App",
    val waitingForManual: Boolean = false,
    val completedRuns: Int = 0
)

object XAppHybridController {

    const val X_PACKAGE_NAME = "com.twitter.android"
    private const val PREFS_NAME = "x_app_hybrid_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SHOW_PILL = "show_pill"
    private const val KEY_AUTO_WELCOME = "auto_welcome"
    private const val KEY_AUTO_NAME_DOB = "auto_name_dob"
    private const val KEY_AUTO_SWITCH_EMAIL = "auto_switch_email"
    private const val KEY_AUTO_CUSTOMIZE_SIGNUP = "auto_customize_signup"
    private const val KEY_AUTO_ONBOARDING = "auto_onboarding"
    private const val KEY_HUMAN_TYPO = "human_typo"
    private const val KEY_MANUAL_MAIL = "manual_mail"
    private const val KEY_MANUAL_OTP = "manual_otp"
    private const val KEY_MANUAL_PASSWORD = "manual_password"
    private const val KEY_MANUAL_USERNAME = "manual_username"
    private const val KEY_COMPLETED_RUNS = "completed_runs"

    val BD_NAMES = listOf(
        "Tahmid Hasan", "Nusrat Jahan", "Tanvir Ahmed", "Farhana Akter",
        "Rafiqul Islam", "Sadia Afrin", "Mehedi Hasan", "Tasnim Tabassum",
        "Shakib Mahmud", "Mim Akter", "Rashedul Karim", "Sumaiya Rahman",
        "Naimur Rahman", "Jannatul Ferdous", "Ariful Islam", "Mahmudul Hasan",
        "Nadia Sultana", "Sabbir Hossain", "Lamia Islam", "Asifur Rahman",
        "Fariha Tasnim", "Tariqul Islam", "Tanjila Khatun", "Kamrul Hasan",
        "Sharmin Sultana", "Hasibul Islam", "Maliha Chowdhury", "Mushfiqur Rahman",
        "Afia Anjum", "Shakil Ahmed", "Raisa Tabassum", "Imran Hossain",
        "Nishat Tasnim", "Ashraful Alam", "Samira Khan", "Fahim Chowdhury",
        "Tania Akter", "Rakibul Hasan", "Mehzabin Chowdhury", "Sohel Rana",
        "Sabina Yasmin", "Jubayer Ahmed", "Nafisa Rahman", "Habibur Rahman",
        "Ayesha Siddika", "Touhidul Islam", "Rima Akter", "Zahid Hasan",
        "Monira Begum", "Saiful Islam", "Tahmina Akter", "Mahfuzur Rahman"
    )

    val MONTHS_FULL = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )

    val MONTHS_SHORT = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    private val rng = SecureRandom()
    @Volatile
    private var initialized = false

    private val _state = MutableStateFlow(buildInitialIdentityState())
    val state: StateFlow<XAppHybridUiState> = _state.asStateFlow()

    private fun buildInitialIdentityState(): XAppHybridUiState {
        val id = rollRandomIdentity(previousName = "")
        return XAppHybridUiState(
            generatedName = id.name,
            dobYear = id.year,
            dobMonth = id.month,
            dobDay = id.day
        )
    }

    data class GeneratedIdentity(
        val name: String,
        val year: Int,
        val month: Int,
        val day: Int
    )

    fun rollRandomIdentity(previousName: String): GeneratedIdentity {
        val pool = BD_NAMES.filterNot { it.equals(previousName, ignoreCase = true) }.ifEmpty { BD_NAMES }
        val name = pool[rng.nextInt(pool.size)]
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val age = 21 + rng.nextInt(17) // 21..37 years old
        val year = currentYear - age
        val month = 1 + rng.nextInt(12)
        val day = 1 + rng.nextInt(28)
        return GeneratedIdentity(name = name, year = year, month = month, day = day)
    }

    @Synchronized
    fun ensureLoaded(context: Context) {
        val appCtx = context.applicationContext
        if (!initialized) {
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val id = rollRandomIdentity("")
            _state.value = _state.value.copy(
                isEnabled = prefs.getBoolean(KEY_ENABLED, true),
                showFloatingPill = prefs.getBoolean(KEY_SHOW_PILL, true),
                autoWelcomeAndButtons = prefs.getBoolean(KEY_AUTO_WELCOME, true),
                autoNameAndDob = prefs.getBoolean(KEY_AUTO_NAME_DOB, true),
                autoSwitchToEmailTab = prefs.getBoolean(KEY_AUTO_SWITCH_EMAIL, true),
                autoCustomizeAndSignUp = prefs.getBoolean(KEY_AUTO_CUSTOMIZE_SIGNUP, true),
                autoOnboardingAndPrivacy = prefs.getBoolean(KEY_AUTO_ONBOARDING, true),
                humanTypoAndSpeed = prefs.getBoolean(KEY_HUMAN_TYPO, true),
                manualMail = prefs.getBoolean(KEY_MANUAL_MAIL, true),
                manualOtp = prefs.getBoolean(KEY_MANUAL_OTP, true),
                manualPassword = prefs.getBoolean(KEY_MANUAL_PASSWORD, true),
                manualUsername = prefs.getBoolean(KEY_MANUAL_USERNAME, true),
                completedRuns = prefs.getInt(KEY_COMPLETED_RUNS, 0),
                generatedName = id.name,
                dobYear = id.year,
                dobMonth = id.month,
                dobDay = id.day
            )
            initialized = true
        }
        refreshEnvironment(appCtx)
    }

    fun refreshEnvironment(context: Context) {
        val osEnabled = isAccessibilityServiceEnabled(context)
        val xInstalled = isXAppInstalled(context)
        val cur = _state.value
        _state.value = cur.copy(
            isAccessibilityEnabledInOs = osEnabled,
            isXAppInstalled = xInstalled
        )
    }

    fun updateServiceConnected(connected: Boolean) {
        val cur = _state.value
        _state.value = cur.copy(
            isServiceConnected = connected,
            isAccessibilityEnabledInOs = connected || cur.isAccessibilityEnabledInOs,
            statusMessage = if (connected) {
                if (cur.isEnabled) "Ready — Open X App" else "Paused (X App Helper OFF)"
            } else {
                "Enable Accessibility to start"
            },
            waitingForManual = false
        )
    }

    fun updateStatus(message: String, waitingForManual: Boolean = false) {
        val cur = _state.value
        if (cur.statusMessage != message || cur.waitingForManual != waitingForManual) {
            _state.value = cur.copy(
                statusMessage = message,
                waitingForManual = waitingForManual
            )
        }
    }

    fun markRunCompleted(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextCount = _state.value.completedRuns + 1
        prefs.edit().putInt(KEY_COMPLETED_RUNS, nextCount).apply()
        _state.value = _state.value.copy(
            completedRuns = nextCount,
            statusMessage = "Done! Home পৌঁছেছে • নতুন একাউন্টে New চাপুন",
            waitingForManual = false
        )
    }

    fun startFreshRun() {
        val cur = _state.value
        val nextId = rollRandomIdentity(cur.generatedName)
        _state.value = cur.copy(
            runId = cur.runId + 1L,
            isPaused = false,
            generatedName = nextId.name,
            dobYear = nextId.year,
            dobMonth = nextId.month,
            dobDay = nextId.day,
            statusMessage = "New Run: ${nextId.name}",
            waitingForManual = false
        )
    }

    fun togglePaused() {
        val cur = _state.value
        val nextPaused = !cur.isPaused
        _state.value = cur.copy(
            isPaused = nextPaused,
            statusMessage = if (nextPaused) "Paused by user" else "Resumed",
            waitingForManual = false
        )
    }

    fun updateConfig(context: Context, transform: (XAppHybridUiState) -> XAppHybridUiState) {
        ensureLoaded(context)
        val updated = transform(_state.value)
        _state.value = updated
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, updated.isEnabled)
            .putBoolean(KEY_SHOW_PILL, updated.showFloatingPill)
            .putBoolean(KEY_AUTO_WELCOME, updated.autoWelcomeAndButtons)
            .putBoolean(KEY_AUTO_NAME_DOB, updated.autoNameAndDob)
            .putBoolean(KEY_AUTO_SWITCH_EMAIL, updated.autoSwitchToEmailTab)
            .putBoolean(KEY_AUTO_CUSTOMIZE_SIGNUP, updated.autoCustomizeAndSignUp)
            .putBoolean(KEY_AUTO_ONBOARDING, updated.autoOnboardingAndPrivacy)
            .putBoolean(KEY_HUMAN_TYPO, updated.humanTypoAndSpeed)
            .putBoolean(KEY_MANUAL_MAIL, updated.manualMail)
            .putBoolean(KEY_MANUAL_OTP, updated.manualOtp)
            .putBoolean(KEY_MANUAL_PASSWORD, updated.manualPassword)
            .putBoolean(KEY_MANUAL_USERNAME, updated.manualUsername)
            .apply()
    }

    fun isXAppInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    X_PACKAGE_NAME,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(X_PACKAGE_NAME, 0)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun launchOfficialXApp(context: Context): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(X_PACKAGE_NAME) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        return try {
            val enabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            )
            if (enabled != 1) return false
            val expected = ComponentName(context, XAppHybridAccessibilityService::class.java)
            val settingValue = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(settingValue)
            while (splitter.hasNext()) {
                val componentName = ComponentName.unflattenFromString(splitter.next())
                if (componentName == expected) return true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun formatDobDisplay(year: Int, month: Int, day: Int): String {
        val mName = MONTHS_SHORT.getOrElse((month - 1).coerceIn(0, 11)) { "Jan" }
        return "$mName $day, $year"
    }
}
