package ai.nexa.personal.ui

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaPrefs

/** Full-screen incoming caller surface; accent and ambient glow follow the configured NEXA orb. */
class NexaCallAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NexaPrefs.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val accent = Color(NexaPrefs.orbColor.toULong())
        val callerNumber = intent.getStringExtra(EXTRA_CALLER) ?: "Unknown caller"
        setContent {
            NexaTheme {
                CompositionLocalProvider(LocalNexaAccent provides accent) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF05050B))) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth(.95f)
                                .height(380.dp)
                                .blur(90.dp)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(accent.copy(alpha = .48f), accent.copy(alpha = .12f), Color.Transparent)
                                    )
                                )
                        )
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 34.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                "NEXA  •  CALL ASSISTANT",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp
                            )
                            Spacer(Modifier.height(34.dp))
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color.White.copy(alpha = .075f), RoundedCornerShape(30.dp))
                                    .border(1.dp, accent.copy(alpha = .38f), RoundedCornerShape(30.dp))
                                    .padding(horizontal = 22.dp, vertical = 34.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("INCOMING CALL", color = Color.White.copy(alpha = .62f), fontSize = 11.sp, letterSpacing = 2.sp)
                                Spacer(Modifier.height(18.dp))
                                Text("Caller ID", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    callerNumber,
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    "Caller details supplied by Android Call Screening",
                                    color = Color.White.copy(alpha = .58f),
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Spacer(Modifier.height(34.dp))
                            Button(
                                onClick = { finish() },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Dismiss", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 5.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    companion object { const val EXTRA_CALLER = "nexa.extra.CALLER_NUMBER" }
}
