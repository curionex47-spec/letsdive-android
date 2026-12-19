package app.letsdive.ui.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StateRow

/**
 * First-launch onboarding (spec §2.9A). Permission *education* only:
 * this screen requests no Android permission. Each capability is asked
 * for contextually, later, when the owner enables the feature that
 * needs it — and the app stays usable if it is denied.
 */
@Composable
fun OnboardingScreen(onFinish: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(44.dp), routeColor = MaterialTheme.colorScheme.primary)
            Text(
                "LETSDIVE",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = DiveSpacing.md),
            )
        }
        Spacer(Modifier.height(DiveSpacing.xl))
        Text("You give the assignment once.\nLETSDIVE owns the process.", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(DiveSpacing.md))
        Text(
            "A quiet, local-first assistant for your phone. It plans, prepares, " +
                "executes supported actions, checks its own work and reports with evidence — " +
                "without quietly creating costs.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitle("How it will work")
        StateRow(DiveColors.Teal, "Silent by default", detail = "No speech output unless you turn voice on later. Silent mode is already on.")
        StateRow(DiveColors.Teal, "Zero-Spend is on", detail = "Paid and unknown-price AI routes are blocked by policy, not just discouraged. Free quota running out pauses work — it never switches to paid.")
        StateRow(DiveColors.Teal, "Local first", detail = "Your tasks and workspace live on this phone and stay useful offline. Providers are replaceable; your data is not theirs.")

        SectionTitle("Permissions — explained before they are asked")
        Text(
            "Nothing is requested on this screen. When a later phase needs a capability, " +
                "LETSDIVE will explain what it enables, what it can access, what Android will " +
                "show you, and how to revoke it — then Android asks, not the app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(DiveSpacing.sm))
        StateRow(DiveColors.Amber, "Display over other apps", detail = "For the small floating assistant icon. Only after you enable it (Phase 2).")
        StateRow(DiveColors.Amber, "Accessibility service", detail = "To read supported app screens and perform policy-approved taps. Explained and enabled only from Settings, never here. Password fields are never read or acted on.")
        StateRow(DiveColors.Amber, "Screen capture", detail = "Only with Android's consent prompt, only when semantic reading is not enough (Phase 4).")
        Text(
            "LETSDIVE cannot bypass Android permission prompts, biometrics, MFA or CAPTCHAs, " +
                "and it will never ask for your passwords or OTPs. High-risk actions — payments, " +
                "deletions, security changes — always stop for your confirmation.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(DiveSpacing.xxl))
        Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text("Start using LETSDIVE")
        }
        TextButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text("Skip — I'll review settings later")
        }
    }
}
