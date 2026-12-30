package dev.bork.hub;

import android.content.Context;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

/**
 * Brings up the phone's own keyboard and passes what is typed to the app on the monitor. Nothing is kept or
 * logged here: it is mostly used for passwords.
 */
final class Typist extends View {
    private final Runnable show = this::show;
    private int tries;

    Typist(Context c) {
        super(c);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void toggle() {
        if (isUp()) {
            hide();
            return;
        }
        requestFocus();
        removeCallbacks(show);
        tries = 8;
        show.run();
    }

    /** While the monitor still has Android's attention, it says yes to this and then does nothing. So look, and ask again. */
    private void show() {
        if (isUp() || tries-- <= 0) return;
        InputMethodManager keyboard = getContext().getSystemService(InputMethodManager.class);
        if (hasWindowFocus() && keyboard.isActive(this)) keyboard.showSoftInput(this, 0);
        postDelayed(show, 250);
    }

    private boolean isUp() {
        WindowInsets insets = getRootWindowInsets();
        return insets != null && insets.isVisible(WindowInsets.Type.ime());
    }

    void hide() {
        removeCallbacks(show);
        getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(), 0);
        clearFocus();
    }

    @Override public boolean onCheckIsTextEditor() { return true; }

    @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        // No suggestions and nothing learned.
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        info.initialSelStart = info.initialSelEnd = BEFORE.length();
        return new Relay();
    }

    /** What the keyboard is told stands before the cursor. With nothing there, some don't send a backspace. */
    private static final String BEFORE = "aa";

    private final class Relay extends BaseInputConnection {
        /** What the keyboard can still change, and is already on the monitor. */
        private String open = "";

        Relay() { super(Typist.this, false); }

        private void replace(String now) {
            int same = 0;
            while (same < open.length() && same < now.length() && open.charAt(same) == now.charAt(same)) same++;
            if (same > 0 && Character.isHighSurrogate(now.charAt(same - 1))) same--;
            erase(open.codePointCount(same, open.length()));
            write(now.substring(same));
            open = now;
        }

        private void erase(int n) {
            for (int i = 0; i < n; i++) Link.key(KeyEvent.KEYCODE_DEL);
        }

        private void write(String s) {
            int from = 0;
            for (int i = 0; i <= s.length(); i++) {
                if (i < s.length() && s.charAt(i) != '\n') continue;
                if (i > from) Link.text(s.substring(from, i));
                if (i < s.length()) Link.key(KeyEvent.KEYCODE_ENTER);
                from = i + 1;
            }
        }

        @Override public boolean setComposingText(CharSequence s, int cursor) {
            replace(s.toString());
            return true;
        }

        @Override public boolean commitText(CharSequence s, int cursor) {
            replace(s.toString());
            open = "";
            return true;
        }

        @Override public boolean finishComposingText() {
            open = "";
            return true;
        }

        @Override public boolean setComposingRegion(int start, int end) { return false; }

        @Override public boolean deleteSurroundingText(int before, int after) {
            erase(before);
            for (int i = 0; i < after; i++) Link.key(KeyEvent.KEYCODE_FORWARD_DEL);
            return true;
        }

        @Override public boolean deleteSurroundingTextInCodePoints(int before, int after) {
            return deleteSurroundingText(before, after);
        }

        @Override public CharSequence getTextBeforeCursor(int n, int flags) {
            String s = BEFORE + open;
            return s.substring(Math.max(0, s.length() - n));
        }

        @Override public CharSequence getTextAfterCursor(int n, int flags) { return ""; }

        @Override public boolean performEditorAction(int action) {
            Link.key(KeyEvent.KEYCODE_ENTER);
            return true;
        }

        @Override public boolean sendKeyEvent(KeyEvent e) {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
            int c = e.getUnicodeChar();
            if (c > ' ') Link.text(new String(Character.toChars(c)));
            else Link.key(e.getKeyCode());
            return true;
        }
    }
}
