package com.anthropic.claudecode.ui.components;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;

/**
 * Screen interface - base for all full-screen views.
 */
public interface Screen {
    void render(TextGraphics graphics, TerminalSize size);
    default void onKeyStroke(KeyStroke keyStroke) {}
    default void onMouseAction(MouseAction mouseAction) {}
}
