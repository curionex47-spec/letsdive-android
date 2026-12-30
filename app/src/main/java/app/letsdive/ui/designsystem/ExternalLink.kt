package app.letsdive.ui.designsystem

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.letsdive.core.ui.ExternalLinkRules

/**
 * Phase 13.2 (owner directive): provider URLs are tappable and open
 * in Chrome. Try Chrome first; if Chrome is not installed, fall back
 * to the default browser; if no browser exists, say so plainly
 * instead of crashing. Only https URLs validated by
 * [ExternalLinkRules] are ever opened.
 *
 * Returns true when a browser was launched.
 */
fun openExternalUrl(context: Context, rawUrl: String?): Boolean {
    val url = ExternalLinkRules.safeHttpsUrl(rawUrl) ?: return false
    fun viewIntent(targetPackage: String?): Intent =
        Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPackage != null) setPackage(targetPackage)
        }
    // 1) Chrome, as the owner asked. Explicit package start needs no
    //    package-visibility permission; absence throws, caught below.
    try {
        context.startActivity(viewIntent(ExternalLinkRules.CHROME_PACKAGE))
        return true
    } catch (_: ActivityNotFoundException) {
        // Chrome not installed — fall through to default browser.
    } catch (_: SecurityException) {
        // Chrome present but not launchable — fall through.
    }
    // 2) Whatever browser the phone defaults to.
    return try {
        context.startActivity(viewIntent(null))
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(
            context,
            "No browser found on this phone to open the link.",
            Toast.LENGTH_LONG,
        ).show()
        false
    } catch (_: SecurityException) {
        Toast.makeText(
            context,
            "Couldn't open that link.",
            Toast.LENGTH_LONG,
        ).show()
        false
    }
}

/**
 * One tappable URL row: "Label: https://… ↗" with the URL underlined
 * in link colour, a 48dp touch target, and a screen-reader label.
 * Renders nothing when [url] is blank or not a safe https URL, so
 * callers can pass catalogue fields directly.
 */
@Composable
fun ExternalLinkText(
    label: String,
    url: String?,
    modifier: Modifier = Modifier,
) {
    val safeUrl = ExternalLinkRules.safeHttpsUrl(url) ?: return
    val context = LocalContext.current
    val linkColor = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable { openExternalUrl(context, safeUrl) }
            .semantics {
                role = Role.Button
                contentDescription = "Open $label in Chrome: $safeUrl"
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildAnnotatedString {
                append("$label: ")
                withStyle(
                    SpanStyle(
                        color = linkColor,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = TextDecoration.Underline,
                    ),
                ) {
                    append(safeUrl)
                }
                withStyle(SpanStyle(color = linkColor)) {
                    append("  ↗")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
