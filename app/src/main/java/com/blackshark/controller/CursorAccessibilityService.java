package com.blackshark.controller;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.LinkedHashSet;

/**
 * 手柄输入 + 屏幕注入。
 *
 * 输入：通过无障碍的按键过滤（onKeyEvent）与手柄运动事件（onMotionEvent, Android 14+）全局接收，
 *      不抢占任何窗口焦点，切换到任意应用都有效。
 * 输出：绘制虚拟光标（无障碍悬浮层），用 dispatchGesture 注入点击 / 滑动，performGlobalAction 执行回桌面 / 返回。
 */
public class CursorAccessibilityService extends AccessibilityService {

    private static volatile CursorAccessibilityService instance;

    static CursorAccessibilityService getInstance() {
        return instance;
    }

    private static final float DEADZONE = 0.15f;
    /** 面键按住超过该时长开始连续触发；在此之前按下另一个面键则视为组合键。 */
    private static final long HOLD_MS = 250;

    private static final int ACT_NONE = 0;
    private static final int ACT_CLICK = 1;
    private static final int ACT_RIGHT = 2;
    private static final int ACT_UP = 3;
    private static final int ACT_DOWN = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private WindowManager windowManager;
    private CursorView cursorView;
    private WindowManager.LayoutParams cursorParams;

    private int screenW = 1080;
    private int screenH = 2400;
    private float cursorX;
    private float cursorY;
    private boolean cursorAdded;
    private boolean gestureBusy;

    private int hatX;
    private int hatY;
    private int repeatAction = ACT_NONE;

    /** 摇杆最新值（-1..1），由每帧回调按固定节奏消化，避免事件抖动导致光标一顿一顿。 */
    private float axisX;
    private float axisY;
    private float smoothX;
    private float smoothY;
    private boolean frameScheduled;
    private long lastFrameNanos;

    /** 手势正在播放时最多排队两个，避免快速连按被丢弃。 */
    private final java.util.ArrayDeque<Runnable> pendingGestures = new java.util.ArrayDeque<>();

    private final Choreographer.FrameCallback cursorFrame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameScheduled = false;
            if (axisX == 0f && axisY == 0f
                    && Math.abs(smoothX) < 0.02f && Math.abs(smoothY) < 0.02f) {
                smoothX = 0f;
                smoothY = 0f;
                lastFrameNanos = 0;
                return;
            }
            float dt = lastFrameNanos == 0 ? 0.016f
                    : Math.min(0.05f, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f);
            lastFrameNanos = frameTimeNanos;

            // 按时间做指数平滑（时间常数约 55ms），与事件频率无关，抑制单轴抖动
            float k = 1f - (float) Math.exp(-dt / 0.055f);
            smoothX += (axisX - smoothX) * k;
            smoothY += (axisY - smoothY) * k;
            if (Math.abs(smoothX) < 0.02f && axisX == 0f) {
                smoothX = 0f;
            }
            if (Math.abs(smoothY) < 0.02f && axisY == 0f) {
                smoothY = 0f;
            }

            float speed = Prefs.speedPxPerSec(CursorAccessibilityService.this);
            moveBy(smoothX * speed * dt, smoothY * speed * dt);

