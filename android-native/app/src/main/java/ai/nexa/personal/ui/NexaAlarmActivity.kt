package ai.nexa.personal.ui

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore

/** Full-screen alarm UI with Snooze and Dismiss actions. */
class NexaAlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NexaPrefs.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        val id = intent?.getStringExtra(NexaAlarmEngine.EXTRA_ID).orEmpty()
        val isTest = id == "nexa_test_alarm"
        val item = if (isTest) null else NexaAlarmStore.listAll().firstOrNull { it.id == id }
        val title = if (isTest) "NEXA Test Alarm" else item?.title ?: "NEXA Alarm"
        val subtitle = when {
            isTest -> "Immediate offline test alarm — no future reminder created."
            item != null -> buildString {
                append(ai.nexa.personal.service.NexaReminderTimeCalculator.formatZoneDisplay(item.timezoneId))
                if (item.location.isNotBlank()) append(" • ${item.location}")
                if (item.remarks.isNotBlank()) append("\n${item.remarks}")
            }
            else -> ""
        }

        setContent {
            val theme = NexaColorThemes.byId(NexaPrefs.themeId)
            val lowEndDevice = isLowEndBlurDevice(this@NexaAlarmActivity)
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                NexaBackdropGlow(
                    primary = theme.primaryColor,
                    secondary = theme.secondaryColor,
                    lowEndDevice = lowEndDevice
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .nexaGlassPanel(
                            accent = theme.primaryColor,
                            secondary = theme.secondaryColor,
                            radius = 28.dp
                        )
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (isTest) "TEST ALARM" else "NEXA ALARM",
                        color = theme.primaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(title, color = Color(0xFFF8FAFC), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(subtitle, color = Color(0xFFCBD5E1), fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .nexaLiquidGlass(accent = theme.primaryColor, secondary = theme.secondaryColor, radius = 16.dp)
                                .clickable {
                                    if (isTest) {
                                        NexaAlarmEngine.stopAlarmRing()
                                        NexaAlarmEngine.snooze(this@NexaAlarmActivity, "nexa_test_alarm", 10)
                                    } else if (id.isNotBlank()) {
                                        NexaAlarmEngine.snooze(this@NexaAlarmActivity, id, 10)
                                    }
                                    finish()
                                }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Snooze 10m", color = Color(0xFFF8FAFC), fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(theme.primaryColor, theme.secondaryColor)
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                                .clickable {
                                    if (isTest) {
                                        NexaAlarmEngine.stopAlarmRing()
                                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                                        nm?.cancel(ai.nexa.personal.service.NexaReminderIdentity.notificationId("nexa_test_alarm"))
                                    } else if (id.isNotBlank()) {
                                        NexaAlarmEngine.dismiss(this@NexaAlarmActivity, id)
                                    }
                                    finish()
                                }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (isTest) "Stop" else "Dismiss",
                                color = nexaOnAccentColor(theme.primaryColor),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
