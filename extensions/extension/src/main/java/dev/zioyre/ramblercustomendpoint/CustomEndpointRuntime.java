package dev.zioyre.ramblercustomendpoint;

import android.Manifest;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.inputmethod.EditorInfo;

import dev.zioyre.ramblercustomendpoint.audio.AudioRecordSource;
import dev.zioyre.ramblercustomendpoint.audio.PcmSource;
import dev.zioyre.ramblercustomendpoint.bridge.DictionarySource;
import dev.zioyre.ramblercustomendpoint.bridge.RamblerEnhancementsBridge;
import dev.zioyre.ramblercustomendpoint.protocol.DictationContext;
import dev.zioyre.ramblercustomendpoint.protocol.InputTypes;
import dev.zioyre.ramblercustomendpoint.protocol.StartMessageBuilder;
import dev.zioyre.ramblercustomendpoint.session.DictationSession;
import dev.zioyre.ramblercustomendpoint.session.SessionController;
import dev.zioyre.ramblercustomendpoint.text.EditorBridge;
import dev.zioyre.ramblercustomendpoint.ui.StatusOverlay;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Static entry points invoked from smali hooks injected into Gboard's
 * {@code AgenticDictationExtension}. Every entry point is exception-safe: a bug here can never
 * crash Gboard, and with the custom endpoint OFF every hook returns immediately so stock
 * Gboard / GboardWu / Rambler Enhancements behavior is untouched.
 */
public final class CustomEndpointRuntime {
    static final String TAG = "RamblerCustomEndpoint";
    public static final int CONTEXT_CHARS = 1000;

    /** Test seam: microphone + callback thread + settings source. */
    public interface Environment {
        PcmSource newPcmSource();

        Executor callbackExecutor();

        boolean hasRecordAudioPermission(Context context);
    }

    private static final Environment DEFAULT_ENV = new Environment() {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override
        public PcmSource newPcmSource() {
            return new AudioRecordSource();
        }

        @Override
        public Executor callbackExecutor() {
            return main::post;
        }

        @Override
        public boolean hasRecordAudioPermission(Context context) {
            return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
        }
    };

    private static volatile Environment env = DEFAULT_ENV;
    private static volatile WeakReference<Object> extensionRef = new WeakReference<>(null);
    private static volatile WeakReference<InputMethodService> imeRef = new WeakReference<>(null);
    private static volatile EditorInfo activeEditorInfo;
    private static volatile Context appContext;
    private static DictationSession activeSession;
    private static SessionController activeController;
    private static StatusOverlay overlay;
    private static Context overlayHost;

    private CustomEndpointRuntime() {
    }

    public static void setEnvironmentForTesting(Environment testEnv) {
        env = testEnv == null ? DEFAULT_ENV : testEnv;
    }

    public static synchronized void resetForTesting() {
        if (activeSession != null) {
            activeSession.cancel();
        }
        activeSession = null;
        activeController = null;
        overlay = null;
        overlayHost = null;
        activeEditorInfo = null;
        appContext = null;
        extensionRef = new WeakReference<>(null);
        imeRef = new WeakReference<>(null);
    }

    // --- Hook: LatinIME.<init>()V (before return-void) ---------------------------------------

    public static void onImeCreated(InputMethodService ime) {
        try {
            if (ime != null) {
                imeRef = new WeakReference<>(ime);
                Context app = ime.getApplicationContext();
                if (app != null) {
                    appContext = app;
                }
            }
        } catch (Throwable t) {
            logWarning("onImeCreated failed", t);
        }
    }

    public static synchronized DictationSession activeSessionForTesting() {
        return activeSession;
    }

    public static synchronized SessionController activeControllerForTesting() {
        return activeController;
    }

    // --- Hook: AgenticDictationExtension.onActivateInternal(EditorInfo) (index 0) ------------

    public static void onActivate(Object agenticExtension, EditorInfo editorInfo) {
        try {
            if (agenticExtension != null) {
                extensionRef = new WeakReference<>(agenticExtension);
                Context ctx = hostContext(agenticExtension);
                if (ctx != null) {
                    Context app = ctx.getApplicationContext();
                    appContext = app != null ? app : ctx;
                }
            }
            EditorInfo previous = activeEditorInfo;
            activeEditorInfo = editorInfo;
            if (fieldChanged(previous, editorInfo)) {
                cancelActive();
            }
        } catch (Throwable t) {
            logWarning("onActivate failed", t);
        }
    }

