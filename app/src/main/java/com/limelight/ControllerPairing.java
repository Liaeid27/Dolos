package com.limelight;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.provider.Settings;
import android.view.InputDevice;
import android.widget.TextView;
import android.widget.Toast;

final class ControllerPairing {
    static final String TV_PAIR="com.google.android.intent.action.CONNECT_INPUT";
    static InputDevice connected() {
        InputDevice first = null;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || device.isVirtual()) continue;
            int sources = device.getSources();
            if ((sources & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD &&
                    (sources & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) continue;
            if (device.getName().toLowerCase(java.util.Locale.ROOT).contains("stadia")) return device;
            if (first == null) first = device;
        }
        return first;
    }

    static void show(Activity activity) {
        TextView details = new TextView(activity);
        Runnable refresh = () -> {
            InputDevice device = connected();
            details.setText(device == null ? "Kein Gamepad erkannt. Verbinde dein Zubehör in den Android-Einstellungen."
                    : "Verbundenes Gamepad\n" + device.getName());
        };
        refresh.run();
        Dialog guide = ConsoleDock.panel(activity, "Bluetooth und Zubehör", details,
                new String[]{"Zubehör koppeln", "Bluetooth-Einstellungen", "Zurück"}, index -> {
                    if (index == 0) openSettings(activity, ConsoleDock.isTV(activity) ? TV_PAIR : Settings.ACTION_BLUETOOTH_SETTINGS);
                    if (index == 1) openSettings(activity, Settings.ACTION_BLUETOOTH_SETTINGS);
                }, 2);
        InputManager manager = (InputManager) activity.getSystemService(Context.INPUT_SERVICE);
        if (android.os.Build.VERSION.SDK_INT < 17 || manager == null) return;
        InputManager.InputDeviceListener listener = new InputManager.InputDeviceListener() {
            public void onInputDeviceAdded(int id) { refresh.run(); }
            public void onInputDeviceChanged(int id) { refresh.run(); }
            public void onInputDeviceRemoved(int id) { refresh.run(); }
        };
        manager.registerInputDeviceListener(listener, new android.os.Handler(activity.getMainLooper()));
        guide.setOnDismissListener(d -> manager.unregisterInputDeviceListener(listener));
    }

    static void wifi(Activity activity) {
        ConsoleDock.panel(activity, "WLAN", null, new String[]{"WLAN-Einstellungen öffnen", "Zurück"},
                index -> { if (index == 0) openSettings(activity, Settings.ACTION_WIFI_SETTINGS); }, 1);
    }

    static void openSettings(Activity activity, String target) {
        // Vendor TV builds do not all export the same settings screens.
        String[] routes=TV_PAIR.equals(target)
                ? new String[]{target, Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SETTINGS}
                : new String[]{target, Settings.ACTION_SETTINGS};
        for (String action : routes) {
            try { activity.startActivity(new Intent(action)); return; }
            catch (ActivityNotFoundException | SecurityException unavailable) { /* try general settings */ }
        }
        Toast.makeText(activity, "Öffne die Systemeinstellungen über die Startseite des Geräts.", Toast.LENGTH_LONG).show();
    }
}
