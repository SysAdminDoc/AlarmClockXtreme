import java.util.Properties
import java.util.zip.ZipFile
import java.io.FileInputStream
import org.gradle.api.GradleException

// AlarmClockXtreme v1.17.0
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.sysadmindoc.alarmclock"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.sysadmindoc.alarmclock"
        minSdk = 26
        targetSdk = 37
        versionCode = 139
        versionName = "1.17.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    // Release signing - reads from keystore.properties (not committed to git)
    // Create keystore.properties in project root with:
    //   storeFile=path/to/keystore.jks
    //   storePassword=...
    //   keyAlias=...
    //   keyPassword=...
    signingConfigs {
        create("release") {
            val keystorePropertiesFile = rootProject.file("keystore.properties")
            if (keystorePropertiesFile.exists()) {
                val keystoreProperties = Properties()
                keystoreProperties.load(FileInputStream(keystorePropertiesFile))
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystorePropertiesFile = rootProject.file("keystore.properties")
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("releaseVerify") {
            // Identical R8/resource-shrinking config to release, without a
            // signing key, so CI can run dexdump constructor checks and the
            // 40 MiB F-Droid budget gate without weakening verifyReleaseSigning
            // on actual release artifacts.
            initWith(getByName("release"))
            signingConfig = null
            matchingFallbacks += listOf("release")
        }
        create("profile") {
            // The release code with its real names, for :baselineprofile to run.
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            // en-XA (accented, longer text) and ar-XB (mirrored, right to left)
            // show clipping and leftover English before a translator does.
            // Set one per app: adb shell cmd locale set-app-locales
            // com.sysadmindoc.alarmclock.debug --locales en-XA
            isPseudoLocalesEnabled = true
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            manifestPlaceholders["wearActionBridgeEnabled"] = "true"
        }
        create("fdroid") {
            dimension = "distribution"
            manifestPlaceholders["wearActionBridgeEnabled"] = "false"
        }
    }

    // Required for F-Droid reproducible builds
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            // Robolectric needs the merged manifest/resources to bootstrap.
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // One JVM runs the whole Robolectric suite (1,200+ tests), which
            // outgrew Gradle's 512 MB default test heap. Robolectric 4.17+
            // also requires exposing jdk.internal.access on SDK 36+ sandboxes.
            all {
                it.maxHeapSize = "1536m"
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
            }
        }
    }

    lint {
        error += "HardcodedText"
        error += "ProtectedPermissions"
        error += "ExportedService"
        error += "UnsafeProtectedBroadcastReceiver"
    }

    // v1.7.1: yt-dlp needs `libpython.zip.so` extracted to the lib/ABI dir so
    // it can read the bundled Python source on first init. AGP 8 defaults to
    // packing native libs *inside* the APK (faster start, smaller installs)
    // but yt-dlp expects them on disk. Forcing legacy packaging is what the
    // Aura app does for the same reason.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
}

val releaseArtifactTasks = setOf(
    "assembleRelease",
    "assemblePlayRelease",
    "bundleRelease",
    "bundlePlayRelease",
    "assembleFdroidRelease",
    "bundleFdroidRelease"
)

tasks.matching { it.name in releaseArtifactTasks }.configureEach {
    dependsOn(rootProject.tasks.named("verifyReleaseSigning"))
    dependsOn(rootProject.tasks.named("verifyReleaseMetadata"))
}

val fdroidReleaseApk = layout.buildDirectory.file("outputs/apk/fdroid/release/app-fdroid-release.apk")
val fdroidCiReleaseApk = layout.buildDirectory.file("outputs/apk/fdroid/releaseVerify/app-fdroid-releaseVerify-unsigned.apk")

fun verifyApkSizeBudget(apk: File) {
    check(apk.isFile) {
        "F-Droid release APK was not produced: ${apk.path}"
    }
    val maxBytes = 40L * 1024L * 1024L
    check(apk.length() <= maxBytes) {
        "F-Droid release APK is ${apk.length() / (1024.0 * 1024.0)} MiB; maximum is 40 MiB."
    }
}

