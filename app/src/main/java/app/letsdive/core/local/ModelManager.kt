package app.letsdive.core.local

import java.security.MessageDigest

/**
 * Model manager (Phase 11): pure logic for optional model packages.
 *
 * Rules encoded here:
 * - Nothing downloads without the owner confirming a sheet that shows
 *   size, storage, languages, runtime, licence, hardware needs,
 *   offline behaviour and limits.
 * - Only official sources; the package lands in quarantine staging and
 *   is verified (type, SHA-256, provenance, compatibility, licence,
 *   structure) before it can ever be loaded. Untrusted files are
 *   never loaded.
 * - Where the official source or checksum is not verified, download
 *   stays disabled and says why. That is the state of every package
 *   in this build: no engine is bundled and no download is offered
 *   until its source + checksum + licence are verified.
 */

/** A downloadable model/engine package, as catalogued. */
data class ModelPackage(
    val id: String,
    val engineId: String,
    val name: String,
    val version: String = "",
    /** Null = size not confirmed from the official source yet. */
    val sizeBytes: Long? = null,
    val languages: String = "Depends on the model you choose",
    val runtime: String = "",
    /** Blank/"unknown" = licence not verified; download stays off. */
    val licence: String = "",
    /** Official download URL; blank = not verified yet. */
    val sourceUrl: String = "",
    /** Expected SHA-256 (64 hex); null = not verified yet. */
    val sha256: String? = null,
    /** Expected file type, e.g. "onnx", "bin", "zip". */
    val fileType: String = "",
    val minAndroidSdk: Int = 0,
    val supportedAbis: List<String> = emptyList(),
    val offlineNote: String = "Works fully offline once installed",
    val limitsNote: String = "",
) {
    val sizeLabel: String
        get() = sizeBytes?.let { formatBytes(it) }
            ?: "Size not confirmed yet"

    /** Host of the official source, for provenance checks. */
    val sourceHost: String
        get() = sourceUrl.removePrefix("https://")
            .removePrefix("http://").substringBefore("/").lowercase()
}

/** Why a download may or may not start. */
data class DownloadGate(
    val allowed: Boolean,
    val plainReason: String,
)

object ModelDownloadGate {
    private val shaPattern = Regex("^[0-9a-fA-F]{64}$")

    /**
     * Download is allowed only with a verified official HTTPS source,
     * a verified SHA-256, a known licence and a known size. Anything
     * less stays disabled with the honest reason.
     */
    fun canDownload(pkg: ModelPackage): DownloadGate {
        val missing = mutableListOf<String>()
        if (!pkg.sourceUrl.startsWith("https://") || pkg.sourceHost.isBlank()) {
            missing += "official download source"
        }
        if (pkg.sha256 == null || !shaPattern.matches(pkg.sha256)) {
            missing += "verified checksum (SHA-256)"
        }
        if (pkg.licence.isBlank() ||
            pkg.licence.contains("unknown", ignoreCase = true) ||
            pkg.licence.contains("depends", ignoreCase = true)
        ) {
            missing += "verified licence"
        }
        if (pkg.sizeBytes == null || pkg.sizeBytes <= 0) {
            missing += "confirmed size"
        }
        if (pkg.fileType.isBlank()) missing += "confirmed file type"
        return if (missing.isEmpty()) {
            DownloadGate(true, "Ready to download from the official source.")
        } else {
            DownloadGate(
                false,
                "Download is off for now: " +
                    missing.joinToString(", ") +
                    " not verified yet. LETSDIVE only downloads from " +
                    "the official source after checking all of these.",
            )
        }
    }
}

/** The confirm-before-download sheet contents, in plain words. */
data class DownloadConfirmation(
    val pkg: ModelPackage,
    val freeStorageBytes: Long,
    val gate: DownloadGate,
) {
    val enoughStorage: Boolean
        get() = pkg.sizeBytes?.let { freeStorageBytes <= 0 || it <= freeStorageBytes }
            ?: false

    val canConfirm: Boolean get() = gate.allowed && enoughStorage

    fun lines(): List<Pair<String, String>> = listOf(
        "Model" to pkg.name +
            if (pkg.version.isNotBlank()) " (${pkg.version})" else "",
        "Download size" to pkg.sizeLabel,
        "Storage on this phone" to
            (if (freeStorageBytes > 0) {
                "${formatBytes(freeStorageBytes)} free" +
                    if (enoughStorage) "" else " — not enough room"
            } else {
                "Could not check free space"
            }),
        "Languages" to pkg.languages,
        "Runs with" to pkg.runtime.ifBlank { "Not confirmed yet" },
        "Licence" to pkg.licence.ifBlank { "Not verified yet" },
        "Phone needs" to buildString {
            if (pkg.minAndroidSdk > 0) {
                append("Android API ${pkg.minAndroidSdk} or newer. ")
            }
            if (pkg.supportedAbis.isNotEmpty()) {
                append("Processor: ${pkg.supportedAbis.joinToString(", ")}.")
            }
            if (isEmpty()) append("Not confirmed yet")
        },
        "Offline" to pkg.offlineNote,
        "Limits" to pkg.limitsNote.ifBlank { "None confirmed yet" },
        "Source" to pkg.sourceUrl.ifBlank { "Official source not verified yet" },
    )
}

