package dev.zioyre.ramblercustomendpoint.session;

import dev.zioyre.ramblercustomendpoint.CustomEndpointSettings;
import dev.zioyre.ramblercustomendpoint.bridge.RamblerEnhancementsBridge;
import dev.zioyre.ramblercustomendpoint.text.AppendSpacing;
import dev.zioyre.ramblercustomendpoint.text.EditorBridge;
import dev.zioyre.ramblercustomendpoint.ui.StatusOverlay;

/**
 * Glues a {@link DictationSession} to the editor and the status overlay. Runs on the main thread.
 */
public final class SessionController implements DictationSession.Callbacks {
    public interface Listener {
        void onSessionEnded(SessionController controller);
    }

    private final CustomEndpointSettings.Snapshot settings;
    private final EditorBridge editor;
    private final StatusOverlay overlay;
    private final CharSequence beforeSnapshot;
    private final CharSequence afterSnapshot;
    private final Listener listener;
    private String lastPreview = "";
    private String committedText;

    public SessionController(CustomEndpointSettings.Snapshot settings, EditorBridge editor,
            StatusOverlay overlay, CharSequence beforeSnapshot, CharSequence afterSnapshot,
            Listener listener) {
        this.settings = settings;
        this.editor = editor;
        this.overlay = overlay;
        this.beforeSnapshot = beforeSnapshot;
        this.afterSnapshot = afterSnapshot;
        this.listener = listener;
    }

    /** Latest streaming partial shown in the overlay pill (for tests / diagnostics). */
    public String lastPreview() {
        return lastPreview;
    }

    /** Last text committed to the editor (for tests / diagnostics). */
    public String committedText() {
        return committedText;
    }

    @Override
    public void onStateChanged(DictationSession session, DictationSession.State state) {
        if (overlay != null && settings.statusOverlay) {
            switch (state) {
                case CONNECTING:
                    overlay.show(StatusOverlay.Mode.CONNECTING, "Connecting…");
                    break;
                case LISTENING:
                    overlay.show(StatusOverlay.Mode.LISTENING, "Listening…");
                    break;
                case PROCESSING:
                    overlay.show(StatusOverlay.Mode.PROCESSING, "Processing…");
                    break;
                case CANCELLED:
                    overlay.flash("Dictation cancelled", 1500);
                    break;
                case FINISHED:
                    overlay.hide();
                    break;
                default:
                    break;
            }
        }
        if (state == DictationSession.State.FINISHED
                || state == DictationSession.State.CANCELLED
                || state == DictationSession.State.FAILED) {
            if (listener != null) {
                listener.onSessionEnded(this);
            }
        }
    }

    @Override
    public void onLevel(DictationSession session, int level) {
        if (overlay != null && settings.statusOverlay) {
            overlay.setLevel(level);
        }
    }

    @Override
    public void onPartial(DictationSession session, String stage, String text) {
        // Show live streaming partials in the overlay pill ONLY — never call setComposingText()
        // into the focused editor. Android WebViews, Chrome, and React inputs frequently break
        // composing spans on spaces/punctuation, turning partial[stt] + partial[llm] + final into
        // duplicated text pasted back-to-back. Just like stock Rambler, commit once on onFinal().
        if (!settings.streamingPartials) {
            return;
        }
        String preview = text == null ? "" : text;
        lastPreview = preview;
        if (overlay != null && settings.statusOverlay) {
            overlay.setPreview(preview);
        }
    }

    @Override
    public void onFinal(DictationSession session, String text, String rawTranscript, String mode) {
        String out = text == null ? "" : text;
        if (!out.isEmpty() && settings.ramblerEnhancementsTextPipeline
                && RamblerEnhancementsBridge.hasTextPipeline()) {
            out = RamblerEnhancementsBridge.processCommitText(
                    editor == null ? null : editor.gboardWrapper(), out);
            if (out == null) {
                out = "";
            }
        }
        if (out.trim().isEmpty()) {
            if (overlay != null && settings.statusOverlay) {
                overlay.flash("No speech detected", 1500);
            }
            committedText = "";
            return;
        }
        String spaced = AppendSpacing.adjust(beforeSnapshot, afterSnapshot, out);
        if (editor != null) {
            editor.commitText(spaced);
        }
        committedText = spaced;
    }

    @Override
    public void onError(DictationSession session, String code, String message, boolean retryable) {
        if (overlay != null) {
            overlay.flash("Custom endpoint: " + message, 3500);
        }
    }
}