val verifyFdroidReleaseSize = tasks.register("verifyFdroidReleaseSize") {
    group = "verification"
    description = "Keep the F-Droid release APK below the documented 40 MiB budget."
    dependsOn("assembleFdroidRelease")
    inputs.file(fdroidReleaseApk)

    doLast {
        verifyApkSizeBudget(fdroidReleaseApk.get().asFile)
    }
}

val verifyFdroidCiReleaseSize = tasks.register("verifyFdroidCiReleaseSize") {
    group = "verification"
    description = "Keep the unsigned CI F-Droid R8-shrunk APK below the documented 40 MiB budget."
    dependsOn("assembleFdroidReleaseVerify")
    inputs.file(fdroidCiReleaseApk)

    doLast {
        verifyApkSizeBudget(fdroidCiReleaseApk.get().asFile)
    }
}

// #85: R8 full mode dropped the no-argument constructors WorkManager builds its
// InputMergers with by reflection, so every one-time job (the widget, sunrise
// lights, webhook retries, the boot reschedule) failed in release builds while
// debug builds were fine. This reads the shrunk APK's dex and fails when one of
// these classes has lost that constructor. A required class must also be there;
// an optional one may be removed whole when nothing uses it (the app never asks
// for ArrayCreatingInputMerger, so R8 drops it), but if it stays it must work.
val reflectivelyConstructedClasses = mapOf(
    // The default merger of every OneTimeWorkRequest.
    "androidx.work.OverwritingInputMerger" to true,
    "androidx.work.ArrayCreatingInputMerger" to false,
)

fun verifyDexConstructors(
    apkFile: File,
    sdkDir: File,
    buildToolsVersion: String,
    workDir: File,
    expectedClasses: Map<String, Boolean>
) {
    val executable = if (System.getProperty("os.name").startsWith("Windows")) "dexdump.exe" else "dexdump"
    val dexdump = sdkDir.resolve("build-tools/$buildToolsVersion/$executable")
    check(dexdump.isFile) { "dexdump not found at ${dexdump.path}" }

    workDir.deleteRecursively()
    workDir.mkdirs()
    val dexFiles = mutableListOf<File>()
    ZipFile(apkFile).use { zip ->
        zip.entries().asSequence()
            .filter { it.name.matches(Regex("classes\\d*\\.dex")) }
            .forEach { entry ->
                val out = File(workDir, entry.name)
                zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                dexFiles += out
            }
    }
    check(dexFiles.isNotEmpty()) { "No classes*.dex in ${apkFile.path}" }

    val present = mutableSetOf<String>()
    val withNoArgConstructor = mutableSetOf<String>()
    dexFiles.forEach { dex ->
        val process = ProcessBuilder(dexdump.path, dex.path).redirectErrorStream(true).start()
        var currentClass: String? = null
        var readingConstructor = false
        process.inputStream.bufferedReader().useLines { lines ->
            lines.map { it.trim() }.forEach { line ->
                when {
                    line.startsWith("Class descriptor") -> {
                        currentClass = line.substringAfter("'L").substringBefore(";'").replace('/', '.')
                        present += currentClass!!
                        readingConstructor = false
                    }
                    line.startsWith("name") -> readingConstructor = line.endsWith("'<init>'")
                    line.startsWith("type") && readingConstructor -> {
                        if (line.endsWith("'()V'")) currentClass?.let { withNoArgConstructor += it }
                        readingConstructor = false
                    }
                }
            }
        }
        check(process.waitFor() == 0) { "dexdump failed on ${dex.name}" }
    }

    val problems = expectedClasses.mapNotNull { (name, required) ->
        when {
            name !in present -> "$name is missing".takeIf { required }
            name !in withNoArgConstructor -> "$name has no no-argument constructor"
            else -> null
        }
    }
    check(problems.isEmpty()) {
        "R8 stripped what a library builds by reflection, so that work fails at runtime:\n" +
            problems.joinToString("\n")
    }
}