/** Lifecycle of one package on this phone. */
enum class PackageState(val label: String) {
    NOT_DOWNLOADED("Not downloaded"),
    AWAITING_CONFIRMATION("Waiting for your OK"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    /** In quarantine staging; being verified. Never loadable here. */
    VERIFYING("Checking the download"),
    INSTALLED("Installed"),
    UPDATE_AVAILABLE("Update available"),
    FAILED("Failed"),
    REMOVING("Removing"),
}

enum class PackageEvent {
    REQUEST_DOWNLOAD,
    CONFIRM,
    PAUSE,
    RESUME,
    CANCEL,
    DOWNLOAD_FINISHED,
    VERIFY_PASSED,
    VERIFY_FAILED,
    RETRY,
    UPDATE_FOUND,
    DELETE,
    DELETE_FINISHED,
    CLEANUP,
}

/**
 * Pure download state machine. Illegal moves keep the current state.
 * Cancel/retry/cleanup always clear quarantine staging; a package is
 * loadable only from [PackageState.INSTALLED] (verified), never from
 * staging.
 */
object PackageStateMachine {

    fun next(state: PackageState, event: PackageEvent): PackageState =
        when (state) {
            PackageState.NOT_DOWNLOADED -> when (event) {
                PackageEvent.REQUEST_DOWNLOAD ->
                    PackageState.AWAITING_CONFIRMATION
                else -> state
            }
            PackageState.AWAITING_CONFIRMATION -> when (event) {
                PackageEvent.CONFIRM -> PackageState.DOWNLOADING
                PackageEvent.CANCEL -> PackageState.NOT_DOWNLOADED
                else -> state
            }
            PackageState.DOWNLOADING -> when (event) {
                PackageEvent.PAUSE -> PackageState.PAUSED
                PackageEvent.CANCEL -> PackageState.NOT_DOWNLOADED
                PackageEvent.DOWNLOAD_FINISHED -> PackageState.VERIFYING
                else -> state
            }
            PackageState.PAUSED -> when (event) {
                PackageEvent.RESUME -> PackageState.DOWNLOADING
                PackageEvent.CANCEL -> PackageState.NOT_DOWNLOADED
                else -> state
            }
            PackageState.VERIFYING -> when (event) {
                PackageEvent.VERIFY_PASSED -> PackageState.INSTALLED
                PackageEvent.VERIFY_FAILED -> PackageState.FAILED
                PackageEvent.CANCEL -> PackageState.NOT_DOWNLOADED
                else -> state
            }
            PackageState.INSTALLED -> when (event) {
                PackageEvent.UPDATE_FOUND -> PackageState.UPDATE_AVAILABLE
                PackageEvent.DELETE -> PackageState.REMOVING
                else -> state
            }
            PackageState.UPDATE_AVAILABLE -> when (event) {
                // Updating goes through the same confirm + quarantine.
                PackageEvent.REQUEST_DOWNLOAD ->
                    PackageState.AWAITING_CONFIRMATION
                PackageEvent.DELETE -> PackageState.REMOVING
                else -> state
            }
            PackageState.FAILED -> when (event) {
                PackageEvent.RETRY -> PackageState.AWAITING_CONFIRMATION
                PackageEvent.CLEANUP -> PackageState.NOT_DOWNLOADED
                PackageEvent.DELETE -> PackageState.REMOVING
                else -> state
            }
            PackageState.REMOVING -> when (event) {
                PackageEvent.DELETE_FINISHED -> PackageState.NOT_DOWNLOADED
                else -> state
            }
        }

    /** Only a verified, installed package may ever be loaded. */
    fun canLoad(state: PackageState): Boolean =
        state == PackageState.INSTALLED ||
            state == PackageState.UPDATE_AVAILABLE

