package com.arend.freedom.tools.apkanalyzer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arend.freedom.core.termux.Termux
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The native-analysis side of the screen. */
data class AnalyzeState(
    val loading: Boolean = false,
    val report: ApkReport? = null,
    val failed: Boolean = false,
)

/** Where the Termux backend stands, plus which decompiler the user picked. */
enum class TermuxStatus { UNKNOWN, CHECKING, NEEDS_APP, NEEDS_PERMISSION, NEEDS_SETUP, NEEDS_PKG, INSTALLING, READY }

data class TermuxUi(
    val status: TermuxStatus = TermuxStatus.UNKNOWN,
    val tool: Decompiler.Tool = Decompiler.Tool.JADX,
)

/** Result of asking to start a Termux run, so the screen knows what to prompt for. */
enum class StartResult { STARTED, NO_FILE, NO_SECOND, NO_STORAGE }

/**
 * Holds the analysis so rotating the screen doesn't redo it. The native analysis ([ApkAnalyzer])
 * runs here; the Termux decompile runs in [DecompileService] and reports through [DecompileHub].
 */
class AnalyzerViewModel : ViewModel() {
    private val _state = MutableStateFlow(AnalyzeState())
    val state: StateFlow<AnalyzeState> = _state.asStateFlow()

    private val _termux = MutableStateFlow(TermuxUi())
    val termux: StateFlow<TermuxUi> = _termux.asStateFlow()

    /** The analyzed APK, cached as a file so Android and Termux can both read it by path. */
    private var cached: File? = null
    private var cachedName: String = "app.apk"

    /** A second APK, for the version diff. */
    private var second: File? = null
    private var secondName: String = "app.apk"
    private val _hasSecond = MutableStateFlow(false)
    val hasSecond: StateFlow<Boolean> = _hasSecond.asStateFlow()

    // --- Native analysis ------------------------------------------------------------------------

    fun analyze(context: Context, uri: Uri, displayName: String) {
        _state.value = AnalyzeState(loading = true)
        DecompileHub.clear()
        val app = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val file = ApkAnalyzer.copyToCache(app, uri)
            val report = file?.let { runCatching { ApkAnalyzer.analyze(app, it, displayName) }.getOrNull() }
            withContext(Dispatchers.Main) {
                cached?.delete()
                cached = file
                cachedName = displayName
                _state.value = AnalyzeState(loading = false, report = report, failed = report == null)
            }
        }
    }

    fun analyzeInstalled(context: Context, app: InstalledApp) {
        _state.value = AnalyzeState(loading = true)
        DecompileHub.clear()
        val ctx = context.applicationContext
        val name = app.label.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { app.packageName } + ".apk"
        viewModelScope.launch(Dispatchers.IO) {
            val file = ApkAnalyzer.copyPathToCache(ctx, app.sourcePath)
            val report = file?.let { runCatching { ApkAnalyzer.analyze(ctx, it, name) }.getOrNull() }
            withContext(Dispatchers.Main) {
                cached?.delete()
                cached = file
                cachedName = name
                _state.value = AnalyzeState(loading = false, report = report, failed = report == null)
            }
        }
    }

    fun setSecond(context: Context, uri: Uri, displayName: String) {
        val app = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val file = ApkAnalyzer.copyToCache(app, uri)
            withContext(Dispatchers.Main) {
                second?.delete()
                second = file
                secondName = displayName
                _hasSecond.value = file != null
            }
        }
    }

    // --- Termux / decompiler backend ------------------------------------------------------------

    fun setTool(context: Context, tool: Decompiler.Tool) {
        if (_termux.value.tool == tool) return
        _termux.value = _termux.value.copy(tool = tool)
        refreshTermux(context)
    }

    /** Fast checks (app + permission) run inline; the package check needs a Termux round-trip. */
    fun refreshTermux(context: Context) {
        val app = context.applicationContext
        val tool = _termux.value.tool
        when {
            !Termux.isInstalled(app) -> _termux.value = _termux.value.copy(status = TermuxStatus.NEEDS_APP)
            !Termux.hasPermission(app) -> _termux.value = _termux.value.copy(status = TermuxStatus.NEEDS_PERMISSION)
            else -> {
                _termux.value = _termux.value.copy(status = TermuxStatus.CHECKING)
                viewModelScope.launch(Dispatchers.IO) {
                    val out = Termux.run(app, Termux.Scripts.has(tool.binary))
                    val status = when {
                        !out.reached -> TermuxStatus.NEEDS_APP
                        out.error != null -> TermuxStatus.NEEDS_SETUP
                        out.stdout.trim() == "ok" -> TermuxStatus.READY
                        else -> TermuxStatus.NEEDS_PKG
                    }
                    // Only apply if the user hasn't switched tools meanwhile.
                    if (_termux.value.tool == tool) _termux.value = _termux.value.copy(status = status)
                }
            }
        }
    }

    fun installPackage(context: Context) {
        val app = context.applicationContext
        if (_termux.value.status == TermuxStatus.INSTALLING) return
        val tool = _termux.value.tool
        _termux.value = _termux.value.copy(status = TermuxStatus.INSTALLING)
        viewModelScope.launch(Dispatchers.IO) {
            Termux.run(app, Termux.Scripts.install(tool.pkg))
            refreshTermux(app)
        }
    }

    /** Shares the APK to the Freedom folder and runs the chosen decompiler through the service. */
    fun decompile(context: Context): StartResult {
        val file = cached ?: return StartResult.NO_FILE
        val tool = _termux.value.tool
        val path = ApkAnalyzer.shareForTermux(file, cachedName) ?: return StartResult.NO_STORAGE
        val out = ApkAnalyzer.termuxOutputDir(path, if (tool == Decompiler.Tool.JADX) "-jadx" else "-apktool")
        val cmd = when (tool) {
            Decompiler.Tool.JADX -> Decompiler.jadxCommand(path, out)
            Decompiler.Tool.APKTOOL -> Decompiler.apktoolCommand(path, out)
        }
        DecompileService.start(context.applicationContext, tool.binary, cmd)
        return StartResult.STARTED
    }

    /** Decodes both APKs with apktool and diffs them, in one Termux run. */
    fun diff(context: Context): StartResult {
        val a = cached ?: return StartResult.NO_FILE
        val b = second ?: return StartResult.NO_SECOND
        val pathA = ApkAnalyzer.shareForTermux(a, cachedName) ?: return StartResult.NO_STORAGE
        val pathB = ApkAnalyzer.shareForTermux(b, "b-" + secondName) ?: return StartResult.NO_STORAGE
        val dirA = ApkAnalyzer.termuxOutputDir(pathA, "-apktool")
        val dirB = ApkAnalyzer.termuxOutputDir(pathB, "-apktool")
        DecompileService.start(context.applicationContext, "diff", Decompiler.diffApksCommand(pathA, pathB, dirA, dirB))
        return StartResult.STARTED
    }

    fun stopDecompile(context: Context) = DecompileService.stop(context.applicationContext)

    override fun onCleared() {
        cached?.delete()
        second?.delete()
        super.onCleared()
    }
}
