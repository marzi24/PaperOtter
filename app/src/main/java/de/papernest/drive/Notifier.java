package de.papernest.drive;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/** Benachrichtigungen: Anmeldung noetig, Upload-Fehler, Archiv-Probleme. */
public final class Notifier {

  private static final String CHANNEL = "uebertragung";
  public static final int ID_SIGN_IN = 1;
  public static final int ID_ERROR = 2;
  public static final int ID_ARCHIVE = 3;

  private Notifier() {}

  static void createChannel(Context ctx) {
    if (Build.VERSION.SDK_INT < 26) return;
    NotificationChannel ch =
        new NotificationChannel(CHANNEL, "Übertragung zu Google Drive", NotificationManager.IMPORTANCE_DEFAULT);
    ch.setDescription("Hinweise, wenn Scans nicht übertragen werden können");
    ctx.getSystemService(NotificationManager.class).createNotificationChannel(ch);
  }

  public static void show(Context ctx, int id, String title, String text, Class<?> target) {
    if (Build.VERSION.SDK_INT >= 33
        && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
      return;
    }
    Intent open = new Intent(ctx, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent pi =
        PendingIntent.getActivity(
            ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    NotificationCompat.Builder b =
        new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_paperotter)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true);
    try {
      NotificationManagerCompat.from(ctx).notify(id, b.build());
    } catch (SecurityException ignored) {
      // Erlaubnis zwischendurch entzogen
    }
  }

  public static void cancel(Context ctx, int id) {
    NotificationManagerCompat.from(ctx).cancel(id);
  }
}