val verifyFdroidReleaseConstructors = tasks.register("verifyFdroidReleaseConstructors") {
    group = "verification"
    description = "Fail when R8 strips a constructor a library calls by reflection from the F-Droid release."
    dependsOn("assembleFdroidRelease")
    inputs.file(fdroidReleaseApk)
    val sdkDirectory = androidComponents.sdkComponents.sdkDirectory
    val buildToolsVersion = android.buildToolsVersion

    doLast {
        verifyDexConstructors(
            apkFile = fdroidReleaseApk.get().asFile,
            sdkDir = sdkDirectory.get().asFile,
            buildToolsVersion = buildToolsVersion,
            workDir = temporaryDir,
            expectedClasses = reflectivelyConstructedClasses
        )
    }
}

val verifyFdroidCiReleaseConstructors = tasks.register("verifyFdroidCiReleaseConstructors") {
    group = "verification"
    description = "Fail when R8 strips a constructor a library calls by reflection from the unsigned CI F-Droid build."
    dependsOn("assembleFdroidReleaseVerify")
    inputs.file(fdroidCiReleaseApk)
    val sdkDirectory = androidComponents.sdkComponents.sdkDirectory
    val buildToolsVersion = android.buildToolsVersion

    doLast {
        verifyDexConstructors(
            apkFile = fdroidCiReleaseApk.get().asFile,
            sdkDir = sdkDirectory.get().asFile,
            buildToolsVersion = buildToolsVersion,
            workDir = temporaryDir,
            expectedClasses = reflectivelyConstructedClasses
        )
    }
}
verifyFdroidReleaseSize.configure { dependsOn(verifyFdroidReleaseConstructors) }
verifyFdroidCiReleaseSize.configure { dependsOn(verifyFdroidCiReleaseConstructors) }

val verifyRoomSchemaExports = tasks.register("verifyRoomSchemaExports") {
    group = "verification"
    description = "Reject Room schema exports changed by a debug build until they are reviewed and committed."
    dependsOn("kspFdroidDebugKotlin", "kspPlayDebugKotlin")

    doLast {
        fun runGit(vararg arguments: String): Pair<Int, String> {
            val process = ProcessBuilder(listOf("git") + arguments.toList())
                .directory(rootProject.rootDir)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            return process.waitFor() to output
        }

        val (workingTreeExit, workingTreeDiff) = runGit("diff", "--exit-code", "--", "app/schemas")
        check(workingTreeExit == 0) {
            "Room schema exports changed after the debug build. Review and commit app/schemas before continuing.\n$workingTreeDiff"
        }
        val (stagedExit, stagedDiff) = runGit("diff", "--cached", "--exit-code", "--", "app/schemas")
        check(stagedExit == 0) {
            "Room schema exports are staged but not committed. Review and commit app/schemas before continuing.\n$stagedDiff"
        }
        val (statusExit, status) = runGit("status", "--short", "--untracked-files=all", "--", "app/schemas")
        check(statusExit == 0 && status.isBlank()) {
            "Room schema exports contain untracked changes. Review and commit app/schemas before continuing.\n$status"
        }
    }
}

/**
 * The two files the guard skips, and why each one is not a translation gap.
 *
 * This started at 30 files on 2026-08-22 when the guard was pointed at the
 * whole app package instead of just `ui/`. Everything else on it has been
 * drained. What is left is English that is supposed to stay English:
 *
 *  - SupportExportManager writes the crash-log section of the support bundle,
 *    which a maintainer reads. The rest of that bundle is English headings and
 *    reason codes for the same reason.
 *  - WebhookService builds a sample JSON payload ("Test Alarm", "12:00 PM")
 *    that goes to somebody else's endpoint. Translating a wire value would
 *    break the consumer, not localise it.
 *
 * Adding a third entry means shipping English a translator cannot reach, so it
 * needs a reason written here, not just a filename.
 */
val unlocalizedComposeFiles = setOf(
    "data/support/SupportExportManager.kt",
    "service/WebhookService.kt"
)

val primaryComposeScreenFiles: List<File> = fileTree("src/main/java/com/sysadmindoc/alarmclock") {
    include("**/*.kt")
}.files
    .sortedBy { it.path }
    .filterNot { candidate ->
        unlocalizedComposeFiles.any { suffix ->
            candidate.invariantSeparatorsPath.endsWith(suffix)
        }
    }