    // --- Hook: AgenticDictationExtension.onDeactivate() (index 0) ----------------------------

    public static void onDeactivate(Object agenticExtension) {
        try {
            cancelActive();
        } catch (Throwable t) {
            logWarning("onDeactivate failed", t);
        }
    }

    // --- Hook: AgenticDictationExtension trigger C()Z (index 0) ------------------------------

    /**
     * Called first thing in the Rambler trigger ({@code maybeShowOnboardingOrEduAndProceed}),
     * which both the Rambler mic key and Rambler Enhancements' Spacebar long-press invoke.
     *
     * @return {@code false} to run the stock Google Rambler flow untouched; {@code true} when this
     *         patch handled the tap (start/stop/cancel of a custom-endpoint dictation), in which case
     *         Google's Rambler stack never runs and no audio or context reaches Google.
     */
    public static boolean interceptTrigger(Object agenticExtension) {
        boolean enabled = false;
        try {
            synchronized (CustomEndpointRuntime.class) {
                if (activeSession != null && !activeSession.isTerminal()) {
                    enabled = true; // Active custom session: never fall through to Google on error.
                    DictationSession.State s = activeSession.state();
                    if (s == DictationSession.State.PROCESSING) {
                        activeSession.cancel();
                    } else {
                        activeSession.stop();
                    }
                    return true;
                }
            }
            if (agenticExtension != null) {
                extensionRef = new WeakReference<>(agenticExtension);
            }
            Context host = hostContext(agenticExtension);
            InputMethodService ime = resolveIme(host);
            Context uiHost = ime != null ? ime : (host != null ? host : appContext);
            Context ctx = host != null ? host : (ime != null ? ime : appContext);
            CustomEndpointSettings.Snapshot settings = CustomEndpointSettings.read(ctx);
            enabled = settings.enabled;
            if (!enabled) {
                return false; // Google Rambler (default): stock path, zero interference.
            }
            if (isStockRamblerBusy(agenticExtension)) {
                // A Google Rambler session started before the toggle flipped: let stock stop it.
                return false;
            }
            StatusOverlay ui = overlayFor(uiHost);
            EndpointUrl endpoint = EndpointUrl.parseOrNull(settings.url);
            if (endpoint == null) {
                ui.flash("Custom endpoint: set a valid ws:// or wss:// gateway URL in settings", 3500);
                return true; // Enabled ⇒ never fall back to Google silently.
            }
            if (ctx == null || !env.hasRecordAudioPermission(ctx)) {
                ui.flash("Custom endpoint: microphone permission is not granted to Gboard", 3500);
                return true;
            }
            startSession(agenticExtension, uiHost, ctx, settings, endpoint, ui);
            return true;
        } catch (Throwable t) {
            logWarning("interceptTrigger failed", t);
            // Fail closed when the user opted into the custom endpoint (privacy), open otherwise.
            return enabled;
        }
    }

    private static InputMethodService resolveIme(Context host) {
        Context cursor = host;
        while (cursor != null) {
            if (cursor instanceof InputMethodService) {
                return (InputMethodService) cursor;
            }
            cursor = cursor instanceof ContextWrapper ? ((ContextWrapper) cursor).getBaseContext() : null;
        }
        return imeRef.get();
    }