            if (Log.traceEnabled()) {
                Log.trace("frame dt=" + Math.round(dt * 1000) + "ms axisY=" + trim(axisY)
                        + " smoothY=" + trim(smoothY) + " dy=" + Math.round(smoothY * speed * dt));
            }
            scheduleFrame();
        }
    };

    private static String trim(float v) {
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    /** 当前按住的面键。 */
    private final LinkedHashSet<Integer> downFaceKeys = new LinkedHashSet<>();
    /** 第一个按下的面键，负责点击 / 滑动。 */
    private int activeFaceKey;
    private boolean actionStarted;
    private boolean comboFired;

    private final Runnable repeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (repeatAction == ACT_NONE) {
                return;
            }
            perform(repeatAction);
            handler.postDelayed(this, Prefs.repeatInterval(CursorAccessibilityService.this));
        }
    };

    private final Runnable holdRunnable = new Runnable() {
        @Override
        public void run() {
            if (activeFaceKey == 0 || comboFired) {
                return;
            }
            actionStarted = true;
            beginAction(actionOfFaceKey(activeFaceKey));
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        cursorView = new CursorView(this);
        updateScreenSize();
        cursorX = screenW / 2f;
        cursorY = screenH / 2f;

        cursorParams = new WindowManager.LayoutParams(
                cursorView.getSizePx(),
                cursorView.getSizePx(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        cursorParams.gravity = Gravity.TOP | Gravity.START;
        applyCursorPosition();

        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    info.setMotionEventSources(InputDevice.SOURCE_JOYSTICK
                            | InputDevice.SOURCE_GAMEPAD
                            | InputDevice.SOURCE_DPAD);
                } catch (Exception ignored) {
                }
            }
            setServiceInfo(info);
        }
    }

    // ------------------------------------------------------------ 手柄输入

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (!Prefs.mouseEnabled(this)) {
            return false;
        }
        int keyCode = event.getKeyCode();
        if (isFaceKey(keyCode)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    onFaceKeyDown(keyCode);
                }
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                onFaceKeyUp(keyCode);
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                return isMouseKey(keyCode);
            }
            return handleKeyDown(keyCode);
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            return handleKeyUp(keyCode);
        }
        return false;
    }

    @Override
    public void onMotionEvent(MotionEvent event) {
        if (!Prefs.mouseEnabled(this)) {
            return;
        }
        if (event.getAction() != MotionEvent.ACTION_MOVE) {
            return;
        }
        int source = event.getSource();
        boolean fromGamepad = (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
        if (!fromGamepad) {
            return;
        }

        handleHat(
                (int) Math.signum(deadzone(event.getAxisValue(MotionEvent.AXIS_HAT_X))),
                (int) Math.signum(deadzone(event.getAxisValue(MotionEvent.AXIS_HAT_Y))));

        axisX = deadzone(event.getAxisValue(MotionEvent.AXIS_X));
        axisY = deadzone(event.getAxisValue(MotionEvent.AXIS_Y));
        scheduleFrame();
    }

    private void scheduleFrame() {
        if (frameScheduled) {
            return;
        }
        frameScheduled = true;
        Choreographer.getInstance().postFrameCallback(cursorFrame);
    }

    // ------------------------------------------------------------ 面键与组合

    private static boolean isFaceKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BUTTON_X
                || keyCode == KeyEvent.KEYCODE_BUTTON_Y
                || keyCode == KeyEvent.KEYCODE_BUTTON_A
                || keyCode == KeyEvent.KEYCODE_BUTTON_B;
    }

    private void onFaceKeyDown(int keyCode) {
        if (downFaceKeys.contains(keyCode)) {
            return;
        }
        downFaceKeys.add(keyCode);

        if (activeFaceKey == 0) {
            activeFaceKey = keyCode;
            actionStarted = false;
            comboFired = false;
            handler.postDelayed(holdRunnable, HOLD_MS);
            return;
        }

        if (activeFaceKey == keyCode || actionStarted || comboFired) {
            return;
        }

        // 两个面键在按住窗口内同时按下 → 组合键
        handler.removeCallbacks(holdRunnable);
        comboFired = true;
        repeatAction = ACT_NONE;
        handler.removeCallbacks(repeatRunnable);

        String pkg = Prefs.comboPackage(this, Combos.id(activeFaceKey, keyCode));
        if (pkg != null && !pkg.isEmpty()) {
            launchApp(pkg);
        }
    }

    private void onFaceKeyUp(int keyCode) {
        downFaceKeys.remove(keyCode);
        if (keyCode != activeFaceKey) {
            if (downFaceKeys.isEmpty()) {
                comboFired = false;
            }
            return;
        }

        handler.removeCallbacks(holdRunnable);
        if (!comboFired && !actionStarted) {
            // 快速点按：松手时执行一次
            perform(actionOfFaceKey(keyCode));
        }
        if (actionStarted) {
            endAction(actionOfFaceKey(keyCode));
        }

        activeFaceKey = 0;
        actionStarted = false;
        if (downFaceKeys.isEmpty()) {
            comboFired = false;
        } else if (!comboFired) {
            // 还有别的面键按着，让它接管
            int next = downFaceKeys.iterator().next();
            activeFaceKey = next;
            actionStarted = false;
            handler.postDelayed(holdRunnable, HOLD_MS);
        }
    }

    private static int actionOfFaceKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_X:
                return ACT_CLICK;
            case KeyEvent.KEYCODE_BUTTON_B:
                return ACT_RIGHT;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return ACT_UP;
            case KeyEvent.KEYCODE_BUTTON_A:
                return ACT_DOWN;
            default:
                return ACT_NONE;
        }
    }

    private void launchApp(String pkg) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) {
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    private static boolean isMouseKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_L2:
                return true;
            default:
                return false;
        }
    }

    private boolean handleKeyDown(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                beginAction(ACT_CLICK);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                beginAction(ACT_RIGHT);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                beginAction(ACT_UP);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                beginAction(ACT_DOWN);
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
                // LT：右边缘左滑返回
                edgeBack();
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
                // LB：返回桌面
                goHome();
                return true;
            default:
                return false;
        }
    }

    private boolean handleKeyUp(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                endAction(ACT_CLICK);
                hatX = 0;
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                endAction(ACT_RIGHT);
                hatX = 0;
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                endAction(ACT_UP);
                hatY = 0;
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                endAction(ACT_DOWN);
                hatY = 0;
                return true;
            default:
                return false;
        }
    }

    private void handleHat(int newHatX, int newHatY) {
        if (newHatX != hatX) {
            if (hatX < 0) endAction(ACT_CLICK);
            if (hatX > 0) endAction(ACT_RIGHT);
            if (newHatX < 0) beginAction(ACT_CLICK);
            if (newHatX > 0) beginAction(ACT_RIGHT);
            hatX = newHatX;
        }
        if (newHatY != hatY) {
            if (hatY < 0) endAction(ACT_UP);
            if (hatY > 0) endAction(ACT_DOWN);
            if (newHatY < 0) beginAction(ACT_UP);
            if (newHatY > 0) beginAction(ACT_DOWN);
            hatY = newHatY;
        }
    }

    private void beginAction(int action) {
        if (action == ACT_NONE || repeatAction == action) {
            return;
        }
        repeatAction = action;
        perform(action);
        handler.removeCallbacks(repeatRunnable);
        handler.postDelayed(repeatRunnable, Prefs.repeatInterval(this));
    }

    private void endAction(int action) {
        if (repeatAction != action) {
            return;
        }
        repeatAction = ACT_NONE;
        handler.removeCallbacks(repeatRunnable);
    }

    private void perform(int action) {
        switch (action) {
            case ACT_CLICK:
                click();
                break;
            case ACT_RIGHT:
                longPress();
                break;
            case ACT_UP:
                swipe(true);
                break;
            case ACT_DOWN:
                swipe(false);
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------ 光标

    private void updateScreenSize() {
        if (windowManager == null) {
            return;
        }
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
    }

    private void applyCursorPosition() {
        if (cursorView == null || cursorParams == null) {
            return;
        }
        int size = cursorView.getSizePx();
        cursorParams.x = Math.round(cursorX - size / 2f);
        cursorParams.y = Math.round(cursorY - size / 2f);
    }

    private void ensureCursorAdded() {
        if (cursorAdded || windowManager == null || cursorView == null) {
            return;
        }
        try {
            windowManager.addView(cursorView, cursorParams);
            cursorAdded = true;
        } catch (Exception ignored) {
        }
    }

    private void hideCursorView() {
        if (!cursorAdded || windowManager == null) {
            return;
        }
        try {
            windowManager.removeView(cursorView);
        } catch (Exception ignored) {
        }
        cursorAdded = false;
    }

    void hideCursor() {
        hideCursorView();
    }

    private void moveBy(float dx, float dy) {
        cursorX = clamp(cursorX + dx, 0, screenW);
        cursorY = clamp(cursorY + dy, 0, screenH);
        applyCursorPosition();
        ensureCursorAdded();
        if (cursorAdded) {
            try {
                windowManager.updateViewLayout(cursorView, cursorParams);
            } catch (Exception ignored) {
            }
        }
    }

    private void click() {
        ensureCursorAdded();
        Path path = new Path();
        path.moveTo(cursorX, cursorY);
        dispatch(path, 60);
    }

    private void longPress() {
        ensureCursorAdded();
        Path path = new Path();
        path.moveTo(cursorX, cursorY);
        dispatch(path, 620);
    }

    private void swipe(boolean up) {
        ensureCursorAdded();
        float distance = Math.max(200, Prefs.scrollDistance(this));
        float half = distance / 2f;
        float sy;
        float ey;
        if (up) {
            sy = Math.min(screenH - 10, cursorY + half);
            ey = Math.max(10, sy - distance);
        } else {
            sy = Math.max(10, cursorY - half);
            ey = Math.min(screenH - 10, sy + distance);
        }
        Path path = new Path();
        path.moveTo(cursorX, sy);
        path.lineTo(cursorX, ey);
        dispatch(path, 200);
    }

    /** 返回桌面。 */
    private void goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    /** 返回上一级：模拟从屏幕右边缘向左滑动。 */
    private void edgeBack() {
        float y = screenH * 0.62f;
        Path path = new Path();
        path.moveTo(screenW - 2, y);
        path.lineTo(screenW * 0.45f, y);
        if (!dispatch(path, 220)) {
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
    }

    private boolean dispatch(final Path path, final long durationMs) {
        if (gestureBusy) {
            if (pendingGestures.size() < 2) {
                pendingGestures.add(new Runnable() {
                    @Override
                    public void run() {
                        dispatch(path, durationMs);
                    }
                });
            }
            return true;
        }
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs));
        gestureBusy = true;
        boolean accepted = dispatchGesture(builder.build(), new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                finishGesture();
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                finishGesture();
            }
        }, handler);
        if (!accepted) {
            finishGesture();
        }
        return accepted;
    }

    private void finishGesture() {
        gestureBusy = false;
        Runnable next = pendingGestures.poll();
        if (next != null) {
            next.run();
        }
    }

    private static float clamp(float v, float min, float max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    private static float deadzone(float v) {
        if (Math.abs(v) <= DEADZONE) {
            return 0f;
        }
        float sign = v > 0 ? 1f : -1f;
        return sign * (Math.abs(v) - DEADZONE) / (1f - DEADZONE);
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        hideCursorView();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        hideCursorView();
        handler.removeCallbacksAndMessages(null);
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateScreenSize();
        cursorX = clamp(cursorX, 0, screenW);
        cursorY = clamp(cursorY, 0, screenH);
        applyCursorPosition();
        if (cursorAdded) {
            try {
                windowManager.updateViewLayout(cursorView, cursorParams);
            } catch (Exception ignored) {
            }
        }
    }
}
