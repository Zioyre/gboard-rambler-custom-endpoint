package dev.zioyre.ramblercustomendpoint.testing;

import android.content.Context;
import android.view.inputmethod.EditorInfo;

/**
 * Stand-ins for Gboard 18.5.4's obfuscated classes, using the exact member names the runtime
 * reaches through {@code CustomEndpointConfig} defaults (fhv.b / fhv.c / fhv.u(), pcn.q/E/u/L/K/J/k).
 */
public final class FakeGboard {
    private FakeGboard() {
    }

    public enum UiState { IDLING, LISTENING }

    public static final class UiManager {
        public volatile UiState state = UiState.IDLING;

        public UiState h() {
            return state;
        }
    }

    /** Models an editor buffer with a composing region (like a real InputConnection). */
    public static final class Pcn {
        public final StringBuilder before = new StringBuilder();
        public final StringBuilder after = new StringBuilder();
        public String selected = "";
        public String composing = "";
        public final java.util.List<String> composingHistory = new java.util.ArrayList<>();
        public EditorInfo editorInfo = new EditorInfo();

        public Pcn(String before, String after) {
            this.before.append(before);
            this.after.append(after);
        }

        public synchronized void q(CharSequence text, int cursor) { // commitText
            selected = "";
            composing = "";
            before.append(text);
        }

        public synchronized void E(CharSequence text, int cursor, Object unused) { // setComposingText
            composing = text.toString();
            composingHistory.add(composing);
        }

        public synchronized void u() { // finishComposingText
            before.append(composing);
            composing = "";
        }

        public synchronized CharSequence L(int n) { // getTextBeforeCursor
            return before.substring(Math.max(0, before.length() - n));
        }

        public synchronized CharSequence K(int n) { // getTextAfterCursor
            return after.substring(0, Math.min(n, after.length()));
        }

        public synchronized CharSequence J() { // getSelectedText
            return selected;
        }

        public EditorInfo k() {
            return editorInfo;
        }

        public synchronized String fullText() {
            return before + composing + after;
        }
    }

    /** AgenticDictationExtension stand-in: {@code b} = Context, {@code c} = UI manager, {@code u()} = pcn. */
    public static final class Agentic {
        public final Context b;
        public final UiManager c = new UiManager();
        public final Pcn pcn;

        public Agentic(Context context, Pcn pcn) {
            this.b = context;
            this.pcn = pcn;
        }

        public Pcn u() {
            return pcn;
        }
    }
}