    private static void startSession(Object ext, Context host, Context ctx,
            CustomEndpointSettings.Snapshot settings, EndpointUrl endpoint, StatusOverlay ui) {
        EditorBridge editor = EditorBridge.forExtension(ext, host);
        EditorInfo info = activeEditorInfo;
        if (info == null && editor != null) {
            info = editor.editorInfo();
        }
        boolean sensitive = InputTypes.isSensitive(info);
        CharSequence before = editor == null ? null : editor.textBeforeCursor(CONTEXT_CHARS);
        CharSequence after = editor == null ? null : editor.textAfterCursor(CONTEXT_CHARS);
        CharSequence selected = editor == null ? null : editor.selectedText();

        final String packageName = info == null ? null : info.packageName;
        final String inputType = info == null ? "text" : InputTypes.describe(info.inputType);
        final String hint = info == null || info.hintText == null ? null : info.hintText.toString();
        final String beforeStr = before == null ? "" : before.toString();
        final String afterStr = after == null ? "" : after.toString();
        final String selectedStr = selected == null ? "" : selected.toString();
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;

        DictationSession.Config config = new DictationSession.Config();
        config.endpoint = endpoint;
        config.token = settings.token;
        config.sessionId = UUID.randomUUID().toString();
        config.silenceTimeoutMs = settings.silenceTimeoutMs;
        config.startMessage = sessionId -> {
            // Runs on the network thread: slow sources (dictionary, RE rules) stay off main.
            String appName = settings.forwardAppContext ? appLabel(appCtx, packageName) : null;
            List<String> words = settings.forwardDictionaryWords
                    ? DictionarySource.read(appCtx) : Collections.<String>emptyList();
            String reInstruction = settings.reuseRamblerEnhancementsRules
                    ? RamblerEnhancementsBridge.resolveCustomInstruction(appCtx, packageName) : null;
            DictationContext dc = new DictationContext(packageName, appName, inputType, hint,
                    sensitive, beforeStr, selectedStr, afterStr, words, reInstruction);
            return StartMessageBuilder.buildStart(sessionId, settings, dc);
        };

        // getTextBefore/AfterCursor exclude any selection, and commitText replaces the selection,
        // so spacing is judged against the selection's outer edges.
        CharSequence beforeSnap = tail(before, 1);
        CharSequence afterSnap = head(after, 1);
        SessionController controller = new SessionController(settings, editor, ui, beforeSnap,
                afterSnap, ended -> {
                    synchronized (CustomEndpointRuntime.class) {
                        if (activeController == ended) {
                            activeSession = null;
                            activeController = null;
                        }
                    }
                });
        DictationSession session = new DictationSession(
                config, env.newPcmSource(), controller, env.callbackExecutor());
        synchronized (CustomEndpointRuntime.class) {
            activeSession = session;
            activeController = controller;
        }
        session.start();
    }

    private static void cancelActive() {
        DictationSession s;
        synchronized (CustomEndpointRuntime.class) {
            s = activeSession;
        }
        if (s != null && !s.isTerminal()) {
            s.cancel();
        }
    }

    // --- helpers ------------------------------------------------------------------------------

    static Context hostContext(Object ext) {
        Object ctx = EditorBridge.readField(ext, CustomEndpointConfig.AGENTIC_CONTEXT_FIELD);
        if (ctx instanceof Context) {
            return (Context) ctx;
        }
        return null;
    }

    /** Reads {@code ext.c.h().name()} (Rambler UI state enum) like the trigger's own guard. */
    static boolean isStockRamblerBusy(Object ext) {
        try {
            Object uiManager = EditorBridge.readField(ext, CustomEndpointConfig.AGENTIC_UI_MANAGER_FIELD);
            if (uiManager == null) {
                return false;
            }
            java.lang.reflect.Method getter = null;
            for (Class<?> c = uiManager.getClass(); c != null && getter == null; c = c.getSuperclass()) {
                try {
                    getter = c.getDeclaredMethod(CustomEndpointConfig.UI_MANAGER_GET_STATE_METHOD);
                } catch (NoSuchMethodException ignored) {
                    // keep walking
                }
            }
            if (getter == null) {
                return false;
            }
            getter.setAccessible(true);
            Object state = getter.invoke(uiManager);
            if (!(state instanceof Enum)) {
                return false;
            }
            String name = ((Enum<?>) state).name();
            return !("IDLING".equals(name) || "IDLE".equals(name));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean fieldChanged(EditorInfo a, EditorInfo b) {
        if (a == null || b == null) {
            return false;
        }
        boolean samePkg = a.packageName == null ? b.packageName == null : a.packageName.equals(b.packageName);
        return !samePkg || a.fieldId != b.fieldId;
    }

    private static synchronized StatusOverlay overlayFor(Context host) {
        if (overlay == null || overlayHost != host) {
            if (overlay != null) {
                overlay.detach();
            }
            overlay = new StatusOverlay(host);
            overlayHost = host;
        }
        return overlay;
    }

    private static String appLabel(Context ctx, String pkg) {
        if (ctx == null || pkg == null) {
            return null;
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            return label == null ? null : label.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static CharSequence tail(CharSequence s, int n) {
        if (s == null) {
            return null;
        }
        return s.length() <= n ? s : s.subSequence(s.length() - n, s.length());
    }

    static CharSequence head(CharSequence s, int n) {
        if (s == null) {
            return null;
        }
        return s.length() <= n ? s : s.subSequence(0, n);
    }

    static void logWarning(String message, Throwable t) {
        try {
            Log.w(TAG, message, t);
        } catch (Throwable ignored) {
            // Hooks must never throw into Gboard.
        }
    }
}
