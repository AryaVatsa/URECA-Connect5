package test.util;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;

public interface DefaultListener extends MouseListener, MouseWheelListener, MouseMotionListener, KeyListener, ActionListener {
   default void mouseClicked(MouseEvent var1) {
   }

   default void mousePressed(MouseEvent var1) {
   }

   default void mouseReleased(MouseEvent var1) {
   }

   default void mouseEntered(MouseEvent var1) {
   }

   default void mouseExited(MouseEvent var1) {
   }

   default void mouseMoved(MouseEvent var1) {
   }

   default void mouseDragged(MouseEvent var1) {
   }

   default void mouseWheelMoved(MouseWheelEvent var1) {
   }

   default void keyTyped(KeyEvent var1) {
   }

   default void keyPressed(KeyEvent var1) {
   }

   default void keyReleased(KeyEvent var1) {
   }

   default void actionPerformed(ActionEvent var1) {
   }
}