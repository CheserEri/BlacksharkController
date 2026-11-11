package com.blackshark.controller;

import android.view.KeyEvent;

/**
 * 面键组合的定义（黑鲨双翼手柄 L：X/Y/A/B）。
 */
final class Combos {

    /** 可绑定的组合，顺序即界面展示顺序。 */
    static final int[][] PAIRS = {
            {KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y},
            {KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_A},
            {KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_B},
            {KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_A},
            {KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_B},
            {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B},
    };

    private Combos() {
    }

    static String id(int a, int b) {
        return Math.min(a, b) + "+" + Math.max(a, b);
    }

    static String label(int a, int b) {
        return keyName(a) + " + " + keyName(b);
    }

    static String keyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_X:
                return "X";
            case KeyEvent.KEYCODE_BUTTON_Y:
                return "Y";
            case KeyEvent.KEYCODE_BUTTON_A:
                return "A";
            case KeyEvent.KEYCODE_BUTTON_B:
                return "B";
            default:
                return "?";
        }
    }
}
