package com.blackshark.controller;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private static final int REQ_NOTIFICATION = 1;

    private Switch swMode;
    private TextView tvAccessibility;
    private TextView tvGamepad;
    private TextView tvModeHint;
    private TextView tvSensitivity;
    private TextView tvScroll;
    private TextView tvRepeat;
    private Button btnAccessibility;
    private LinearLayout comboContainer;

    private final List<AppInfo> appList = new ArrayList<>();
    private volatile boolean appsLoaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        swMode = findViewById(R.id.swMode);
        tvAccessibility = findViewById(R.id.tvAccessibility);
        tvGamepad = findViewById(R.id.tvGamepad);
        tvModeHint = findViewById(R.id.tvModeHint);
        tvSensitivity = findViewById(R.id.tvSensitivity);
        tvScroll = findViewById(R.id.tvScroll);
        tvRepeat = findViewById(R.id.tvRepeat);
        btnAccessibility = findViewById(R.id.btnAccessibility);
        comboContainer = findViewById(R.id.comboContainer);

        btnAccessibility.setOnClickListener(v -> openAccessibilitySettings());

        swMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                startMouseMode();
            } else {
                stopMouseMode();
            }
        });

        setupSliders();
        setupCombos();
        loadAppsAsync();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        boolean accessibility = isAccessibilityEnabled();

        tvAccessibility.setText(accessibility ? "已开启" : "未开启，手柄将无法操作屏幕");
        tvAccessibility.setTextColor(getColor(accessibility ? R.color.accent : R.color.danger));
        btnAccessibility.setText(accessibility ? "已开启" : "去开启");

        tvGamepad.setText("手柄：" + describeGamepads());

        boolean running = Prefs.mouseEnabled(this);
        if (swMode.isChecked() != running) {
            swMode.setChecked(running);
        }
        tvModeHint.setText(running ? "运行中：手柄正在控制屏幕" : "关闭状态");
        tvModeHint.setTextColor(getColor(running ? R.color.accent : R.color.text_dim));
    }

    private String describeGamepads() {
        InputManager im = (InputManager) getSystemService(INPUT_SERVICE);
        StringBuilder sb = new StringBuilder();
        if (im != null) {
            for (int id : im.getInputDeviceIds()) {
                android.view.InputDevice device = im.getInputDevice(id);
                if (device == null) {
                    continue;
                }
                int sources = device.getSources();
                if ((sources & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
                        || (sources & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK) {
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    sb.append(device.getName());
                }
            }
        }
        return sb.length() == 0 ? "未检测到（请先通过蓝牙连接）" : sb.toString();
    }

    private boolean isAccessibilityEnabled() {
        if (CursorAccessibilityService.getInstance() != null) {
            return true;
        }
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (am != null) {
            List<AccessibilityServiceInfo> enabled =
                    am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            String target = CursorAccessibilityService.class.getName();
            for (AccessibilityServiceInfo info : enabled) {
                if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null
                        && target.equals(info.getResolveInfo().serviceInfo.name)) {
                    return true;
                }
                if (info.getId() != null && info.getId().contains(target)) {
                    return true;
                }
            }
        }
        String configured = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return configured != null && configured.contains(
                new ComponentName(this, CursorAccessibilityService.class).flattenToString());
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(this, "请在列表中找到「手柄鼠标」并开启", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "无法打开无障碍设置", Toast.LENGTH_SHORT).show();
        }
    }

    private void startMouseMode() {
        if (!isAccessibilityEnabled()) {
            swMode.setChecked(false);
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
            openAccessibilitySettings();
            return;
        }
        startForegroundService(new Intent(this, GamepadMouseService.class));
        Prefs.setMouseEnabled(this, true);
        Toast.makeText(this, "鼠标模式已开启，可退出本应用使用手柄", Toast.LENGTH_SHORT).show();
        refreshStatus();
    }

    private void stopMouseMode() {
        stopService(new Intent(this, GamepadMouseService.class));
        Prefs.setMouseEnabled(this, false);
        refreshStatus();
    }

    // ---------------------------------------------------------------- 参数

    private void setupSliders() {
        SeekBar sbSensitivity = findViewById(R.id.sbSensitivity);
        sbSensitivity.setProgress(Prefs.sensitivity(this) - 1);
        updateSensitivityLabel(Prefs.sensitivity(this));
        sbSensitivity.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = progress + 1;
                Prefs.setSensitivity(MainActivity.this, value);
                updateSensitivityLabel(value);
            }
        });

        SeekBar sbScroll = findViewById(R.id.sbScroll);
        sbScroll.setProgress((Prefs.scrollDistance(this) - 200) / 50);
        updateScrollLabel(Prefs.scrollDistance(this));
        sbScroll.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = 200 + progress * 50;
                Prefs.setScrollDistance(MainActivity.this, value);
                updateScrollLabel(value);
            }
        });

        SeekBar sbRepeat = findViewById(R.id.sbRepeat);
        sbRepeat.setProgress((Prefs.repeatInterval(this) - 100) / 50);
        updateRepeatLabel(Prefs.repeatInterval(this));
        sbRepeat.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = 100 + progress * 50;
                Prefs.setRepeatInterval(MainActivity.this, value);
                updateRepeatLabel(value);
            }
        });
    }

    private void updateSensitivityLabel(int value) {
        tvSensitivity.setText(value + " 档 · " + (value * 100) + " px/s");
    }

    private void updateScrollLabel(int value) {
        tvScroll.setText(value + " px");
    }

    private void updateRepeatLabel(int value) {
        tvRepeat.setText(value + " ms");
    }

    // ---------------------------------------------------------------- 组合键

    private void setupCombos() {
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int[] pair : Combos.PAIRS) {
            final String id = Combos.id(pair[0], pair[1]);
            final String title = Combos.label(pair[0], pair[1]);

            View row = inflater.inflate(R.layout.row_combo, comboContainer, false);
            ((TextView) row.findViewById(R.id.tvComboTitle)).setText(title);
            if (comboContainer.getChildCount() > 0) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) row.getLayoutParams();
                lp.topMargin = dp(8);
                row.setLayoutParams(lp);
            }
            row.setOnClickListener(v -> pickApp(id, title));
            comboContainer.addView(row);
        }
        refreshCombos();
    }

    private void refreshCombos() {
        PackageManager pm = getPackageManager();
        for (int i = 0; i < comboContainer.getChildCount() && i < Combos.PAIRS.length; i++) {
            View row = comboContainer.getChildAt(i);
            int[] pair = Combos.PAIRS[i];
            String id = Combos.id(pair[0], pair[1]);

            TextView sub = row.findViewById(R.id.tvComboSub);
            ImageView icon = row.findViewById(R.id.ivComboIcon);
            String pkg = Prefs.comboPackage(this, id);
            String label = Prefs.comboLabel(this, id);
            if (pkg == null || pkg.isEmpty()) {
                sub.setText("未绑定 · 点击选择应用");
                icon.setAlpha(0.35f);
                icon.setImageResource(android.R.drawable.sym_def_app_icon);
            } else {
                sub.setText(label == null || label.isEmpty() ? pkg : label);
                icon.setAlpha(1f);
                try {
                    Drawable d = pm.getApplicationIcon(pkg);
                    icon.setImageDrawable(d);
                } catch (Exception e) {
                    icon.setImageResource(android.R.drawable.sym_def_app_icon);
                }
            }
        }
    }

    private void pickApp(String comboId, String comboTitle) {
        if (!appsLoaded || appList.isEmpty()) {
            Toast.makeText(this, "应用列表加载中，请稍后再试", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(comboTitle)
                .setAdapter(new AppAdapter(), (dialog, position) -> {
                    AppInfo app = appList.get(position);
                    Prefs.setCombo(this, comboId, app.packageName, app.label);
                    refreshCombos();
                    Toast.makeText(this, comboTitle + " → " + app.label, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("清除绑定", (dialog, which) -> {
                    Prefs.setCombo(this, comboId, "", "");
                    refreshCombos();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadAppsAsync() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
            Map<String, AppInfo> map = new LinkedHashMap<>();
            for (ResolveInfo ri : resolved) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || map.containsKey(pkg)) {
                    continue;
                }
                AppInfo app = new AppInfo();
                app.packageName = pkg;
                app.label = ri.loadLabel(pm).toString();
                app.icon = ri.loadIcon(pm);
                map.put(pkg, app);
            }
            List<AppInfo> list = new ArrayList<>(map.values());
            Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
            runOnUiThread(() -> {
                appList.clear();
                appList.addAll(list);
                appsLoaded = true;
            });
        }).start();
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return appList.size();
        }

        @Override
        public Object getItem(int position) {
            return appList.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(MainActivity.this)
                        .inflate(R.layout.item_app, parent, false);
            }
            AppInfo app = appList.get(position);
            ImageView icon = view.findViewById(R.id.ivIcon);
            TextView label = view.findViewById(R.id.tvLabel);
            icon.setImageDrawable(app.icon);
            label.setText(app.label);
            return view;
        }
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}
