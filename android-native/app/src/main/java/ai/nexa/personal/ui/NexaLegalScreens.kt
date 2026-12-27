package ai.nexa.personal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

private val LegalCyan = Color(0xFF22D3EE)
private val LegalMuted = Color(0xFF9CA3AF)
private val LegalBody = Color(0xFFD7D2E8)

/**
 * Clickable legal footer rendered beneath "Sign in to NEXA ONE" matching the reference design:
 *   "By continuing, you agree to the Terms and acknowledge the Privacy Policy"
 * Tapping "Terms" opens [NexaTermsScreen]; tapping "Privacy Policy" opens [NexaPrivacyPolicyScreen].
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun NexaLegalConsentFooter(
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text("By continuing, you agree to the ", color = LegalMuted, fontSize = 12.5.sp, lineHeight = 19.sp)
        Text(
            text = "Terms",
            color = Color.White,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clickable(onClick = onOpenTerms)
                .drawBehind {
                    val y = size.height - 1.dp.toPx()
                    drawLine(LegalCyan, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.6.dp.toPx())
                }
        )
        Text(" and acknowledge the ", color = LegalMuted, fontSize = 12.5.sp, lineHeight = 19.sp)
        Text(
            text = "Privacy Policy",
            color = Color.White,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clickable(onClick = onOpenPrivacy)
                .drawBehind {
                    val y = size.height - 1.dp.toPx()
                    drawLine(LegalCyan, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.6.dp.toPx())
                }
        )
    }
}

@Composable
internal fun NexaTermsScreen(onDismiss: () -> Unit) {
    LegalDocumentDialog(
        title = "Terms of Service",
        subtitle = "Effective Date: December 27, 2026 · NEXA ONE (ai.nexa.personal)",
        sections = listOf(
            "1. Acceptance of Terms" to "By downloading, accessing, signing into, or using NEXA ONE (package ai.nexa.personal), created by PKD, you agree to be bound by these Terms of Service. If you do not agree, do not use the application.",
            "2. Description of Service" to "NEXA ONE is a local-first native Android personal AI assistant providing voice assistance, on-device encrypted memory (SQLCipher + Room), alarms and reminders, automation workflows, built-in AI plugins, 3D Glassmorphism Avatar Studio, and optional authenticated cloud backup via Cloudflare Workers and D1.",
            "3. Accounts & Authentication" to "Cloud backup and cross-device restoration require signing in via Google Sign-In or Email authentication powered by Firebase Authentication. Each account is strictly isolated using the verified Firebase JWT subject identifier (sub). You are responsible for safeguarding access to your account and device.",
            "4. User-Supplied AI Keys & Third-Party Services" to "When you configure your own Google AI Studio (Gemini) API key or connect to a private Ollama server you control, you remain responsible for complying with the applicable provider terms, quotas, and billing policies. NEXA ONE does not include hidden paid subscriptions or mandatory paid APIs.",
            "5. Acceptable Use" to "You agree not to use NEXA ONE for unlawful activity, unauthorized access to devices or networks, harassment, spam, bypassing Android security restrictions, or reverse-engineering backend authentication or encryption safeguards.",
            "6. Permissions & Sensitive Actions" to "Optional Android permissions (Microphone, Notifications, Exact Alarms, Camera, Location, Accessibility, or Notification Listener) are requested only when needed for features you explicitly enable. Sensitive actions such as calls, messages, emails, or SOS alerts require user confirmation.",
            "7. AI Responses & Reminders Disclaimer" to "AI-generated outputs may contain inaccuracies and should not replace licensed medical, legal, financial, or emergency advice. Alarm and reminder delivery depends on Android OS scheduling rules, battery optimization settings, and device state.",
            "8. Data Backup, Availability & Changes" to "We strive to keep cloud sync reliable, but cannot guarantee uninterrupted availability of third-party networks, Firebase, or Cloudflare infrastructure. We may update features, security protections, or these Terms as NEXA ONE evolves.",
            "9. Account Termination & Deletion" to "You may stop using NEXA ONE at any time and permanently delete your cloud account data directly from Settings → Delete account (confirmed via explicit deletion request). Deletion removes your synced profile, memories, plugins, reminders, workspace records, and encryption key row from Cloudflare D1.",
            "10. Limitation of Liability & Contact" to "To the maximum extent permitted by applicable law, NEXA ONE is provided \"as is\" without warranties of any kind, and the developer shall not be liable for indirect or consequential damages arising from your use of the app. For questions or support, contact the NEXA ONE developer team (PKD) through the official repository: https://github.com/PDFly-source/NEXA-AI."
        ),
        onDismiss = onDismiss
    )
}

@Composable
internal fun NexaPrivacyPolicyScreen(onDismiss: () -> Unit) {
    LegalDocumentDialog(
        title = "Privacy Policy",
        subtitle = "Effective Date: December 27, 2026 · NEXA ONE (ai.nexa.personal)",
        sections = listOf(
            "1. Local-First Privacy Commitment" to "NEXA ONE is built with a native Kotlin/Compose local-first architecture. Conversations, saved facts, and local memory are stored on your device using encrypted SQLCipher + Room storage and Android EncryptedSharedPreferences where supported by your device.",
            "2. What Data We Store in the Cloud" to "When you sign in for cloud sync, NEXA ONE stores only the account data needed for cross-device restoration in Cloudflare D1 — profile name, preferences, selected built-in avatar ID and glass tint preset, plugin enablement states, reminders/alarms, workspace collections (todos, notes, expenses, shopping, learning, automation rules), and encrypted memories/API keys. We do NOT use Firebase Firestore for user data, Firebase Storage, or Cloudflare R2.",
            "3. Authentication & Strict Account Isolation" to "Firebase Authentication is used strictly for identity verification and FCM push notifications. Every backend request validates your RS256 Firebase ID token and binds all records exclusively to your verified JWT subject identifier (sub). Different accounts never share or merge data, even if emails match.",
            "4. Encryption at Rest & Recovery Disclosure" to "Your synced memories and user-provided API keys (such as your Google AI Studio key) are encrypted with AES-256-GCM before entering Cloudflare D1. Zero plaintext API keys or memories are stored in D1. Automatic zero-manual-passphrase recovery uses a unique per-account 256-bit data encryption key wrapped under a server-side Cloudflare Worker secret (NEXA_DATA_MASTER_KEY) with UID-bound AAD. Security disclosure: this provides encryption at rest in D1, but is NOT end-to-end encryption against the Cloudflare Worker operator.",
            "5. Built-In 3D Avatars" to "All 34 characters in the 3D Glassmorphism Avatar Studio are bundled offline inside the app. Selecting an avatar syncs only a short stable identifier (e.g., studio_25_victor) and glass tint preset — no personal photo binaries are uploaded by the avatar selector.",
            "6. Device Permissions" to "• Microphone: Used only when you actively speak or enable Hey NEXA voice features.\n• Notifications & Exact Alarms: Used strictly for reminders, alarms, test alerts, and FCM push delivery.\n• Camera / Files / Photo Picker: Accessed only when you choose to capture or select a file for an explicit plugin action.\n• Accessibility / Notification Listener: Strictly opt-in via Android system settings and disabled by default.",
            "7. Third-Party Processors" to "NEXA ONE interacts with:\n• Google Firebase Authentication & Cloud Messaging (identity & push delivery).\n• Cloudflare Workers & D1 (encrypted account sync, reminders, automations).\n• Google AI Studio / Gemini or your self-hosted Ollama server (only when you actively invoke AI queries using your configured key or host).",
            "8. Data Retention, Export & Permanent Deletion" to "Your cloud records remain available so clearing app data, reinstalling, or switching phones restores your account automatically. You may export your account JSON snapshot anytime from Cloudflare Account Sync → Export Data, or permanently erase all synced cloud records and encryption keys via Settings → Delete account.",
            "9. Children's Privacy" to "NEXA ONE is not directed at children under 13 (or the minimum age required in your jurisdiction). If we learn that personal information was collected from a child without required consent, we will promptly delete it.",
            "10. Policy Updates & Contact" to "We may update this Privacy Policy to reflect new features or security enhancements. Material changes will be reflected by an updated effective date inside the app. For privacy requests or inquiries, reach the NEXA ONE developer (PKD) via https://github.com/PDFly-source/NEXA-AI."
        ),
        onDismiss = onDismiss
    )
}

@Composable
private fun LegalDocumentDialog(
    title: String,
    subtitle: String,
    sections: List<Pair<String, String>>,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF140D26), Color(0xFF0A0714), Color(0xFF06050B))
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                // Fixed Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(onClick = onDismiss)
                            .testTag("legal_back_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("←", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text(subtitle, color = LegalMuted, fontSize = 11.sp)
                    }
                }

                // Independently Scrollable Legal Content
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    sections.forEach { (heading, body) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.055f))
                                .border(1.dp, LegalCyan.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(heading, color = LegalCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(body, color = LegalBody, fontSize = 12.5.sp, lineHeight = 19.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                // Permanently Fixed Bottom Action Bar (Back + Close & Return)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0A0714).copy(alpha = 0.96f))
                        .border(width = 0.5.dp, color = Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.35f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onDismiss)
                            .testTag("legal_bottom_back_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Back", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(0.65f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6))))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onDismiss)
                            .testTag("legal_close_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Close & Return", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
