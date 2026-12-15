package app.almanac.journal

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.almanac.journal.reminders.CheckInReminders
import app.almanac.journal.security.SecureWindowEffect
import app.almanac.journal.sync.SyncScheduler
import app.almanac.journal.ui.navigation.AlmanacNav
import app.almanac.journal.ui.theme.AlmanacTheme
import app.almanac.journal.ui.theme.AppearancePrefs
import app.almanac.journal.ui.theme.LocalAlmanacExtras

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val container = (application as AlmanacApp).container

        setContent {
            val lockState by container.appLockManager.state.collectAsStateWithLifecycle()
            var appearanceMode by remember { mutableStateOf(AppearancePrefs.mode(this)) }
            val uiMode = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val darkPaper = AppearancePrefs.isDark(appearanceMode, uiMode)
            val oledPaper = AppearancePrefs.isOled(appearanceMode)
            val lifecycleOwner = LocalLifecycleOwner.current
            var unlockError by remember { mutableStateOf<String?>(null) }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> container.appLockManager.lock()
                        Lifecycle.Event.ON_STOP -> container.vaultSessionManager.lock()
                        Lifecycle.Event.ON_RESUME -> {
                            CheckInReminders.reschedule(this@MainActivity)
                            if (container.configStore.config.value.isConfigured) {
                                SyncScheduler.ensurePeriodic(this@MainActivity)
                            }
                        }
                        else -> {}
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    container.appLockManager.cancelAuthentication()
                }
            }

            AlmanacTheme(darkTheme = darkPaper, oledTheme = oledPaper) {
                SecureWindowEffect(enabled = lockState.enabled)

                if (lockState.isLocked) {
                    LaunchedEffect(Unit) {
                        container.appLockManager.unlock(this@MainActivity) { ok, msg ->
                            unlockError = if (ok) null else msg
                        }
                    }
                    AlmanacLockScreen(
                        error = unlockError,
                        isAuthenticating = lockState.isAuthenticating,
                        onUnlock = {
                            container.appLockManager.unlock(this@MainActivity) { ok, msg ->
                                unlockError = if (ok) null else msg
                            }
                        },
                    )
                } else {
                    AlmanacNav(
                        container = container,
                        darkPaper = darkPaper,
                        oledPaper = oledPaper,
                        lockEnabled = lockState.enabled,
                        onAppearanceChanged = { mode -> appearanceMode = mode },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlmanacLockScreen(
    error: String?,
    isAuthenticating: Boolean,
    onUnlock: () -> Unit,
) {
    val extras = LocalAlmanacExtras.current
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(extras.accentLockContainer)
                    .border(1.dp, extras.accentLockBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_almanac_notif),
                    contentDescription = "Almanac Privacy Curtain",
                    tint = extras.accentLock,
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "Almanac",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Privacy Curtain Active",
                style = MaterialTheme.typography.titleMedium,
                color = extras.accentLock,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Authenticate to resume your chronicle.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onUnlock,
                enabled = !isAuthenticating,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(if (isAuthenticating) "Authenticating…" else "Resume Chronicle")
            }
        }
    }
}
