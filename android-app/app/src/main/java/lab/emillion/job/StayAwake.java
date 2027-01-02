package lab.emillion.job;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Keeps a started search going while the person looks at another app. Since Android 15 an app that is not on the screen
 * gets "unknown host" for every request; a visible notification is what the system asks for in exchange.
 */
public class StayAwake extends Service {
    private static final int WORK = 801, DONE = 802;
    private static final String CHANNEL = "working", READY = "search_ready";
    private static final long MOST = 30 * 60_000;
    private PowerManager.WakeLock awake;

    /** Called from a tap, so the app is on the screen. Without the service the search still runs, only not in the background. */
    static void on(Context c) {
        c.getSystemService(NotificationManager.class).cancel(DONE);
        try { c.startService(new Intent(c, StayAwake.class)); }
        catch (RuntimeException e) { android.util.Log.w("JOBAgent", "no background work", e); }
    }

    static void off(Context c) { c.stopService(new Intent(c, StayAwake.class)); }

    /** The result, for somebody who is in another app at the moment. */
    static void ready(Activity app, String text) {
        if (app.hasWindowFocus()) return;
        NotificationManager n = app.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(READY, T.t("Готово търсене"), NotificationManager.IMPORTANCE_DEFAULT));
        n.notify(DONE, card(app, READY, T.t("Готово"), text).setAutoCancel(true).build());
    }

    private static Notification.Builder card(Context c, String channel, String title, String text) {
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_notification).setColor(0xFF10B981).setContentTitle(title)
            .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(c, WORK, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        try {
            getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, T.t("Търсене в момента"), NotificationManager.IMPORTANCE_LOW));
            startForeground(WORK, card(this, CHANNEL, T.t("Чета обявите"), T.t("Можеш да ползваш телефона за друго.")).setOngoing(true).build());
            if (awake == null) {
                awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "job:search");
                awake.acquire(MOST);
            }
        } catch (RuntimeException e) { android.util.Log.w("JOBAgent", "no background work", e); stopSelf(); }
        return START_NOT_STICKY;
    }

    /** Android ends such work after six hours a day. */
    @Override public void onTimeout(int id, int type) { stopSelf(); }
    @Override public void onDestroy() { if (awake != null && awake.isHeld()) awake.release(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
