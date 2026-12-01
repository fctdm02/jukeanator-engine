package com.djt.jukeanator_engine.ui.components;

import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central source of the cursors the kiosk UI assigns to its components. While the pointer is hidden
 * ({@code user-interface.hide-mouse-pointer}, on every screen except Admin), {@link #hand()} and
 * {@link #text()} return a blank cursor, so no component ever shows a pointer, even for the moment
 * between the pointer arriving over it and any global listener reacting. Components must use these
 * methods instead of {@code Cursor.getPredefinedCursor(...)}.
 *
 * <p>
 * There is one blank cursor per predefined cursor type, so a blanked component remembers which
 * cursor it had, and {@link #apply(Component)} can restore it when the pointer is shown again.
 */
public final class KioskCursors {

  private static volatile boolean hidden;
  private static final Map<Integer, Cursor> BLANKS = new ConcurrentHashMap<>();

  private KioskCursors() {}

  /** Switches hidden-pointer mode; existing components are updated by {@link #apply(Component)}. */
  public static void setHidden(boolean hide) {
    hidden = hide;
  }

  public static boolean isHidden() {
    return hidden;
  }

  /** The hand cursor for clickable components, or a blank cursor when the pointer is hidden. */
  public static Cursor hand() {
    return cursor(Cursor.HAND_CURSOR);
  }

  /** The text cursor for editable fields, or a blank cursor when the pointer is hidden. */
  public static Cursor text() {
    return cursor(Cursor.TEXT_CURSOR);
  }

  /** Makes {@code component}'s cursor match the current mode: blank if hidden, else its own. */
  public static void apply(Component component) {
    if (hidden) {
      Cursor current = component.getCursor();
      if (blankedType(current) < 0) {
        component.setCursor(blank(current.getType()));
      }
    } else if (component.isCursorSet()) {
      int type = blankedType(component.getCursor());
      if (type >= 0) {
        // A default cursor was never assigned explicitly, so go back to inheriting it.
        component.setCursor(
            type == Cursor.DEFAULT_CURSOR ? null : Cursor.getPredefinedCursor(type));
      }
    }
  }

  /** {@link #apply(Component) Applies} the current mode to {@code component} and descendants. */
  public static void applyTree(Component component) {
    apply(component);
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        applyTree(child);
      }
    }
  }

  private static Cursor cursor(int type) {
    return hidden ? blank(type) : Cursor.getPredefinedCursor(type);
  }

  /** The fully transparent cursor that stands in for the predefined cursor {@code type}. */
  private static Cursor blank(int type) {
    int key = type == Cursor.CUSTOM_CURSOR ? Cursor.DEFAULT_CURSOR : type;
    return BLANKS.computeIfAbsent(key,
        k -> Toolkit.getDefaultToolkit().createCustomCursor(
            new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "blank" + k));
  }

  /** The predefined type {@code cursor} stands in for, or -1 if it is not one of our blanks. */
  private static int blankedType(Cursor cursor) {
    for (Map.Entry<Integer, Cursor> entry : BLANKS.entrySet()) {
      if (entry.getValue() == cursor) {
        return entry.getKey();
      }
    }
    return -1;
  }
}
