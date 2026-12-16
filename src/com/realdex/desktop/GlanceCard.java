package com.realdex.desktop;

import android.app.AlarmManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/**
 * "At a glance" card on the desktop: battery, network, next alarm and what's playing.
 * Network name and music come through Stellar; the rest works without it.
 */
final class GlanceCard {

    final LinearLayout view;
    private final Desk desk;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Row battery, network, alarm, music;
    private boolean alive = true;

    private final class Row {
        final LinearLayout view;
        final Glyph icon;
        final TextView title, sub;

        Row(Glyph.Kind kind) {
            view = new LinearLayout(desk.ctx);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(0, desk.dp(7), 0, desk.dp(7));
            icon = new Glyph(desk.ctx, kind, Desk.PRIMARY);
            view.addView(icon, new LinearLayout.LayoutParams(desk.dp(22), desk.dp(22)));
            LinearLayout t = new LinearLayout(desk.ctx);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(desk.dp(14), 0, 0, 0);
            title = desk.text("", 15, Desk.TEXT);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            sub = desk.text("", 12, Desk.TEXT_DIM);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            t.addView(title);
            t.addView(sub);
            view.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        void set(String a, String b) {
            boolean show = a != null && !a.isEmpty();
            if (show && view.getVisibility() != View.VISIBLE) {
                view.setVisibility(View.VISIBLE);
                view.setAlpha(0f);
                view.animate().alpha(1f).setDuration(300).start();
            } else if (!show) {
                view.setVisibility(View.GONE);
            }
            title.setText(a);
            sub.setText(b);
            sub.setVisibility(b == null || b.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    GlanceCard(Desk desk) {
        this.desk = desk;
        view = new LinearLayout(desk.ctx);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(desk.dp(20), desk.dp(14), desk.dp(20), desk.dp(14));
        view.setBackground(desk.glass(desk.dp(26)));
        view.setElevation(desk.dp(6));
        TextView head = desk.text("At a glance", 12, Desk.PRIMARY);
        head.setLetterSpacing(0.08f);
        head.setPadding(0, 0, 0, desk.dp(4));
        view.addView(head);
        battery = new Row(Glyph.Kind.BATTERY);
        network = new Row(Glyph.Kind.WIFI);
        alarm = new Row(Glyph.Kind.ALARM);
        music = new Row(Glyph.Kind.MUSIC);
        view.addView(battery.view);
        view.addView(network.view);
        view.addView(alarm.view);
        view.addView(music.view);
        alarm.set(null, null);
        music.set(null, null);
        update();
    }

    void stop() {
        alive = false;
        handler.removeCallbacksAndMessages(null);
    }

    void update() {
        if (!alive) return;
        // battery
        Intent b = desk.ctx.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            float f = level / (float) scale;
            battery.icon.level = f;
            battery.icon.invalidate();
            battery.set(Math.round(f * 100) + "% battery", charging ? "Charging" : f < 0.2f ? "Low, plug in soon" : "Phone");
        }
        // network (name through Stellar)
        String net = "Offline";
        try {
            ConnectivityManager cm = desk.ctx.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) net = "Wi-Fi";
            else if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) net = "Mobile data";
        } catch (Exception ignored) { }
        if (network.title.getText().length() == 0 || "Offline".contentEquals(network.title.getText())) network.set(net, "Connected");
        // next alarm
        AlarmManager am = desk.ctx.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo next = am != null ? am.getNextAlarmClock() : null;
        if (next != null) {
            Date when = new Date(next.getTriggerTime());
            boolean soon = next.getTriggerTime() - System.currentTimeMillis() < 20 * 3600_000L;
            alarm.set("Alarm " + DateFormat.getTimeInstance(DateFormat.SHORT).format(when),
                    soon ? "Next alarm" : android.text.format.DateFormat.format("EEEE", when).toString());
        } else alarm.set(null, null);

        // Wi-Fi name and music via Stellar
        if (Shell.ready(desk.ctx)) {
            final String fallback = net;
            new Thread(() -> {
                String out = Shell.run("cmd wifi status | grep -o 'connected to \"[^\"]*\"' | head -1 | cut -d'\"' -f2; echo '|'; "
                        + "dumpsys media_session | grep -m1 'description=' | sed 's/.*description=//'; echo '|'; "
                        + "dumpsys media_session | grep -m1 'state=PlaybackState' | grep -o 'state=[0-9]*' | head -1");
                final String[] parts = out != null ? out.split("\\|") : new String[0];
                handler.post(() -> {
                    if (!alive) return;
                    String ssid = parts.length > 0 ? parts[0].trim() : "";
                    network.set(!ssid.isEmpty() ? ssid : fallback, !ssid.isEmpty() ? "Wi-Fi" : "Connected");
                    String media = parts.length > 1 ? parts[1].trim() : "";
                    boolean playing = parts.length > 2 && parts[2].contains("state=3");
                    if (!media.isEmpty() && !"null".equals(media)) {
                        String[] m = media.split(",\\s*");
                        music.set(m[0], (playing ? "Playing" : "Paused") + (m.length > 1 && !"null".equals(m[1]) ? " · " + m[1] : ""));
                    } else music.set(null, null);
                });
            }).start();
        }
        handler.postDelayed(this::update, 30_000);
    }
}