val verifyLocalizedPrimaryScreens = tasks.register("verifyLocalizedPrimaryScreens") {
    group = "verification"
    // Deliberately narrow: this rejects literals in the shapes listed below, not
    // "all hardcoded text". It cannot tell a `when` arm feeding a Text from one
    // feeding an API query parameter, and it does not follow a string through a
    // local val. Say what it does, so nobody reads a green run as proof the
    // screens hold no English.
    description = "Rejects literals passed to Text(), to a known text attribute, " +
        "to a Toast or a snackbar, or returned from a branch or a return statement " +
        "that reads like copy, plus copy-shaped literals handed to a feedback sink, " +
        "an Icon's content description, add(), an enum constant or a prompt field, " +
        "anywhere in the app package except the files listed in unlocalizedComposeFiles."
    inputs.files(primaryComposeScreenFiles)
    // Taken at configuration time so doLast never reaches back into the script.
    val screenFiles = primaryComposeScreenFiles
    val appProjectDir = projectDir

    doLast {
        // Attributes that carry text a person reads. An earlier version of this
        // task anchored the literal to `[A-Za-z]`, which let every interpolated
        // string ("$wins CPU") through, and only looked at a handful of
        // attribute names.
        val uiTextAttributes = listOf(
            "text", "contentDescription", "title", "description", "supportingText",
            "onClickLabel", "stateDescription", "overline", "actionLabel", "summary",
            "statusLabel", "subtitle", "headline", "message", "placeholder", "hint",
            "caption", "helperText", "errorText", "emptyText", "value"
        ).joinToString("|")
        // Assigning a literal to one of those attributes is unambiguously UI.
        // `\bText\(` needs a word boundary, so a composable whose name merely
        // ends in "Text" (ChallengeSupportText) used to slip past; match any
        // identifier ending in Text instead.
        val directUiLiteralPatterns = listOf(
            Regex("""\b[A-Za-z]*Text\s*\(\s*"([^"\r\n]*)""""),
            Regex("""\b(?:$uiTextAttributes)\s*=\s*"([^"\r\n]*)""""),
            // Text that never touches a Compose attribute but is still read.
            Regex("""Toast\.makeText\s*\([^,]*,\s*"([^"\r\n]*)""""),
            Regex("""\bshowSnackbar\s*\(\s*"([^"\r\n]*)""""),
            // Notification and tile builders. These are setter calls, not
            // assignments, so neither pattern above could see them, and every
            // one of them is a line on the lock screen.
            Regex(
                """\.set(?:ContentTitle|ContentText|SubText|Ticker|ContentDescription)""" +
                    """\s*\(\s*"([^"\r\n]*)""""
            )
        )
        // `text = if (x) "A" else "B"` and `Outcome.WIN -> "You won"`: the
        // literal never sits directly after the `=`, so the patterns above
        // cannot see it. Nothing here says whether the branch feeds a Text or
        // an API query parameter, so these only fire on something that reads
        // like copy: a capitalised word, or more than one word. That lets a
        // lowercase single-word label through ("low", "moderate"), which is the
        // price of not flagging every "celsius"/"kmh"/"unknown" wire value.
        // Two shapes the guard was blind to until 2026-08-22, each of
        // which had shipped English past a green run: a lambda whose
        // entire body is a literal, and a literal assigned to a name
        // that reads like display state.
        val uiStateNames = "[A-Za-z]*(?:Status|Label|Message|Title|Hint|Summary|Caption)"
        val branchLiteralPatterns = listOf(
            Regex("""(?:->|\belse\b|\?|:)\s*"([^"\r\n]*)"\s*(?:\r?\n|,|\)|\})"""),
            Regex("""\bif\s*\([^()]*(?:\([^()]*\)[^()]*)*\)\s*"([^"\r\n]*)""""),
            // `return "Next occurrence: $x"`. A helper that hands a sentence
            // back to its caller is the same violation as one that passes it to
            // Text(); this shape was missed until 2026-08-22 and hid the alarm
            // card's next-occurrence line, four Bedtime room-noise labels and
            // the voice and handwriting challenge statuses.
            Regex("""\breturn(?:@[A-Za-z_][A-Za-z0-9_]*)?\s+"([^"\r\n]*)""""),
            // `ifBlank { "Alarm details" }`: a fallback whose whole body is
            // copy. Deliberately only ifBlank/ifEmpty, not any lambda: a
            // bare `{ "..." }` also matches every require/check message,
            // which is a developer diagnostic and not a translator's
            // problem.
            Regex("""\bif(?:Blank|Empty)\s*\{\s*"([^"\r\n]*)"\s*\}"""),
            // `localStatus = "Listening."`: a local a Text reads later.
            Regex("""\b$uiStateNames\s*=\s*"([^"\r\n]*)"""")
        )
        val looksLikeCopy = Regex("""^[A-Z].*|.*\s.*""")
        // Animation debug names passed as `label = ...` to animateFloat and
        // rememberInfiniteTransition. They never reach a user, and translating
        // them would be meaningless. Checked only against `label =`, so a real
        // `Text("funnel")` is still a violation.
        val nonUiComposeLabels = setOf(
            "alarmPulse", "pulseScale", "pulseAlpha", "shake", "shakeAnim", "nfcPulse",
            "nfcAlpha", "sheep-drift", "sheep-drift-value", "icon_scale", "loading-card",
            "loading-alpha", "skeleton-block", "skeleton-alpha", "funnel", "funnel-rotation",
            "funnel-drift", "glowAlpha", "burnInDrift", "driftX", "driftY", "timer-pulse",
            "key-press-scale", "barcodeScan", "scanLine", "dotWidth\$index",
            "driftPhaseX", "driftPhaseY", "label_color"
        )
        val animationLabelPattern = Regex("""\blabel\s*=\s*"([^"\r\n]*)"""")
        // Shapes that shipped English past a green run until 2026-12-18. Each
        // one also matches plenty of non-UI code, so they only fire on a
        // literal that reads like copy (see readsLikeCopy below), and never on
        // a comment line.
        val strictCopyPatterns = listOf(
            // emitFeedback("Alarm duplicated"): a sink that becomes a snackbar.
            Regex("""\b(?:emitFeedback|setStatus|showFeedback|postFeedback)\s*\(\s*"([^"\r\n]*)""""),
            // Icon(Icons.Default.Clear, "Clear search"): the second positional
            // argument is the content description.
            Regex("""\b(?:Icon|Image)\s*\(\s*[^,()"]*(?:\([^()]*\)[^,()"]*)?,\s*"([^"\r\n]*)""""),
            // `} else {\n "Calmer window."\n }` and `x -> { "..." }`: an arm
            // whose whole block is a literal, which the branch shapes above
            // miss because of the brace.
            Regex("""(?:\belse|->)\s*\{\s*"([^"\r\n]*)"\s*\}"""),
            Regex("""\bif\s*\([^()]*(?:\([^()]*\)[^()]*)*\)\s*\{\s*"([^"\r\n]*)"\s*\}"""),
            // `val noiseBaselineLabel: String = "No baseline"` in a UI state class.
            Regex(
                """\b[A-Za-z]*(?:Status|Label|Message|Title|Hint|Summary|Caption|Helper|Error|Prompt|Description)""" +
                    """\s*:\s*String\??\s*=\s*"([^"\r\n]*)""""
            ),
            Regex("""\b[A-Za-z]*(?:Helper|Error|Prompt)\s*=\s*"([^"\r\n]*)""""),
            // buildList { add("Webhook signing secret") } feeding a preview.
            Regex("""\badd\s*\(\s*"([^"\r\n]*)"\s*\)"""),
            // ROCK("<emoji>", "Rock"): an enum constant's display name.
            Regex(
                """^[ \t]*[A-Z][A-Z0-9_]*\s*\((?:[^()"\r\n]|"[^"\r\n]*")*?,\s*"([^"\r\n]*)"\s*\)[ \t]*[,;]?[ \t]*(?://[^\r\n]*)?$""",
                RegexOption.MULTILINE
            ),
            // 3 to "Limit strenuous outdoor activity.": a pair feeding a label.
            Regex("""\bto\s+"([^"\r\n]*)""""),
            // ChronotypeQuestion(prompt = "When does your energy peak?").
            Regex("""\b(?:prompt|helper|displayName)\s*=\s*"([^"\r\n]*)"""")
        )
        val commentLead = Regex("""^\s*(?://|\*|/\*)""")
        val anyWhitespace = Regex("""\s""")
        val lowercaseLetter = Regex("""[a-z]""")
        // What is left once every `$x` and `${...}` is removed: only that part
        // is English a translator would have to touch.
        val interpolation = Regex("""\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_]*""")
        val wireConstant = Regex("""^[A-Z0-9_]+$""")
        // A URL is an address, not copy. Translating "https://www.windy.com/..."
        // would break the radar card rather than localise it. Spotify's own
        // URIs ("spotify:playlist:<id>") have no "//" but are addresses too.
        val urlLiteral = Regex("""^(?:[A-Za-z][A-Za-z0-9+.\-]*://|spotify:)""")
        // SimpleDateFormat / DateTimeFormatter patterns are not prose.
        val dateFormatPattern = Regex("""^[hHmMsSaEdDMyLZzGwWkKubB:./,•\s'\-]+$""")
        // A literal holding a nested one ("${String.format("%02d", n)}") cannot be
        // captured by a regex that stops at the first quote, so what these
        // patterns see is a fragment, not the string. Skip the truncation.
        val truncatedByNesting = Regex("""\$\{[^}]*$""")
        // A file name the code builds ("${stem}_$n.jpg") names a file on disk.
        // Checked with the interpolations dropped outright, since the space
        // they leave behind above is what made it read like copy.
        val fileNameLiteral = Regex(
            """^[\w.\-]*\.(?:jpe?g|png|webp|gif|json|txt|csv|log|zip|db|mp3|m4a|ogg|wav|mp4)$"""
        )
        // A run of three letters is the shortest thing worth translating. It
        // also skips the "es"/"ies" suffix fragments some strings concatenate
        // for English plurals; those need a <plurals>, not a resource, and are
        // tracked separately.
        val translatableRun = Regex("""[A-Za-z]{3}""")
        val violations = mutableSetOf<String>()

        screenFiles.forEach { sourceFile ->
            val source = sourceFile.readText()
            val report = { match: MatchResult, requireCopyShape: Boolean ->
                val literal = match.groupValues[1]
                val bare = interpolation.replace(literal, " ").trim()
                val isProse = translatableRun.containsMatchIn(bare) &&
                    !wireConstant.matches(bare) &&
                    !urlLiteral.containsMatchIn(bare) &&
                    !dateFormatPattern.matches(bare) &&
                    !truncatedByNesting.containsMatchIn(literal) &&
                    !fileNameLiteral.matches(interpolation.replace(literal, "")) &&
                    (!requireCopyShape || looksLikeCopy.matches(bare))
                if (isProse) {
                    val line = source.take(match.range.first).count { it == '\n' } + 1
                    violations += "${sourceFile.relativeTo(appProjectDir)}:$line: \"$literal\""
                }
            }
            directUiLiteralPatterns.forEach { pattern ->
                pattern.findAll(source).forEach { report(it, false) }
            }
            branchLiteralPatterns.forEach { pattern ->
                pattern.findAll(source).forEach { report(it, true) }
            }
            animationLabelPattern.findAll(source).forEach { match ->
                if (match.groupValues[1] !in nonUiComposeLabels) report(match, false)
            }
            // Stricter than looksLikeCopy: with every `$x` read as a word,
            // the literal has a space or starts with a capital, and what is
            // left of it holds a lowercase letter. That keeps ids
            // ("alarm-$id-$at") and SQL ("${BEGIN} < ? AND ...") out.
            strictCopyPatterns.forEach { pattern ->
                pattern.findAll(source).forEach { match ->
                    val literalStart = match.groups[1]?.range?.first ?: match.range.first
                    val lineStart = source.lastIndexOf('\n', literalStart) + 1
                    val literal = match.groupValues[1]
                    val shape = interpolation.replace(literal, "x")
                    val readsLikeCopy =
                        (anyWhitespace.containsMatchIn(shape) || shape.firstOrNull()?.isUpperCase() == true) &&
                            lowercaseLetter.containsMatchIn(interpolation.replace(literal, " "))
                    if (!commentLead.containsMatchIn(source.substring(lineStart, literalStart)) && readsLikeCopy) {
                        report(match, true)
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Hardcoded primary-screen UI text must use stringResource(...):\n" +
                    violations.sorted().joinToString("\n")
            )
        }
    }
}

tasks.matching { it.name == "check" || it.name.startsWith("lint") }.configureEach {
    dependsOn(verifyLocalizedPrimaryScreens)
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(verifyRoomSchemaExports)
    dependsOn(rootProject.tasks.named("verifyReleaseMetadata"))
}

// Hilt 2.61 brings a Kotlin metadata reader that stops at Kotlin 2.4. Drop this
// once a Hilt release reads 2.5.
configurations.configureEach {
    if (name.startsWith("hiltAnnotationProcessor")) {
        resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")
    }
}

dependencies {
    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    // Compose UI
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Core Android
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.activity:activity-compose:1.13.0")

    // Barcode challenge camera scan (#51). zxing-cpp 3.1 and later need the
    // Kotlin 2.3.20 stdlib or newer, which the Kotlin 2.4 build resolves.
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("io.github.zxing-cpp:android:3.2.2")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.10.2")

    // Quarterly freshness review 2026-07-15: NewPipe 0.26.3,
    // youtubedl-android 0.18.1, and OkHttp 5.4.0 are current stable; Moshi was
    // updated to 1.15.2. Room moved to 2.8.5 with the AGP 9 / KSP2 migration
    // (2026-11-15). WorkManager 2.12.0 (2026-12-18, #85) needs compileSdk 35 and
    // keeps the InputMerger constructors that 2.9.1 lost to R8 full mode.
    // OkHttp 5.5.1, androidx.hilt 1.4.0 and lifecycle 2.11 refuse to build
    // below compileSdk 37 (checkAarMetadata), so they moved with it
    // (2026-12-18).

    // Room
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-compiler:2.61")
    implementation("androidx.hilt:hilt-lifecycle-viewmodel-compose:1.4.0")
    // Hilt WorkManager integration (F5, F13, F15 workers)
    implementation("androidx.hilt:hilt-work:1.4.0")
    ksp("androidx.hilt:hilt-compiler:1.4.0")

    // WorkManager (F5, F6, F13, F15)
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // DataStore for preferences
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // Retrofit + Moshi for Open-Meteo weather API and Nager.Date holidays
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-moshi:3.0.0")
    implementation("com.squareup.moshi:moshi:1.15.2")
    ksp("com.squareup.moshi:moshi-kotlin-codegen:1.15.2")
    // OkHttp (explicit — also used by WebhookService and HueSunriseWorker).
    // 5.x adds an HTTP/2 total-header-size limit (resource-exhaustion guard).
    implementation("com.squareup.okhttp3:okhttp:5.5.1")

    // Glance widget
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")

    // Coroutines (unified with the :wear module on 1.11.0)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Media3 / ExoPlayer is the alarm audio backend. When it cannot play,
    // startMedia3DefaultFallback drops into the MediaPlayer path in AlarmService.
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    // HLS (.m3u8) radio streams (#65). Media3 finds the module by reflection
    // and picks it from the address's extension, for the alarm and the preview.
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")

    // YouTube alarm-sound download (play flavor only — bundles a native Python
    // interpreter that isn't F-Droid-compatible, so the f-droid flavor uses a
    // stub implementation that returns "not available in this build"). Ported
    // from the Aura/FreeVibe app (~/repos/Aura).
    "playImplementation"("io.github.junkfood02.youtubedl-android:library:0.18.1")
    // NewPipe Extractor — drives the in-dialog YouTube search ("rooster
    // crowing alarm" -> list of short clips you can tap to download). Keep on
    // the current 0.27.x line (Java 17) for YouTube integrity/poToken fixes.
    // JitPack repo declared in settings.gradle.kts.
    "playImplementation"("com.github.teamnewpipe:NewPipeExtractor:v0.27.3")
    // Wear OS Data Layer bridge (play flavor only). F-Droid keeps the wearable
    // bridge as a no-op because Play Services is proprietary.
    "playImplementation"("com.google.android.gms:play-services-wearable:20.0.1")
    // Health Connect sleep-session reads (play flavor only). F-Droid keeps
    // this out of its dependency graph and binds a no-op repository.
    "playImplementation"("androidx.health.connect:connect-client:1.1.0")
    // ML Kit Digital Ink handwriting recognition (play flavor only). The
    // f-droid flavor binds a no-op recognizer and keeps the typed fallback.
    "playImplementation"("com.google.mlkit:digital-ink-recognition:19.0.0")
    // Commons Compress 1.28.0 references XZ stream classes during release
    // shrinking; keep the support library Play-only with the downloader graph.
    "playImplementation"("org.tukaani:xz:1.10")

    constraints {
        // v1.13.2+ (R5): youtubedl-android 0.18.1 and NewPipeExtractor 0.26.x
        // still resolve stale parser/archive transitives. Keep these as
        // constraints, not direct feature dependencies, so F-Droid remains free
        // of the Play-only downloader graph.
        "playImplementation"("com.fasterxml.jackson.core:jackson-databind:2.23.1") {
            because(
                "GHSA-m8xf-2cr7-77ph (CVE-2026-110879), GHSA-6rrf-47c2-6jh9 (CVE-2026-150521), " +
                    "GHSA-x6mh-m44j-q5vw (CVE-2026-142548), and GHSA-wvjw-39xc-4jxc (CVE-2026-142546) " +
                    "hit 2.18.11; 2.23.1 patches all four cleanly in both OSV and GitHub Advisories"
            )
        }
        "playImplementation"("com.fasterxml.jackson.core:jackson-core:2.23.1") {
            because("Keep Jackson core aligned with constrained jackson-databind")
        }
        "playImplementation"("com.fasterxml.jackson.core:jackson-annotations:2.20") {
            because("Jackson 2.20+ freezes jackson-annotations at 2.20 on Maven Central")
        }
        "playImplementation"("org.apache.commons:commons-compress:1.28.0") {
            because("OSV reports multiple advisories against the youtubedl-android transitive 1.12")
        }
        "playImplementation"("commons-io:commons-io:2.20.0") {
            because("OSV reports advisories against the youtubedl-android transitive 2.5")
        }
        "playImplementation"("org.mozilla:rhino:1.9.3") {
            because(
                "GHSA-xgh8-rfvw-459v (ClassShutter bypass), GHSA-f4j5-jgvj-7xmv (unsafe serialization), " +
                    "and GHSA-xw97-gmxq-pqhm hit 1.8.1; 1.9.3 requires minSdk >= 26, which this app sets"
            )
        }
        "playImplementation"("org.mozilla:rhino-engine:1.9.3") {
            because("Keep Rhino engine aligned with constrained Rhino runtime")
        }
        "playImplementation"("org.jsoup:jsoup:1.24.1") {
            because("OSV GHSA-pmhh-3w7g-xqp8 is fixed in jsoup 1.23.1+; aligned with NewPipeExtractor v0.27.3")
        }
        // Both flavors: fdroid resolves Guava transitively too, not just the Play-only Health Connect graph.
        implementation("com.google.guava:guava:33.8.0-android") {
            because("GHSA-v5x9-67m3-7m56 (CVE-2026-118042) hits 33.7.2-android; 33.8.0-android is clean")
        }
    }

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    // Robolectric Compose tests: AlarmFiringScreenLayoutTest renders the firing
    // screen at phone sizes and checks what's on screen without scrolling.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // WorkManager test harness: drives WebhookRetryWorker.doWork() in the JVM so
    // the outcome->Result / retry-cap mapping is unit-tested without a device.
    testImplementation("androidx.work:work-testing:2.12.0")
    // TestNavHostController: TabNavigationTest drives the bottom-bar back stack.
    testImplementation("androidx.navigation:navigation-testing:2.10.2")
    // Drift guard: BackupManagerSettingsDriftTest reflects over AppSettings /
    // SettingsBackup constructor parameters so a new settings field can't ship
    // without a backup round-trip again.
    testImplementation(kotlin("reflect"))
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    // Room's schema reader needs 1.8.1, and an instrumented test runs with the app's copy (1.7.3).
    debugRuntimeOnly("org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    // Espresso before 3.7.0 breaks on Android 17's new message queue at targetSdk 37.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    // MainScreensDeviceTest: the rendered screens, with Accessibility Scanner's checks.
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4-accessibility")
}