    /** Events that must wipe quarantine staging files. */
    fun clearsStaging(event: PackageEvent): Boolean = event in setOf(
        PackageEvent.CANCEL,
        PackageEvent.VERIFY_FAILED,
        PackageEvent.CLEANUP,
        PackageEvent.DELETE,
    )
}

/** Result of verifying a quarantined download. */
data class VerificationResult(
    val ok: Boolean,
    val problems: List<String>,
) {
    val plainMessage: String
        get() = if (ok) {
            "Download checked: type, checksum, source, licence and " +
                "phone fit all match."
        } else {
            "This download did not pass checks and will not be used: " +
                problems.joinToString("; ") + "."
        }
}

/**
 * Verification of a staged file before install: type, SHA-256,
 * provenance (official host), compatibility, licence and basic
 * structure. Any problem rejects the package; it stays quarantined
 * for cleanup and is never loaded.
 */
object PackageVerifier {

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun verify(
        pkg: ModelPackage,
        stagedBytes: ByteArray,
        stagedFileName: String,
        downloadedFromUrl: String,
        device: DeviceProfile = DeviceProfile(),
    ): VerificationResult {
        val problems = mutableListOf<String>()

        // Structure: present and plausibly sized.
        if (stagedBytes.isEmpty()) problems += "the file is empty"
        if (pkg.sizeBytes != null && stagedBytes.isNotEmpty() &&
            stagedBytes.size.toLong() != pkg.sizeBytes
        ) {
            problems += "size does not match the official listing"
        }

        // Type: extension must match the catalogued file type.
        if (pkg.fileType.isNotBlank() &&
            !stagedFileName.lowercase()
                .endsWith("." + pkg.fileType.lowercase())
        ) {
            problems += "file type is not .${pkg.fileType}"
        }

        // Checksum: the integrity gate.
        val expected = pkg.sha256?.lowercase()
        if (expected == null) {
            problems += "no verified checksum to check against"
        } else if (stagedBytes.isNotEmpty() &&
            sha256Hex(stagedBytes) != expected
        ) {
            problems += "checksum (SHA-256) does not match — the file " +
                "may be corrupt or tampered with"
        }

        // Provenance: must come from the official host over HTTPS.
        val fromHost = downloadedFromUrl.removePrefix("https://")
            .substringBefore("/").lowercase()
        if (!downloadedFromUrl.startsWith("https://") ||
            pkg.sourceHost.isBlank() || fromHost != pkg.sourceHost
        ) {
            problems += "it did not come from the official source"
        }

        // Licence must be known before anything is installed.
        if (pkg.licence.isBlank() ||
            pkg.licence.contains("unknown", ignoreCase = true) ||
            pkg.licence.contains("depends", ignoreCase = true)
        ) {
            problems += "licence is not verified"
        }

        // Compatibility with this phone.
        if (pkg.minAndroidSdk > 0 && device.androidSdk in 1 until
            pkg.minAndroidSdk
        ) {
            problems += "needs a newer Android version"
        }
        if (pkg.supportedAbis.isNotEmpty() && device.abis.isNotEmpty() &&
            device.abis.none { it in pkg.supportedAbis }
        ) {
            problems += "does not fit this phone's processor"
        }

        return VerificationResult(problems.isEmpty(), problems)
    }
}

/**
 * The model catalogue for this build. Every entry is honestly
 * download-disabled: official per-model sources, checksums, sizes and
 * licences have not been verified yet, and no engine is bundled.
 * Platform features (Android voice/documents) need no package.
 */
object LocalModelCatalogue {

    val packages: List<ModelPackage> = LocalEngineRegistry.engines
        .filter { !it.platformWorking }
        .map { engine ->
            ModelPackage(
                id = engine.id + "-model",
                engineId = engine.id,
                name = engine.name + " model",
                languages = engine.languages,
                runtime = engine.name,
                licence = engine.licence,
                sourceUrl = "",
                sha256 = null,
                fileType = "",
                offlineNote = engine.offlineNote,
                limitsNote = engine.limitsNote.ifBlank {
                    "Not included in this version. Download opens only " +
                        "after the official source, size, checksum and " +
                        "licence are verified."
                },
            )
        }

    fun forEngine(engineId: String): ModelPackage? =
        packages.firstOrNull { it.engineId == engineId }

    /** Storage used by installed optional packages (bytes). */
    fun installedBytes(records: Map<String, InstallRecord>): Long =
        records.values.filter { it.installed }.sumOf { it.installedBytes }
}

/** Codec for per-engine install/test records (additive DataStore key). */
object InstallRecordCodec {
    fun encode(records: Map<String, InstallRecord>): String =
        records.values.joinToString(";") { r ->
            listOf(
                r.engineId,
                if (r.installed) "1" else "0",
                r.version.replace(";", " ").replace(":", " "),
                r.installedBytes.toString(),
                if (r.integrityVerified) "1" else "0",
                if (r.loadTestPassed) "1" else "0",
                if (r.functionalTestPassed) "1" else "0",
                r.lastTestMillis.toString(),
                if (r.failed) "1" else "0",
                r.lastTestNote.replace(";", " ").replace(":", " ").take(160),
            ).joinToString(":")
        }

    fun decode(stored: String?): Map<String, InstallRecord> {
        if (stored.isNullOrBlank()) return emptyMap()
        return stored.split(";").mapNotNull { token ->
            val f = token.split(":")
            if (f.size < 10 || f[0].isBlank()) {
                null
            } else {
                val record = InstallRecord(
                    engineId = f[0],
                    installed = f[1] == "1",
                    version = f[2],
                    installedBytes = f[3].toLongOrNull() ?: 0,
                    integrityVerified = f[4] == "1",
                    loadTestPassed = f[5] == "1",
                    functionalTestPassed = f[6] == "1",
                    lastTestMillis = f[7].toLongOrNull() ?: 0,
                    failed = f[8] == "1",
                    lastTestNote = f.drop(9).joinToString(":"),
                )
                record.engineId to record
            }
        }.toMap()
    }
}
